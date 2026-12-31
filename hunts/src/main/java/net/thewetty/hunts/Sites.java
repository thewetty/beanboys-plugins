package net.thewetty.hunts;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.generator.structure.Structure;
import org.bukkit.util.StructureSearchResult;

/**
 * Keeps a few places ready. Looking for a structure holds up the server for a moment, and the game offers no way to do it
 * in the background, so it happens one try at a time and mostly while nobody is online.
 */
final class Sites {
    private static final int READY = 12;
    /** Milliseconds: a kind of structure that was ever slower than this is never looked for while somebody plays. */
    private static final long SMOOTH = 80;
    /** Chunks on every side that must be untouched. */
    private static final int UNTOUCHED = 4;

    private final HuntsPlugin plugin;
    private int turn;
    private final Map<Structure, Long> worst = new HashMap<>();
    long slowest;
    long total;
    int tries;

    Sites(HuntsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Every 5 seconds. With players online only when a dimension has nothing left, once a minute, and only kinds known to be quick. */
    void tick(int round) {
        boolean empty = Bukkit.getOnlinePlayers().isEmpty();
        if (!empty && round % 12 != 0) {
            return;
        }
        for (int i = 0; i < plugin.places.size(); i++) {
            Place p = plugin.places.get(Math.floorMod(turn++, plugin.places.size()));
            long ready = plugin.store.sites.values().stream().filter(s -> s.owner == null && s.place.equals(p.id())).count();
            if (ready < (empty ? READY : 1)) {
                look(p, !empty);
                return;
            }
        }
    }

    Site look(Place p, boolean smooth) {
        World w = p.world();
        if (w == null) {
            return null;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(2 * Math.PI);
        double far = Math.sqrt(r.nextDouble((double) p.nearest() * p.nearest(), (double) p.farthest() * p.farthest()));
        Location from = w.getSpawnLocation().add(Math.cos(angle) * far, 0, Math.sin(angle) * far);
        List<Structure> kinds = smooth ? p.structures().stream().filter(k -> worst.getOrDefault(k, Long.MAX_VALUE) <= SMOOTH).toList() : p.structures();
        if (kinds.isEmpty()) {
            return null;
        }
        Structure s = kinds.get(r.nextInt(kinds.size()));
        if (!w.getWorldBorder().isInside(from) || w.isChunkGenerated(from.getBlockX() >> 4, from.getBlockZ() >> 4)) {
            return null;
        }
        long start = System.nanoTime();
        StructureSearchResult found = w.locateNearestStructure(from, s, 1, false);
        long ms = (System.nanoTime() - start) / 1_000_000;
        tries++;
        total += ms;
        slowest = Math.max(slowest, ms);
        worst.merge(s, ms, Math::max);
        if (found == null || !untouched(w, found.getLocation(), p)) {
            return null;
        }
        Location at = found.getLocation();
        for (Site other : plugin.store.sites.values()) {
            if (other.place.equals(p.id()) && Math.abs(other.x - at.getBlockX()) < 200 && Math.abs(other.z - at.getBlockZ()) < 200) {
                return null;
            }
        }
        Site site = new Site(Long.toString(r.nextLong(1L << 40), 36), p.id(), HuntsPlugin.structureKey(s), at.getBlockX(), at.getBlockZ(), null);
        plugin.store.sites.put(site.id, site);
        plugin.store.save();
        return site;
    }

    private static boolean untouched(World w, Location at, Place p) {
        double dx = at.getX() - w.getSpawnLocation().getX();
        double dz = at.getZ() - w.getSpawnLocation().getZ();
        if (!w.getWorldBorder().isInside(at) || dx * dx + dz * dz < (double) p.nearest() * p.nearest()) {
            return false;
        }
        int cx = at.getBlockX() >> 4;
        int cz = at.getBlockZ() >> 4;
        for (int x = -UNTOUCHED; x <= UNTOUCHED; x++) {
            for (int z = -UNTOUCHED; z <= UNTOUCHED; z++) {
                if (w.isChunkGenerated(cx + x, cz + z)) {
                    return false;
                }
            }
        }
        return true;
    }
}
