package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Looks for an open place where nobody lives. It only reads, and only chunks that exist already, so it never
 * makes new terrain. A place counts as wild when players have spent next to no time around it and nothing
 * that looks built is within about 70 blocks.
 */
final class SpotFinder {
    /** Chunks on every side of the middle one. */
    private static final int REACH = 4;
    private static final Set<Material> BUILT = built();

    private final Plugin plugin;
    private final World world;
    private final int near;
    private final int far;
    private final long quietTicks;
    private int triesLeft;
    /** Why places were turned down, for the log. */
    private final java.util.Map<String, Integer> no = new java.util.TreeMap<>();
    private final CompletableFuture<Location> answer = new CompletableFuture<>();

    SpotFinder(Plugin plugin, World world) {
        this.plugin = plugin;
        this.world = world;
        this.near = Math.max(0, plugin.getConfig().getInt("schedule.nearest"));
        this.far = Math.max(near + 100, plugin.getConfig().getInt("schedule.farthest"));
        this.quietTicks = 20L * 60 * Math.max(1, plugin.getConfig().getInt("schedule.quiet-minutes"));
        this.triesLeft = 5000;
    }

    private static Set<Material> built() {
        Set<Material> set = EnumSet.noneOf(Material.class);
        String[] parts = {"PLANKS", "BRICK", "GLASS", "WOOL", "CARPET", "CONCRETE", "GLAZED", "TORCH", "RAIL", "DOOR", "FENCE", "STAIRS",
                "SLAB", "_WALL", "_BED", "CHEST", "SHULKER", "FURNACE", "SMOKER", "FARMLAND", "WHEAT", "CARROTS", "POTATOES", "BEETROOTS",
                "LANTERN", "SIGN", "LADDER", "COBBLESTONE", "POLISHED", "QUARTZ", "STRIPPED", "HOPPER", "REDSTONE_WIRE", "REPEATER",
                "COMPARATOR", "PISTON", "OBSERVER", "DISPENSER", "DROPPER", "SCAFFOLDING", "HAY_BLOCK", "DIRT_PATH", "BOOKSHELF",
                "CRAFTING", "OBSIDIAN", "PORTAL", "ANVIL", "BARREL", "BANNER", "CAMPFIRE", "COMPOSTER", "BELL", "LEVER", "BUTTON",
                "PRESSURE_PLATE", "TRIPWIRE", "POTTED", "CANDLE", "TNT", "BEACON", "CAULDRON", "IRON_BLOCK", "GOLD_BLOCK",
                "DIAMOND_BLOCK", "EMERALD_BLOCK", "COPPER_BLOCK", "CUT_COPPER", "IRON_BARS", "_HEAD", "TARGET", "NOTE_BLOCK"};
        for (Material m : Material.values()) {
            if (m.isLegacy() || !m.isBlock() || m == Material.BEDROCK) {
                continue;
            }
            for (String part : parts) {
                if (m.name().toUpperCase(Locale.ROOT).contains(part)) {
                    set.add(m);
                    break;
                }
            }
        }
        return set;
    }

    /** Finishes on the main thread, with null if there is no such place. */
    CompletableFuture<Location> find() {
        for (int i = 0; i < 6; i++) {
            next();
        }
        return answer;
    }

    private void next() {
        if (answer.isDone()) {
            return;
        }
        if (triesLeft-- <= 0) {
            plugin.getLogger().info("No place for a boss night in " + world.getName() + ". Turned down: " + no + ".");
            answer.complete(null);
            return;
        }
        double turn = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
        // The square root spreads the places evenly over the ring.
        double r = Math.sqrt(ThreadLocalRandom.current().nextDouble((double) near * near, (double) far * far));
        Location spawn = world.getSpawnLocation();
        int cx = (int) Math.floor((spawn.getX() + Math.cos(turn) * r) / 16);
        int cz = (int) Math.floor((spawn.getZ() + Math.sin(turn) * r) / 16);
        if (!world.getWorldBorder().isInside(new Location(world, (cx - REACH) * 16, 64, (cz - REACH) * 16))
                || !world.getWorldBorder().isInside(new Location(world, (cx + REACH + 1) * 16, 64, (cz + REACH + 1) * 16))) {
            later("outside the border");
            return;
        }
        // The middle first: most places are ruled out by one chunk.
        load(cx, cz).whenComplete((middle, problem) -> {
            if (problem != null) {
                answer.completeExceptionally(problem);
            } else if (middle == null) {
                later("not explored yet");
            } else if (!quiet(middle)) {
                later("players spend time there");
            } else if (!level(middle.getChunkSnapshot(true, false, false))) {
                later("water or a slope");
            } else {
                around(cx, cz);
            }
        });
    }

