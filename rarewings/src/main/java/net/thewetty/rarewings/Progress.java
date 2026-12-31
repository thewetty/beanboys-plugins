package net.thewetty.rarewings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventPriority;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * What everyone has done so far. Which bosses a player has beaten is what BossNights itself keeps on the player, so
 * wins from before this plugin count. Repeat wins and community quests are noted here as they happen.
 */
final class Progress {
    static final class Entry {
        String name = "";
        int wins;
        int quests;
        /** How many pairs they own, from the first one up. */
        int owned;
        /** An op took the wings away, so earning them is off until an op gives some back. */
        boolean blocked;
        Tier wear;
        /** They don't want to see particles. */
        boolean effectsOff;
    }

    record Needs(boolean everyBoss, int wins, int quests, int elytraKm) {}

    /** Kept by BossNights 1.3.0 and newer. Before that every fighter won the companion, so that list said the same. */
    private static final NamespacedKey BEATEN = new NamespacedKey("bossnights", "beaten");
    private static final NamespacedKey COMPANIONS = new NamespacedKey("bossnights", "companions");

    private final RareWingsPlugin plugin;
    private final Path file;
    private final Map<UUID, Entry> entries = new HashMap<>();
    /** The last community quest that was counted, so a restart doesn't count it twice. */
    private String lastQuest = "";
    private Object lastFight;
    private boolean hasEvent;
    private boolean fightsBroken;
    private boolean questsBroken;
    private boolean unreadable;
    private boolean dirty;

    Progress(RareWingsPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("data.yml");
        load();
    }

    Entry of(Player p) {
        Entry e = entries.computeIfAbsent(p.getUniqueId(), k -> new Entry());
        e.name = p.getName();
        return e;
    }

    int owners(Tier tier) {
        return (int) entries.values().stream().filter(e -> e.owned > tier.ordinal()).count();
    }

    void changed() {
        dirty = true;
    }

    // ---- what counts --------------------------------------------------------

