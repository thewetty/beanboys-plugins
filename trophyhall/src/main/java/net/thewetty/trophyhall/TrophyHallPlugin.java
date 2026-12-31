package net.thewetty.trophyhall;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;

public final class TrophyHallPlugin extends JavaPlugin implements Listener {
    private static final TextColor[] MEDALS = {
        TextColor.color(0xFFD700), TextColor.color(0xD5DCE4), TextColor.color(0xE09A5B)};
    private static final int CLEAR_BLOCKS = 4;

    private record Skin(String value, String signature) { }

    private record Row(UUID id, String name, long score) { }

    private final Map<String, Trophy> trophies = new LinkedHashMap<>();
    private final List<Stand> stands = new ArrayList<>();
    /** Trophy id to scores by player. */
    private final Map<String, Map<UUID, Long>> scores = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Skin> skins = new HashMap<>();
    private final Map<String, UUID> holders = new HashMap<>();
    /** Offline players whose saved statistics are still to be read, one per tick. */
    private final Deque<OfflinePlayer> unread = new ArrayDeque<>();
    private final Set<UUID> skinAsked = new HashSet<>();
    private File dataFile;
    private Hall hall;
    private boolean dirty;
    private boolean ready;
    private long ticks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        hall = new Hall(getDataFolder());
        loadData();
        loadTrophies();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 1L);
    }

    @Override
    public void onDisable() {
        stands.forEach(Stand::despawn);
        saveData();
    }

    // ---- setup and saved data -------------------------------------------

    private void loadTrophies() {
        trophies.clear();
        ConfigurationSection all = getConfig().getConfigurationSection("trophies");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                try {
                    String key = id.toLowerCase(Locale.ROOT);
                    trophies.put(key, Trophy.parse(key, all.getConfigurationSection(id)));
                } catch (RuntimeException e) {
                    getLogger().warning("Trophy '" + id + "' in config.yml is skipped: " + e.getMessage());
                }
            }
        }
        scores.clear();
        unread.clear();
        unread.addAll(List.of(Bukkit.getOfflinePlayers()));
        ready = false;
    }

    private void loadData() {
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration data = new YamlConfiguration();
        try {
            data.load(dataFile);
        } catch (Exception e) {
            // Never overwrite a file that could not be read: it lists where the trophies stand.
            File kept = new File(getDataFolder(), "data-unreadable-" + System.currentTimeMillis() + ".yml");
            boolean moved = dataFile.renameTo(kept);
            getLogger().log(Level.SEVERE, "data.yml can't be read" + (moved ? "; kept as " + kept.getName() : ""), e);
            return;
        }
        for (Map<?, ?> m : data.getMapList("stands")) {
            try {
                stands.add(new Stand((String) m.get("trophy"), (String) m.get("world"), num(m, "x"), num(m, "y"),
                        num(m, "z"), (float) num(m, "yaw")));
            } catch (RuntimeException e) {
                getLogger().warning("A stand in data.yml is skipped: " + m);
            }
        }
        ConfigurationSection h = data.getConfigurationSection("holders");
        if (h != null) {
            h.getKeys(false).forEach(k -> holders.put(k, UUID.fromString(h.getString(k))));
        }
        ConfigurationSection s = data.getConfigurationSection("skins");
        if (s != null) {
            s.getKeys(false).forEach(k -> skins.put(UUID.fromString(k),
                    new Skin(s.getString(k + ".value"), s.getString(k + ".signature"))));
        }
    }

    private static double num(Map<?, ?> m, String key) {
        return ((Number) m.get(key)).doubleValue();
    }

    private void saveData() {
        if (!dirty) {
            return;
        }
        YamlConfiguration data = new YamlConfiguration();
        data.set("stands", stands.stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("trophy", s.trophyId);
            m.put("world", s.world);
            m.put("x", s.x);
            m.put("y", s.y);
            m.put("z", s.z);
            m.put("yaw", (double) s.yaw);
            return m;
        }).toList());
        holders.forEach((k, v) -> data.set("holders." + k, v.toString()));
        skins.forEach((k, v) -> {
            data.set("skins." + k + ".value", v.value());
            data.set("skins." + k + ".signature", v.signature());
        });
        try {
            // Written beside the old file first, so a crash can't leave half a file.
            File next = new File(getDataFolder(), "data.yml.new");
            data.save(next);
            java.nio.file.Files.move(next.toPath(), dataFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Can't save data.yml", e);
        }
    }

    // ---- scores ----------------------------------------------------------

    private void tick() {
        OfflinePlayer next = unread.poll();
        if (next != null) {
            if (!next.isOnline()) {
                read(next);
            }
            return;
        }
        if (!ready || ++ticks % (20L * Math.max(1, getConfig().getInt("check-seconds", 5))) == 0) {
            Bukkit.getOnlinePlayers().forEach(p -> {
                read(p);
                rememberSkin(p);
            });
            ready = true;
            findHolders();
            refresh();
            saveData();
        } else if (ticks % 20 == 0) {
            refresh(); // brings statues back soon after their chunk loads
        }
    }

    private void read(OfflinePlayer p) {
        String name = p.getName();
        if (name == null) {
            return;
        }
        names.put(p.getUniqueId(), name);
        for (Trophy t : trophies.values()) {
            scores.computeIfAbsent(t.id(), k -> new HashMap<>()).put(p.getUniqueId(), t.read(p));
        }
    }

    private List<Row> ranking(Trophy t) {
        List<String> exclude = getConfig().getStringList("exclude");
        UUID holder = holders.get(t.id());
        return scores.getOrDefault(t.id(), Map.of()).entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(e -> new Row(e.getKey(), names.get(e.getKey()), e.getValue()))
                .filter(r -> exclude.stream().noneMatch(r.name()::equalsIgnoreCase))
                // On a tie the current holder keeps the trophy: it takes a better score to win it.
                .sorted(Comparator.comparingLong(Row::score).reversed()
                        .thenComparing(r -> !r.id().equals(holder))
                        .thenComparing(Row::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private void findHolders() {
        for (Trophy t : trophies.values()) {
            List<Row> rows = ranking(t);
            UUID now = rows.isEmpty() ? null : rows.getFirst().id();
            UUID before = holders.get(t.id());
            if (java.util.Objects.equals(now, before)) {
                continue;
            }
            dirty = true;
            if (now == null) {
                holders.remove(t.id());
                continue;
            }
            holders.put(t.id(), now);
            List<Stand> placed = stands.stream().filter(s -> s.trophyId.equals(t.id())).toList();
            if (before != null && !placed.isEmpty() && getConfig().getBoolean("announce", true)) {
                announce(t, rows.getFirst(), names.get(before));
                placed.forEach(Stand::celebrate);
            }
        }
    }

    private void announce(Trophy t, Row winner, String loser) {
        TextComponent.Builder msg = Component.text().color(NamedTextColor.GRAY)
                .append(Component.text(winner.name(), NamedTextColor.WHITE))
                .append(Component.text(loser == null ? " now holds the " : " took the "))
                .append(Component.text(t.title(), t.color()))
                .append(Component.text(loser == null ? " trophy" : " trophy from "));
        if (loser != null) {
            msg.append(Component.text(loser, NamedTextColor.WHITE));
        }
        msg.append(Component.text(" with " + t.format(winner.score()) + "!"));
        Bukkit.broadcast(msg.build());
        Bukkit.getOnlinePlayers().forEach(p -> p.playSound(Sound.sound(
                Key.key("minecraft:ui.toast.challenge_complete"), Sound.Source.MASTER, 0.6f, 1f), Sound.Emitter.self()));
    }

    // ---- statues ---------------------------------------------------------

    private void refresh() {
        for (Stand s : stands) {
            Trophy t = trophies.get(s.trophyId);
            if (t == null) {
                s.despawn();
            } else if (s.loaded()) {
                List<Row> rows = ranking(t);
                s.update(t, label(t, rows), rows.isEmpty() ? null : profile(rows.getFirst()));
            }
        }
    }

    private Component label(Trophy t, List<Row> rows) {
        TextComponent.Builder out = Component.text()
                .append(Component.text(t.title(), t.color(), TextDecoration.BOLD));
        if (rows.isEmpty()) {
            return out.append(Component.text("\nNobody yet", NamedTextColor.GRAY)).build();
        }
        int shown = Math.min(rows.size(), Math.max(1, getConfig().getInt("places-shown", 3)));
        for (int i = 0; i < shown; i++) {
            Row r = rows.get(i);
            out.append(Component.text("\n" + (i + 1) + ". " + r.name() + "  ",
                    i < MEDALS.length ? MEDALS[i] : NamedTextColor.GRAY));
            out.append(Component.text(t.format(r.score()), NamedTextColor.WHITE));
        }
        return out.build();
    }

    private PlayerProfile profile(Row r) {
        PlayerProfile p = Bukkit.createProfile(r.id(), r.name());
        Skin skin = skins.get(r.id());
        if (skin != null) {
            p.setProperty(new ProfileProperty("textures", skin.value(), skin.signature()));
        } else if (r.id().getMostSignificantBits() != 0 && Bukkit.getOnlineMode() && skinAsked.add(r.id())) {
            // Not seen since the plugin was installed: ask Mojang once. Bedrock ids start with zeros and aren't there.
            Bukkit.createProfile(r.id(), r.name()).update().thenAccept(full -> {
                if (isEnabled()) {
                    getServer().getScheduler().runTask(this, () -> storeSkin(r.id(), full));
                }
            });
        }
        return p;
    }

    private void rememberSkin(Player p) {
        storeSkin(p.getUniqueId(), p.getPlayerProfile());
    }

    private void storeSkin(UUID id, PlayerProfile from) {
        for (ProfileProperty prop : from.getProperties()) {
            if (prop.getName().equals("textures")) {
                Skin old = skins.get(id);
                // The text also holds a timestamp, so it changes at every login. That is once per visit at most.
                if (old == null || !old.value().equals(prop.getValue())) {
                    skins.put(id, new Skin(prop.getValue(), prop.getSignature()));
                    dirty = true;
                }
            }
        }
    }

    private boolean ours(Entity e) {
        return stands.stream().anyMatch(s -> s.owns(e));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        read(e.getPlayer());
        rememberSkin(e.getPlayer());
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        // A /kill still works. The statue comes back within a second.
        if (e.getEntity() instanceof Mannequin && e.getCause() != EntityDamageEvent.DamageCause.KILL
                && ours(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Mannequin && ours(e.getEntity())) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof Mannequin && ours(e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteractAt(PlayerInteractAtEntityEvent e) {
        onInteract(e);
    }

    // ---- commands --------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (action.isEmpty() || !sender.hasPermission("trophyhall.admin")) {
            showAll(sender);
            return true;
        }
        switch (action) {
            case "place" -> {
                Trophy t = args.length < 2 ? null : trophies.get(args[1].toLowerCase(Locale.ROOT));
                if (t == null) {
                    say(sender, "Use: trophies place <" + String.join("|", trophies.keySet()) + "> [player]");
                    return true;
                }
                Player who = who(sender, args, 2);
                if (who != null) {
                    place(sender, who, t);
                }
            }
            case "remove" -> {
                Player who = who(sender, args, 1);
                if (who != null) {
                    remove(sender, who);
                }
            }
            case "list" -> {
                say(sender, stands.isEmpty() ? "No trophies are placed yet." : stands.size() + " placed:");
                stands.forEach(s -> say(sender, String.format(Locale.US, "%s at %.0f %.0f %.0f in %s",
                        s.trophyId, Math.floor(s.x), s.y, Math.floor(s.z), s.world)));
            }
            case "reload" -> {
                reloadConfig();
                stands.forEach(Stand::despawn);
                loadTrophies();
                say(sender, "Reloaded " + trophies.size() + " trophies.");
            }
            case "hall" -> hall(sender, String.join(" ", args).toLowerCase(Locale.ROOT));
            default -> say(sender, "Use: trophies place, remove, list, reload or hall");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("trophyhall.admin")) {
            return List.of();
        }
        Stream<String> options = args.length == 1 ? Stream.of("place", "remove", "list", "reload", "hall")
                : args.length == 2 && args[0].equalsIgnoreCase("place") ? new TreeSet<>(trophies.keySet()).stream()
                : args[0].equalsIgnoreCase("hall")
                ? (args.length == 2 ? Stream.of("build", "undo") : args.length == 3 ? Stream.of("confirm") : Stream.of())
                : Bukkit.getOnlinePlayers().stream().map(Player::getName);
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    /** The hall on the hill north of the spawn bridge: build it with its trophies and protection, or take it away again. */
    private void hall(CommandSender sender, String typed) {
        try {
            if (typed.equals("hall build confirm")) {
                if (!(sender instanceof Player p)) {
                    say(sender, "Type this in the game, so that you can see it happen.");
                    return;
                }
                if (!hall.designed()) {
                    say(sender, "There is no design yet: plugins/TrophyHall/hall.txt is missing.");
                    return;
                }
                Hall.Design plan = hall.read();
                String no = hall.build(plan);
                if (no != null) {
                    say(sender, no);
                    return;
                }
                for (Hall.Spot s : plan.spots()) {
                    if (trophies.containsKey(s.trophy())) {
                        stands.add(new Stand(s.trophy(), Hall.WORLD, s.x(), s.y(), s.z(), s.yaw()));
                    }
                }
                dirty = true;
                saveData();
                if (ready) {
                    refresh();
                }
                double[] at = plan.arrive();
                p.teleport(new Location(Hall.world(), at[0], at[1], at[2], (float) at[3], (float) at[4]));
                say(p, "The trophy hall is up, with its trophies.");
                // BeanBank protects the square around the player and says so in chat.
                if (getServer().getPluginManager().isPluginEnabled("BeanBank")) {
                    p.performCommand("land server " + plan.land() + " Trophy Hall");
                } else {
                    say(p, "It is NOT protected, because BeanBank is not running.");
                }
            } else if (typed.equals("hall undo confirm")) {
                if (!hall.built()) {
                    say(sender, "The hall is not there.");
                    return;
                }
                Set<String> taken = hall.taken();
                stands.removeIf(s -> {
                    boolean inside = s.world.equals(Hall.WORLD) && taken.contains(s.base().getBlockX() + " " + s.base().getBlockY() + " "
                            + s.base().getBlockZ());
                    if (inside) {
                        s.despawn();
                    }
                    return inside;
                });
                dirty = true;
                saveData();
                say(sender, "Put back " + hall.undo() + " blocks. To free the land as well, stand there and type /land remove.");
            } else {
                say(sender, hall.built() ? "The trophy hall is built. To take it away and put the land back: /trophies hall undo confirm"
                        : hall.designed() ? "The trophy hall is not built yet. To build it: /trophies hall build confirm"
                        : "There is no design yet: plugins/TrophyHall/hall.txt is missing.");
            }
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Trophy hall", e);
            say(sender, "That went wrong, see the console: " + e.getMessage());
        }
    }

    private static void say(CommandSender to, String text) {
        to.sendMessage(Component.text(text, NamedTextColor.GRAY));
    }

    /** The named player, or the one typing. From the console a name is needed, because places are picked by looking. */
    private static Player who(CommandSender sender, String[] args, int index) {
        if (args.length > index) {
            Player p = Bukkit.getPlayerExact(args[index]);
            if (p == null) {
                say(sender, args[index] + " is not online.");
            }
            return p;
        }
        if (sender instanceof Player p) {
            return p;
        }
        say(sender, "From the console, add the name of the player who is looking at the spot.");
        return null;
    }

    private void showAll(CommandSender to) {
        if (!ready) {
            say(to, "Still counting, try again in a moment.");
            return;
        }
        trophies.values().forEach(t -> to.sendMessage(label(t, ranking(t))));
    }

    private void place(CommandSender sender, Player who, Trophy t) {
        RayTraceResult hit = who.rayTraceBlocks(8, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() != BlockFace.UP) {
            say(sender, "Look at the top of the block it should stand on, from up to 8 blocks away.");
            return;
        }
        Location at = hit.getHitBlock().getLocation().add(0.5, 0, 0.5);
        at.setY(hit.getHitPosition().getY());
        for (int i = 0; i < CLEAR_BLOCKS; i++) {
            if (!at.clone().add(0, i + 0.01, 0).getBlock().isPassable()) {
                say(sender, "It needs " + CLEAR_BLOCKS + " blocks of free space above that spot.");
                return;
            }
        }
        for (Stand s : stands) {
            if (s.world.equals(at.getWorld().getName()) && s.base().distanceSquared(at) < 1) {
                say(sender, "There is already a trophy on that spot. Remove it first.");
                return;
            }
        }
        // Faces the player, turned to the nearest eighth so that rows line up.
        float yaw = Location.normalizeYaw(Math.round((who.getYaw() + 180) / 45f) * 45f);
        stands.add(new Stand(t.id(), at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), yaw));
        dirty = true;
        saveData();
        if (ready) {
            refresh();
        }
        say(sender, "Placed: " + t.title() + ". To undo, stand next to it and use: trophies remove");
    }

    private void remove(CommandSender sender, Player who) {
        Stand nearest = stands.stream()
                .filter(s -> s.world.equals(who.getWorld().getName()))
                .min(Comparator.comparingDouble(s -> s.base().distanceSquared(who.getLocation()))).orElse(null);
        if (nearest == null || nearest.base().distance(who.getLocation()) > 5) {
            say(sender, "No trophy within 5 blocks.");
            return;
        }
        nearest.despawn();
        stands.remove(nearest);
        dirty = true;
        saveData();
        say(sender, "Removed: " + nearest.trophyId);
    }
}
