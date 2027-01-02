package net.thewetty.hunts;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/**
 * Golden sparks at the same places every day, for whoever steps on them first. They are only particles, so there is
 * nothing in the world that could be left behind, and Java and Bedrock players see the same.
 * squamas.yml holds the places and what was taken today.
 */
final class Squamas {
    private static final Set<Material> GROUND = Set.of(Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL, Material.MYCELIUM, Material.MOSS_BLOCK,
            Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.STONE, Material.SNOW_BLOCK, Material.TERRACOTTA, Material.MUD);
    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 200, 30), 1.4f);

    private final HuntsPlugin plugin;
    private final Treasure treasure;
    private final File file;
    private YamlConfiguration data = new YamlConfiguration();
    private boolean broken;
    private final List<int[]> places = new ArrayList<>();
    private final Set<Integer> taken = new HashSet<>();
    private final Set<String> heard = new HashSet<>();
    private int looking;
    private int round;

    Squamas(HuntsPlugin plugin, Treasure treasure) {
        this.plugin = plugin;
        this.treasure = treasure;
        this.file = new File(plugin.getDataFolder(), "squamas.yml");
        if (file.exists()) {
            try {
                data.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                broken = true;
                plugin.getLogger().severe("squamas.yml can't be read and is left alone; no squamas until it is repaired or removed: " + e.getMessage());
            }
        }
        for (String s : data.getStringList("places")) {
            String[] v = s.split(" ");
            places.add(new int[] {Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2])});
        }
        taken.addAll(data.getIntegerList("taken"));
    }

    private World world() {
        NamespacedKey k = NamespacedKey.fromString(treasure.settings.getString("squamas.world", ""));
        return k == null ? null : Bukkit.getWorld(k);
    }

    private int set(String name) {
        return treasure.settings.getInt("squamas." + name);
    }

    void read() {
        if (!broken) {
            newDay();
            look();
        }
    }

    private void save() {
        if (broken) {
            return;
        }
        data.set("places", places.stream().map(p -> p[0] + " " + p[1] + " " + p[2]).toList());
        data.set("taken", new ArrayList<>(taken));
        try {
            File next = new File(plugin.getDataFolder(), "squamas.yml.new");
            Files.writeString(next.toPath(), data.saveToString());
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save squamas.yml: " + e.getMessage());
        }
    }

    // ---- days -----------------------------------------------------------------------

    private ZoneId zone() {
        try {
            return ZoneId.of(treasure.settings.getString("squamas.time-zone", "UTC"));
        } catch (DateTimeException e) {
            return ZoneId.of("UTC");
        }
    }

    private boolean newDay() {
        String day = ZonedDateTime.now(zone()).minusHours(set("hour")).toLocalDate().toString();
        if (day.equals(data.getString("day"))) {
            return false;
        }
        data.set("day", day);
        again();
        return true;
    }

    void again() {
        taken.clear();
        heard.clear();
        data.set("players", null);
        save();
    }

    private int used(Player p, String what) {
        return data.getInt("players." + p.getUniqueId() + "." + what);
    }

    /** Counts one more for today, unless the player already had the most. */
    boolean today(Player p, String what, int most) {
        int n = used(p, what);
        if (broken || n >= most) {
            return false;
        }
        data.set("players." + p.getUniqueId() + "." + what, n + 1);
        save();
        return true;
    }

    // ---- showing and taking them --------------------------------------------------------

    /** Twice a second. */
    void tick() {
        if (broken) {
            return;
        }
        if (++round % 40 == 0 && newDay()) {
            if (!places.isEmpty()) {
                Bukkit.broadcast(Component.text("The squamas are back. Watch for golden sparks on the ground, or ask /treasure squamas", NamedTextColor.YELLOW));
            }
            look();
        }
        World w = world();
        if (w == null) {
            return;
        }
        for (Player p : w.getPlayers()) {
            if (!Hunt.fights(p) || p.isDead()) {
                continue;
            }
            for (int i = 0; i < places.size(); i++) {
                int[] at = places.get(i);
                double dx = p.getX() - at[0] - 0.5;
                double dz = p.getZ() - at[2] - 0.5;
                double flat = dx * dx + dz * dz;
                if (flat > 48 * 48 || taken.contains(i) || !w.isChunkLoaded(at[0] >> 4, at[2] >> 4)) {
                    continue;
                }
                settle(w, at);
                double up = p.getY() - at[1];
                if (flat < 1.5 * 1.5 && up > -1.5 && up < 2.5) {
                    take(p, i);
                    continue;
                }
                Location here = new Location(w, at[0] + 0.5, at[1] + 0.4, at[2] + 0.5);
                p.spawnParticle(Particle.DUST, here, 8, 0.25, 0.25, 0.25, 0, GOLD, true);
                p.spawnParticle(Particle.END_ROD, here, 1, 0.1, 0.1, 0.1, 0.02, null, true);
                if (flat < 24 * 24 && heard.add(p.getUniqueId() + " " + i)) {
                    p.playSound(here, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2, 1.5f);
                }
            }
        }
    }

    /** Somebody may have dug or built there since. */
    private static void settle(World w, int[] at) {
        if (!w.getBlockAt(at[0], at[1], at[2]).isPassable() || w.getBlockAt(at[0], at[1] - 1, at[2]).isPassable()) {
            at[1] = w.getHighestBlockYAt(at[0], at[2], HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        }
    }

    private void take(Player p, int i) {
        int had = used(p, "squamas");
        if (!today(p, "squamas", set("most"))) {
            if (heard.add(p.getUniqueId() + " full " + i)) {
                p.sendMessage(Menus.plain("You had your " + set("most") + " squamas for today. This one is for somebody else.", NamedTextColor.YELLOW));
            }
            return;
        }
        // Written down first: a crash must not bring it back.
        taken.add(i);
        save();
        p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 1, 1.6f);
        p.spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 25, 0.3, 0.5, 0.3, 0.2);
        double ball = treasure.settings.getDouble("squamas.dragonball") + had * treasure.settings.getDouble("squamas.dragonball-more");
        double roll = ThreadLocalRandom.current().nextDouble(100);
        List<Integer> beans = treasure.settings.getIntegerList("squamas.beans");
        if (roll < ball) {
            treasure.give(p, Treasure.Kind.DRAGONBALL, 1);
            treasure.shout(p, "in a squama");
            return;
        }
        if (roll >= ball + treasure.settings.getDouble("squamas.meteor") && !beans.isEmpty()) {
            int n = beans.get(ThreadLocalRandom.current().nextInt(beans.size()));
            if (treasure.pay(p, n, "Squama")) {
                return;
            }
        }
        treasure.give(p, Treasure.Kind.METEOR, 1);
        p.sendMessage(Menus.plain("The squama held a meteor. See /treasure", NamedTextColor.GOLD));
    }

    List<String> hint(Player p) {
        List<String> out = new ArrayList<>();
        int left = places.size() - taken.size();
        out.add("You took " + used(p, "squamas") + " of your " + set("most") + " today.");
        if (left <= 0) {
            out.add(places.isEmpty() ? "No places for squamas yet." : "All of today's are gone. They come back at " + hour() + ".");
            return out;
        }
        out.add(left + (left == 1 ? " is" : " are") + " still out there. New ones at " + hour() + ".");
        if (p.getWorld() != world()) {
            out.add("They only lie in the Overworld.");
            return out;
        }
        int[] near = java.util.stream.IntStream.range(0, places.size()).filter(i -> !taken.contains(i)).mapToObj(places::get)
                .min(Comparator.comparingDouble(a -> Math.hypot(a[0] - p.getX(), a[2] - p.getZ()))).orElseThrow();
        double far = Math.hypot(near[0] - p.getX(), near[2] - p.getZ());
        String[] ways = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
        int way = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-(near[0] - p.getX()), near[2] - p.getZ())) / 45), 8);
        out.add(far < 50 ? "The nearest is right here. Look for golden sparks." : "The nearest is about " + Math.max(50, Math.round(far / 50) * 50) + " blocks " + ways[way] + ".");
        return out;
    }

    private String hour() {
        int h = set("hour");
        return (h % 12 == 0 ? 12 : h % 12) + (h % 24 < 12 ? " AM " : " PM ") + (treasure.settings.getString("squamas.time-zone", "").equals("America/New_York") ? "Eastern" : zone().getId());
    }

    // ---- finding places ------------------------------------------------------------------

    List<String> list() {
        List<String> out = new ArrayList<>();
        out.add(places.size() + " of " + set("places") + " places, " + taken.size() + " taken today" + (looking > 0 ? ", still looking" : "") + ".");
        for (int i = 0; i < places.size(); i++) {
            int[] a = places.get(i);
            out.add(a[0] + " " + a[1] + " " + a[2] + (taken.contains(i) ? " (taken)" : ""));
        }
        return out;
    }

    void move() {
        places.clear();
        again();
        look();
    }

    /** Fills up what is missing, one try at a time, so it never holds the server up. */
    private void look() {
        boolean idle = looking <= 0;
        looking = places.size() < set("places") && world() != null ? 3000 : 0;
        if (idle && looking > 0) {
            next();
        }
    }

    private void next() {
        World w = world();
        if (places.size() >= set("places") || w == null || --looking <= 0) {
            looking = 0;
            plugin.getLogger().info("Squamas: " + places.size() + " of " + set("places") + " places.");
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double turn = r.nextDouble(2 * Math.PI);
        double near = Math.max(0, set("nearest"));
        double far = Math.sqrt(r.nextDouble(near * near, Math.pow(Math.max(near + 50, set("farthest")), 2)));
        Location spawn = w.getSpawnLocation();
        int x = (int) Math.floor(spawn.getX() + Math.cos(turn) * far);
        int z = (int) Math.floor(spawn.getZ() + Math.sin(turn) * far);
        if (!w.getWorldBorder().isInside(new Location(w, x, 64, z)) || places.stream().anyMatch(p -> Math.hypot(p[0] - x, p[2] - z) < set("apart"))) {
            later();
            return;
        }
        // false: never makes new land.
        w.getChunkAtAsync(x >> 4, z >> 4, false).whenComplete((c, problem) -> {
            if (c != null && places.size() < set("places") && good(c, x, z)) {
                places.add(new int[] {x, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1, z});
                save();
            }
            later();
        });
    }

    private void later() {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, this::next, 1);
        }
    }

    /** Natural ground under the open sky, in a chunk where nobody lives. */
    private static boolean good(Chunk c, int x, int z) {
        World w = c.getWorld();
        int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block up = w.getBlockAt(x, y + 1, z);
        return GROUND.contains(w.getBlockAt(x, y, z).getType()) && up.isPassable() && !up.isLiquid()
                && c.getInhabitedTime() < 20L * 60 * 30 && c.getTileEntities(false).length == 0;
    }
}
