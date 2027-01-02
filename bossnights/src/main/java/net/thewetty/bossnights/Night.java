package net.thewetty.bossnights;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * It is night around a boss from the moment he appears until the fight is over. Only the sky of the players near him
 * changes. The world's own time goes on as always, so days, beds, crops and everyone elsewhere are left alone, and a
 * restart can't leave the world in the dark.
 */
final class Night {
    private static final int MIDNIGHT = 18000;
    private static final int DAY = 24000;
    /** How long the sun takes to set, in ticks. */
    private static final int DUSK = 60;

    private final Set<UUID> dark = new HashSet<>();
    private final Location centre;
    private final double reach;
    private final long from;
    private int age;

    Night(Location centre, double reach) {
        this.centre = centre;
        this.reach = reach;
        long now = Math.floorMod(centre.getWorld().getTime(), DAY);
        // Early in the morning the short way to midnight is back.
        this.from = now >= MIDNIGHT + 5000 ? now - DAY : now;
    }

    void tick() {
        if (centre.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        age++;
        boolean setting = age <= DUSK;
        if (!setting && age % 10 != 0) {
            return;
        }
        long sky = setting ? from + (MIDNIGHT - from) * age / DUSK : MIDNIGHT;
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean near = p.getWorld() == centre.getWorld()
                    && Math.hypot(p.getX() - centre.getX(), p.getZ() - centre.getZ()) <= reach;
            if (near && (dark.add(p.getUniqueId()) || setting)) {
                p.setPlayerTime(Math.floorMod(sky, DAY), false);
            } else if (!near) {
                forget(p);
            }
        }
    }

    void forget(Player p) {
        if (dark.remove(p.getUniqueId())) {
            p.resetPlayerTime();
        }
    }

    void end() {
        for (UUID id : Set.copyOf(dark)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                forget(p);
            }
        }
        dark.clear();
    }
}
