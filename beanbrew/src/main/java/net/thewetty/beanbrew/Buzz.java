package net.thewetty.beanbrew;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** How many drinks somebody is on right now, and what that does to them. It fades one drink at a time. */
final class Buzz implements Listener {

    private static final NamespacedKey KEY = new NamespacedKey("beanbrew", "buzz");
    private static final long HEARTS_AGAIN_MS = 300_000;
    private static final long CHEERS_MS = 10_000;
    private static final double CHEERS_BLOCKS = 6;

    private final BeanBrewPlugin plugin;

    private static final class State {
        volatile int level;
        /** Seconds until one drink wears off. */
        int left;
        long hearts;
        long drank;
        long cheered;
        int hiccup = 5;
    }

    /** Chat looks at this from another thread. */
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    /** When the extra hearts may come again. Kept through a relog, so leaving is no shortcut. */
    private final Map<UUID, Long> hearts = new HashMap<>();
    private int clock;

    Buzz(BeanBrewPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::second, 20, 20);
    }

    int secondsPerCan() {
        return Math.clamp(plugin.getConfig().getInt("seconds-per-can", 150), 10, 3600);
    }

    int tooMany() {
        return Math.max(2, plugin.getConfig().getInt("too-many", 5));
    }

    private int cutOff() {
        return Math.max(tooMany(), plugin.getConfig().getInt("cut-off", 7));
    }

    int level(Player p) {
        State s = states.get(p.getUniqueId());
        return s == null ? 0 : s.level;
    }

    boolean isCutOff(Player p) {
        return level(p) >= cutOff();
    }

    /** One more. Juice counts too, but never past the good part. */
    void drink(Player p, Drinks.Kind kind) {
        State s = states.computeIfAbsent(p.getUniqueId(), id -> new State());
        int before = s.level;
        int most = kind == Drinks.Kind.BEER ? cutOff() : tooMany() - 1;
        s.level = Math.max(before, Math.min(most, before + 1));
        s.left = secondsPerCan();
        s.drank = System.currentTimeMillis();
        cheers(p, s);
        if (s.level >= 4 && s.level < tooMany() && s.drank >= hearts.getOrDefault(p.getUniqueId(), 0L)) {
            hearts.put(p.getUniqueId(), s.drank + HEARTS_AGAIN_MS);
            give(p, PotionEffectType.ABSORPTION, secondsPerCan() * 20);
        }
        if (s.level >= tooMany() && before < tooMany()) {
            s.hiccup = 3;
        }
        apply(p, s);
        keep(p, s);
        p.sendActionBar(describe(s.level));
    }

    private Component describe(int level) {
        if (level >= tooMany()) {
            return Component.text(level + " deep. That was one too many.", NamedTextColor.RED);
        }
        String[] good = {"speed", "haste", "jump", "extra hearts"};
        return Component.text(level + (level == 1 ? " drink: " : " drinks: ") + String.join(", ", List.of(good).subList(0, Math.min(4, level))), NamedTextColor.GREEN);
    }

    /** Two people drinking side by side. */
    private void cheers(Player p, State s) {
        for (Player other : p.getWorld().getPlayers()) {
            State o = states.get(other.getUniqueId());
            if (other.equals(p) || o == null || s.drank - o.drank > CHEERS_MS || other.isDead() || !p.canSee(other)
                    || other.getLocation().distanceSquared(p.getLocation()) > CHEERS_BLOCKS * CHEERS_BLOCKS
                    || s.drank - s.cheered < CHEERS_MS || s.drank - o.cheered < CHEERS_MS) {
                continue;
            }
            s.cheered = o.cheered = s.drank;
            s.left += secondsPerCan() / 4;
            o.left += secondsPerCan() / 4;
            plugin.tell(p, "Cheers, " + other.getName() + "! It lasts a little longer together.");
            plugin.tell(other, "Cheers, " + p.getName() + "! It lasts a little longer together.");
            Location middle = p.getEyeLocation().add(other.getEyeLocation()).multiply(0.5);
            p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, middle, 8, 0.3, 0.3, 0.3, 0);
            plugin.soundAt(p, "minecraft:block.glass.hit", 1.8f);
            return;
        }
    }

    /** Milk, death, or an op. */
    void clear(Player p) {
        states.remove(p.getUniqueId());
        p.getPersistentDataContainer().remove(KEY);
    }

    /** Milk takes effects away by itself; an op's "sober" has to. Only ours are short and weak enough to match. */
    void sober(Player p) {
        clear(p);
        for (PotionEffect e : List.copyOf(p.getActivePotionEffects())) {
            if (e.getAmplifier() == 0 && !e.hasParticles() && !e.isAmbient() && e.getDuration() <= SHOWN) {
                p.removePotionEffect(e.getType());
            }
        }
    }

    private void second() {
        clock++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            State s = states.get(p.getUniqueId());
            if (s == null || p.isDead()) {
                continue;
            }
            if (--s.left <= 0) {
                s.level--;
                s.left = secondsPerCan();
                if (s.level <= 0) {
                    clear(p);
                    p.sendActionBar(Component.text("It wore off.", NamedTextColor.GRAY));
                    continue;
                }
                apply(p, s);
            }
            if (s.level >= tooMany() && plugin.kindFor(p) == Drinks.Kind.JUICE) {
                s.level = tooMany() - 1;
            }
            if (clock % 4 == 0) {
                apply(p, s);
            }
            if (s.level >= tooMany() && --s.hiccup <= 0) {
                s.hiccup = ThreadLocalRandom.current().nextInt(6, 14);
                hiccup(p);
            }
        }
    }

    /** Given again every few seconds, so it ends soon after the drink does. The wobble needs longer to look smooth. */
    private static final int SHOWN = 160;

    private void apply(Player p, State s) {
        if (s.level >= tooMany()) {
            give(p, PotionEffectType.SLOWNESS, SHOWN);
            if (plugin.getConfig().getBoolean("wobble", true)) {
                give(p, PotionEffectType.NAUSEA, SHOWN);
            }
            return;
        }
        PotionEffectType[] good = {PotionEffectType.SPEED, PotionEffectType.HASTE, PotionEffectType.JUMP_BOOST};
        for (int i = 0; i < Math.min(good.length, s.level); i++) {
            give(p, good[i], SHOWN);
        }
    }

    /** The game keeps whatever is stronger, so a real potion or a beacon is never made worse. */
    private static void give(Player p, PotionEffectType type, int ticks) {
        p.addPotionEffect(new PotionEffect(type, ticks, 0, false, false, true));
    }

    @SuppressWarnings("deprecation") // What the player's game says is good enough for a hiccup.
    private void hiccup(Player p) {
        plugin.soundAt(p, "minecraft:entity.frog.ambient", 1.8f);
        p.sendActionBar(Component.text("*hic*", NamedTextColor.YELLOW));
        if (p.isOnGround() && !p.isSneaking() && !p.isInsideVehicle() && !p.isSleeping()) {
            Vector v = p.getVelocity();
            p.setVelocity(v.setY(0.25));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        State s = states.get(e.getPlayer().getUniqueId());
        if (s != null && s.level >= tooMany()) {
            e.message(e.message().append(Component.text(" *hic*")));
        }
    }

    // ---- through a relog -----------------------------------------------

    private static void keep(Player p, State s) {
        p.getPersistentDataContainer().set(KEY, PersistentDataType.INTEGER_ARRAY, new int[] {s.level, s.left});
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        load(e.getPlayer());
    }

    void load(Player p) {
        int[] kept = p.getPersistentDataContainer().get(KEY, PersistentDataType.INTEGER_ARRAY);
        if (kept != null && kept.length == 2 && kept[0] > 0) {
            State s = new State();
            s.level = Math.min(kept[0], cutOff());
            s.left = kept[1];
            states.put(p.getUniqueId(), s);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        save(e.getPlayer());
        states.remove(e.getPlayer().getUniqueId());
    }

    void save(Player p) {
        State s = states.get(p.getUniqueId());
        if (s != null) {
            keep(p, s);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        clear(e.getEntity());
    }
}
