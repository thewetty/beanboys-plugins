package net.thewetty.hunts;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * Tells hunting from farming. A monster counts when it came by itself, a player did at least half of the work, and not
 * many others died around there lately. A place where far too many died is remembered as a grinder for days.
 * The world is counted in cubes of 16 blocks, always together with the cubes around them.
 */
final class Grinders implements Listener {
    private record Cube(String world, int x, int y, int z) {
        static Cube of(Location l) {
            return new Cube(l.getWorld().getKey().toString(), l.getBlockX() >> 4, l.getBlockY() >> 4, l.getBlockZ() >> 4);
        }

        List<Cube> around() {
            List<Cube> all = new ArrayList<>(27);
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    for (int c = -1; c <= 1; c++) {
                        all.add(new Cube(world, x + a, y + b, z + c));
                    }
                }
            }
            return all;
        }
    }

    private static final double HALF_LIFE = 3_600_000;

    private final HuntsPlugin plugin;
    private final File file;
    private final NamespacedKey key;
    private boolean broken;
    /** Kills in a cube, halved for every hour that passes, and when that was worked out. */
    private final Map<Cube, double[]> heat = new HashMap<>();
    /** Known grinders, and the last day something died there. */
    private final Map<Cube, Long> known = new HashMap<>();

    Grinders(HuntsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "grinders.yml");
        this.key = new NamespacedKey(plugin, "hurt");
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            plugin.getLogger().severe("grinders.yml can't be read and is left alone: " + e.getMessage());
            return;
        }
        ConfigurationSection s = y.getConfigurationSection("grinders");
        for (String id : s == null ? List.<String>of() : s.getKeys(false)) {
            String[] v = id.split(" ");
            known.put(new Cube(v[0], Integer.parseInt(v[1]), Integer.parseInt(v[2]), Integer.parseInt(v[3])), s.getLong(id));
        }
    }

    private int set(String name) {
        return plugin.treasure.settings.getInt("grinders." + name);
    }

    private static long day() {
        return LocalDate.now(ZoneOffset.UTC).toEpochDay();
    }

    private void save() {
        if (broken) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        known.forEach((c, d) -> y.set("grinders." + c.world + " " + c.x + " " + c.y + " " + c.z, d));
        try {
            File next = new File(plugin.getDataFolder(), "grinders.yml.new");
            Files.writeString(next.toPath(), y.saveToString());
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save grinders.yml: " + e.getMessage());
        }
    }

    /** Remembered on the monster itself, so nothing piles up here. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Enemy && e.getEntity() instanceof LivingEntity m && HuntsPlugin.source(e.getDamager()) instanceof Player) {
            double before = m.getPersistentDataContainer().getOrDefault(key, PersistentDataType.DOUBLE, 0.0);
            m.getPersistentDataContainer().set(key, PersistentDataType.DOUBLE, before + Math.min(e.getFinalDamage(), m.getHealth()));
        }
    }

    /** Call this for every monster a player kills, also those that can't pay: they show where the grinders are. */
    boolean hunted(LivingEntity m) {
        Cube here = Cube.of(m.getLocation());
        boolean farm = crowded(here);
        if (farm || m.fromMobSpawner() || m.getEntitySpawnReason() != null && switch (m.getEntitySpawnReason()) {
            case SPAWNER, TRIAL_SPAWNER, SPAWNER_EGG, DISPENSE_EGG, RAID, SLIME_SPLIT, NETHER_PORTAL, SILVERFISH_BLOCK, ENDER_PEARL, REINFORCEMENTS -> true;
            default -> false;
        }) {
            return false;
        }
        // Falls, water and the like did the rest: that's a grinder with a player at the end of it.
        double own = m.getPersistentDataContainer().getOrDefault(key, PersistentDataType.DOUBLE, 0.0);
        var most = m.getAttribute(Attribute.MAX_HEALTH);
        return most == null || own >= most.getValue() * set("own-damage") / 100.0;
    }

    private boolean crowded(Cube here) {
        long now = System.currentTimeMillis();
        if (heat.size() > 4000) {
            heat.values().removeIf(h -> now(h, now) < 0.5);
        }
        double[] mine = heat.computeIfAbsent(here, c -> new double[] {0, now});
        mine[0] = now(mine, now) + 1;
        mine[1] = now;
        double sum = 0;
        boolean farm = false;
        for (Cube c : here.around()) {
            double[] h = heat.get(c);
            sum += h == null ? 0 : now(h, now);
            Long last = known.get(c);
            if (last != null && day() - last > set("days")) {
                known.remove(c);
                save();
            } else if (last != null) {
                farm = true;
                if (last != day()) {
                    known.put(c, day());
                    save();
                }
            }
        }
        if (!farm && sum >= set("farm")) {
            known.put(here, day());
            save();
            plugin.getLogger().info("A mob grinder near " + words(here) + ": no meteors or dragonballs there.");
        }
        return farm || sum > set("quiet");
    }

    private static double now(double[] h, long now) {
        return h[0] * Math.pow(0.5, (now - h[1]) / HALF_LIFE);
    }

    private static String words(Cube c) {
        return (c.x * 16 + 8) + " " + (c.y * 16 + 8) + " " + (c.z * 16 + 8) + " in " + c.world.replace("minecraft:", "");
    }

    List<String> list() {
        List<String> out = new ArrayList<>();
        out.add(known.size() + (known.size() == 1 ? " mob grinder is known." : " mob grinders are known.") + " Monsters there give no meteors or dragonballs.");
        Map<String, Long> sorted = new TreeMap<>();
        known.forEach((c, d) -> sorted.put(words(c), d));
        sorted.forEach((w, d) -> out.add(w + ", last used " + LocalDate.ofEpochDay(d)));
        return out;
    }

    void forget() {
        known.clear();
        heat.clear();
        save();
    }
}
