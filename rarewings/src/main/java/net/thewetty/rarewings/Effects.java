package net.thewetty.rarewings;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** The sparkles and trails. Only particles, sent to the players who are near enough and want them. */
final class Effects {
    private Effects() {}

    /** A line from where a wing tip was to where it is now, so a fast glider leaves a ribbon and not dots. */
    static void ribbon(List<Player> to, Tier tier, Location from, Location now, float size) {
        double far = from.getWorld() == now.getWorld() ? from.distance(now) : 99;
        int steps = far > 6 ? 1 : Math.clamp((int) Math.ceil(far / 0.35), 1, 7);
        Vector step = now.toVector().subtract(from.toVector()).multiply(1.0 / steps);
        Particle.DustTransition dust = new Particle.DustTransition(tier.bright, tier.dark, size);
        Location at = now.clone();
        for (int i = 0; i < steps; i++) {
            for (Player p : to) {
                dot(p, tier, at, dust);
            }
            at.subtract(step);
        }
    }

    /** The game's own "trail" particle shines in the dark but Bedrock has none, so Bedrock players get dust instead. */
    private static void dot(Player p, Tier tier, Location at, Particle.DustTransition dust) {
        // Bedrock players, who come in through Floodgate, have an id that starts with zeros.
        if (p.getUniqueId().getMostSignificantBits() != 0) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            Location drift = at.clone().add(r.nextDouble(-0.12, 0.12), r.nextDouble(-0.25, 0), r.nextDouble(-0.12, 0.12));
            p.spawnParticle(Particle.TRAIL, at, 3, 0.06, 0.06, 0.06, 0, new Particle.Trail(drift, r.nextInt(3) == 0 ? tier.dark : tier.bright, r.nextInt(14, 30)), true);
        } else {
            p.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0, 0, 0, 0, dust, true);
        }
    }

    static void sparkle(List<Player> to, Tier tier, Location at, boolean star) {
        Particle.DustTransition dust = new Particle.DustTransition(tier.bright, tier.dark, 0.7f);
        for (Player p : to) {
            if (star) {
                p.spawnParticle(Particle.END_ROD, at, 1, 0, 0, 0, 0.005);
            } else {
                p.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0.05, 0.05, 0.05, 0, dust);
            }
        }
    }

    static void portal(List<Player> to, Location at) {
        to.forEach(p -> p.spawnParticle(Particle.REVERSE_PORTAL, at, 1, 0.05, 0.05, 0.05, 0.01));
    }

    /** One turn of the rising spiral round somebody who has just earned a pair. */
    static void spiral(List<Player> to, Tier tier, Location feet, int age) {
        Particle.DustTransition dust = new Particle.DustTransition(tier.bright == null ? org.bukkit.Color.fromRGB(0xB04CFF) : tier.bright,
                tier.dark == null ? org.bukkit.Color.BLACK : tier.dark, 1.3f);
        for (int arm = 0; arm < 3; arm++) {
            double a = age * 0.35 + arm * Math.PI * 2 / 3;
            Location at = feet.clone().add(Math.cos(a) * 1.3, (age % 40) * 0.07, Math.sin(a) * 1.3);
            for (Player p : to) {
                p.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0, 0, 0, 0, dust);
                if (ThreadLocalRandom.current().nextInt(4) == 0) {
                    p.spawnParticle(Particle.END_ROD, at, 1, 0.1, 0.1, 0.1, 0.02);
                }
            }
        }
    }
}
