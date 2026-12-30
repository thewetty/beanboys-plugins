package net.thewetty.bossnights;

import org.bukkit.Location;
import org.bukkit.block.Block;

/** Finds safe ground. Only ever reads blocks. */
final class Arena {
    static final int BOSS_HEADROOM = 7;

    private Arena() {}

    /** The floor near this height in this column, or null if there is none. */
    static Location ground(Location near) {
        for (int up = 5; up >= -8; up--) {
            Block feet = near.getWorld().getBlockAt(near.getBlockX(), near.getBlockY() + up, near.getBlockZ());
            if (feet.isPassable() && !feet.isLiquid() && feet.getRelative(0, -1, 0).isSolid()
                    && !feet.getRelative(0, -1, 0).isPassable()) {
                Location at = near.clone();
                at.setY(feet.getY());
                return at;
            }
        }
        return null;
    }

    /** Whether a tall mob fits here without its body inside blocks. */
    static boolean fits(Location floor, int height, double halfWidth) {
        int r = (int) Math.ceil(halfWidth - 0.5);
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = 0; y < height; y++) {
                    Block b = floor.getWorld().getBlockAt(floor.getBlockX() + x, floor.getBlockY() + y, floor.getBlockZ() + z);
                    // One step of uneven ground is fine.
                    if (b.isLiquid() || (y > 0 && !b.isPassable())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** How much of the ground around the middle is open enough for the boss, from 0 to 1. */
    static double openShare(Location centre) {
        int good = 0;
        int all = 0;
        for (int x = -8; x <= 8; x += 2) {
            for (int z = -8; z <= 8; z += 2) {
                all++;
                Location floor = ground(centre.clone().add(x, 0, z));
                if (floor != null && Math.abs(floor.getY() - centre.getY()) <= 3 && fits(floor, BOSS_HEADROOM, 0.5)) {
                    good++;
                }
            }
        }
        return fits(centre, BOSS_HEADROOM, 1.0) ? (double) good / all : 0;
    }
}