    Needs needs(Tier tier) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("tiers." + tier.id());
        return c == null ? null : new Needs(c.getBoolean("every-boss"), c.getInt("boss-wins"), c.getInt("quests"), c.getInt("elytra-km"));
    }

    List<String> missingBosses(Player p) {
        Set<String> beaten = beaten(p);
        return plugin.getConfig().getStringList("bosses").stream().filter(b -> !beaten.contains(b)).toList();
    }

    private static Set<String> beaten(Player p) {
        var data = p.getPersistentDataContainer();
        String list = data.getOrDefault(BEATEN, PersistentDataType.STRING, data.getOrDefault(COMPANIONS, PersistentDataType.STRING, ""));
        Set<String> all = new LinkedHashSet<>(Arrays.asList(list.split(",")));
        all.remove("");
        return all;
    }

    /** Fights won. Never less than the number of different bosses beaten. */
    int wins(Player p) {
        Entry e = of(p);
        int different = beaten(p).size();
        if (e.wins < different) {
            e.wins = different;
            dirty = true;
        }
        return e.wins;
    }

    static int elytraKm(Player p) {
        return p.getStatistic(Statistic.AVIATE_ONE_CM) / 100_000;
    }

    boolean earned(Player p, Tier tier) {
        Needs n = needs(tier);
        return n != null && (!n.everyBoss || missingBosses(p).isEmpty() && !plugin.getConfig().getStringList("bosses").isEmpty())
                && wins(p) >= n.wins && of(p).quests >= n.quests && elytraKm(p) >= n.elytraKm;
    }

    // ---- watching the other plugins -------------------------------------------

    /** BossNights 1.3.0 and newer says when a boss is beaten. */
    @SuppressWarnings("unchecked")
    void listenForWins() {
        Plugin nights = plugin.getServer().getPluginManager().getPlugin("BossNights");
        if (nights == null || !nights.isEnabled()) {
            return;
        }
        try {
            var type = (Class<? extends Event>) Class.forName("net.thewetty.bossnights.BossBeatenEvent", true, nights.getClass().getClassLoader());
            var fighters = type.getMethod("getFighters");
            plugin.getServer().getPluginManager().registerEvent(type, plugin, EventPriority.MONITOR, (listener, event) -> {
                try {
                    ((Collection<UUID>) fighters.invoke(event)).forEach(this::won);
                } catch (ReflectiveOperationException ex) {
                    throw new EventException(ex);
                }
            }, plugin);
            hasEvent = true;
        } catch (ReflectiveOperationException older) {
            // Before 1.3.0: watchFight does it.
        }
    }

    private void won(UUID id) {
        entries.computeIfAbsent(id, k -> new Entry()).wins++;
        plugin.celebrateLater(id);
        dirty = true;
    }

    /**
     * For BossNights before 1.3.0: looks every tick whether the running fight has just been won. There is no event for
     * it, so this reads the fields. If they are not there, first wins still count and the log says so once.
     */
    void watchFight() {
        Plugin nights = plugin.getServer().getPluginManager().getPlugin("BossNights");
        if (hasEvent || fightsBroken || nights == null || !nights.isEnabled()) {
            return;
        }
        try {
            Object fight = field(nights, "latest");
            if (fight == null || fight == lastFight || !(field(fight, "boss") instanceof LivingEntity boss)) {
                return;
            }
            boolean over = (boolean) field(fight, "over");
            // Pets lie down when they are beaten. The others die. A fight that is called off does neither.
            if ((int) field(fight, "restTicks") > 0 || over && boss.getHealth() <= 0) {
                lastFight = fight;
                Map<?, ?> fighters = (Map<?, ?>) field(fight, "damageBy");
                fighters.keySet().forEach(id -> won((UUID) id));
            } else if (over) {
                lastFight = fight;
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            fightsBroken = true;
            plugin.getLogger().log(Level.WARNING, "Can't count repeat boss wins with this version of BossNights. First wins still count.", ex);
        }
    }

    /** Counts a finished community quest for everyone who did a fair share of it. */
    void watchQuest() {
        Plugin quests = plugin.getServer().getPluginManager().getPlugin("CommunityQuests");
        if (questsBroken || quests == null || !quests.isEnabled()) {
            return;
        }
        try {
            if (!(boolean) field(quests, "done")) {
                return;
            }
            String id = (String) field(quests, "questId");
            String key = id + "@" + field(quests, "endsAt");
            if (key.equals(lastQuest)) {
                return;
            }
            Object quest = ((Map<?, ?>) field(quests, "quests")).get(id);
            if (quest == null) {
                return;
            }
            double least = Math.max(1, (int) field(quest, "amount") * plugin.getConfig().getDouble("quest-share-percent", 1) / 100);
            for (Map.Entry<?, ?> e : ((Map<?, ?>) field(quests, "helped")).entrySet()) {
                if ((int) e.getValue() >= least) {
                    entries.computeIfAbsent((UUID) e.getKey(), k -> new Entry()).quests++;
                    plugin.celebrateLater((UUID) e.getKey());
                }
            }
            lastQuest = key;
            dirty = true;
            save();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            questsBroken = true;
            plugin.getLogger().log(Level.WARNING, "Can't count community quests with this version of CommunityQuests.", ex);
        }
    }

    private static Object field(Object of, String name) throws ReflectiveOperationException {
        var f = of.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(of);
    }

    /** The name BossNights shows for a boss, which the server can change in its settings. */
    String bossName(String id) {
        Plugin nights = plugin.getServer().getPluginManager().getPlugin("BossNights");
        if (nights != null) {
            try {
                Class<?> kind = Class.forName("net.thewetty.bossnights.Kind", false, nights.getClass().getClassLoader());
                for (Object k : kind.getEnumConstants()) {
                    if (((Enum<?>) k).name().equalsIgnoreCase(id)) {
                        var title = kind.getDeclaredField("title");
                        title.setAccessible(true);
                        return (String) title.get(k);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // The plain name does the job.
            }
        }
        return id.isEmpty() ? id : id.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + id.substring(1);
    }

    // ---- file -----------------------------------------------------------------

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file.toFile());
        } catch (IOException | InvalidConfigurationException ex) {
            unreadable = true;
            plugin.getLogger().log(Level.SEVERE, "data.yml can't be read. It is left as it is, and nothing new is saved until it is fixed.", ex);
            return;
        }
        lastQuest = y.getString("last-quest", "");
        ConfigurationSection all = y.getConfigurationSection("players");
        for (String id : all == null ? Set.<String>of() : all.getKeys(false)) {
            ConfigurationSection c = all.getConfigurationSection(id);
            Entry e = new Entry();
            e.name = c.getString("name", "");
            e.wins = c.getInt("boss-wins");
            e.quests = c.getInt("quests");
            e.owned = Math.clamp(c.getInt("owned"), 0, Tier.values().length);
            e.blocked = c.getBoolean("blocked");
            e.wear = Tier.of(c.getString("wear", ""));
            e.effectsOff = c.getBoolean("effects-off");
            entries.put(UUID.fromString(id), e);
        }
    }

    void save() {
        if (!dirty || unreadable) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.set("last-quest", lastQuest);
        entries.forEach((id, e) -> {
            if (e.wins + e.quests + e.owned == 0 && !e.effectsOff && !e.blocked) {
                return;
            }
            String at = "players." + id + ".";
            y.set(at + "name", e.name);
            y.set(at + "boss-wins", e.wins);
            y.set(at + "quests", e.quests);
            y.set(at + "owned", e.owned);
            y.set(at + "wear", e.wear == null ? "off" : e.wear.id());
            if (e.blocked) {
                y.set(at + "blocked", true);
            }
            if (e.effectsOff) {
                y.set(at + "effects-off", true);
            }
        });
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("data.yml.tmp");
            Files.writeString(tmp, y.saveToString());
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not save data.yml", ex);
        }
    }
}