    /** One tick apart, so a long search never holds up the server. */
    private void later(String why) {
        no.merge(why, 1, Integer::sum);
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, this::next, 1L);
        }
    }

    /** The chunk, or null if it was never generated. */
    private CompletableFuture<Chunk> load(int x, int z) {
        return world.getChunkAtAsync(x, z, false);
    }

    private boolean quiet(Chunk c) {
        return c.getInhabitedTime() < quietTicks && c.getTileEntities(false).length == 0;
    }

    private void around(int cx, int cz) {
        List<CompletableFuture<Chunk>> loads = new ArrayList<>();
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                loads.add(load(cx + x, cz + z));
            }
        }
        CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenComplete((done, problem) -> {
            if (problem != null) {
                answer.completeExceptionally(problem);
                return;
            }
            List<ChunkSnapshot> shots = new ArrayList<>();
            for (CompletableFuture<Chunk> one : loads) {
                Chunk c = one.join();
                if (c == null || !quiet(c)) {
                    later(c == null ? "at the edge of the explored land" : "players spend time or keep things nearby");
                    return;
                }
                shots.add(c.getChunkSnapshot(true, false, false));
            }
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                String why = !open(shots, cx, cz) ? "the arena is wet or uneven" : shots.stream().anyMatch(this::looksBuilt) ? "something built nearby" : null;
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, () -> settle(why, cx, cz));
                }
            });
        });
    }

    private void settle(String why, int cx, int cz) {
        if (why == null) {
            int x = cx * 16 + 8;
            int z = cz * 16 + 8;
            Location top = new Location(world, x + 0.5, world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1, z + 0.5);
            Location floor = Arena.ground(top);
            if (floor != null && Arena.openShare(floor) >= 0.85) {
                answer.complete(floor);
                return;
            }
        }
        later(why == null ? "too many trees or rocks" : why);
    }

    private static boolean level(ChunkSnapshot c) {
        int middle = c.getHighestBlockYAt(8, 8);
        int good = 0;
        for (int x = 0; x < 16; x += 5) {
            for (int z = 0; z < 16; z += 5) {
                int y = c.getHighestBlockYAt(x, z);
                if (Math.abs(y - middle) <= 4 && !isWet(c.getBlockType(x, y, z))) {
                    good++;
                }
            }
        }
        // A tree or two is fine.
        return good >= 13;
    }

    private static boolean isWet(Material m) {
        return m == Material.WATER || m == Material.LAVA || m == Material.ICE || m == Material.KELP || m == Material.SEAGRASS
                || m == Material.LILY_PAD || m == Material.POWDER_SNOW;
    }

    /** From the surface down through anything a base near the top would touch. */
    private boolean looksBuilt(ChunkSnapshot c) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = c.getHighestBlockYAt(x, z);
                for (int y = top; y > Math.max(world.getMinHeight(), top - 40); y--) {
                    if (BUILT.contains(c.getBlockType(x, y, z))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Mostly dry and level across the whole arena, not only in the middle. */
    private static boolean open(List<ChunkSnapshot> shots, int cx, int cz) {
        int size = 2 * REACH + 1;
        ChunkSnapshot middle = shots.get(REACH * size + REACH);
        int floor = middle.getHighestBlockYAt(8, 8);
        int all = 0;
        int good = 0;
        for (int dx = -28; dx <= 28; dx += 4) {
            for (int dz = -28; dz <= 28; dz += 4) {
                if (dx * dx + dz * dz > 28 * 28) {
                    continue;
                }
                int x = cx * 16 + 8 + dx;
                int z = cz * 16 + 8 + dz;
                ChunkSnapshot c = shots.get((Math.floorDiv(x, 16) - cx + REACH) * size + Math.floorDiv(z, 16) - cz + REACH);
                int y = c.getHighestBlockYAt(Math.floorMod(x, 16), Math.floorMod(z, 16));
                all++;
                if (Math.abs(y - floor) <= 6 && !isWet(c.getBlockType(Math.floorMod(x, 16), y, Math.floorMod(z, 16)))) {
                    good++;
                }
            }
        }
        return good >= all * 0.85;
    }
}
