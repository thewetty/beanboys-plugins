package net.thewetty.bossnights;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/** Before a planned boss appears: a bar that counts down for everyone, and a clear sign at the place itself. */
final class Countdown {
    private static final Particle.DustOptions PURPLE = new Particle.DustOptions(Color.fromRGB(0x9B30FF), 1.6f);

    /** Everybody's own bar, because the way to the place is different for each. */
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Set<UUID> arrived = new HashSet<>();

    /** What the boss is waiting for. From aloneAt on, one player is enough. */
    record Plan(Kind kind, Location spot, double radius, long startsAt, long window, long leavesAt, int missing, long aloneAt) {}

    void tick(Plan plan, long now) {
        boolean due = now >= plan.startsAt;
        float left = due ? (plan.leavesAt - now) / (float) Math.max(1, plan.leavesAt - plan.startsAt)
                : (plan.startsAt - now) / (float) Math.max(1, plan.window);
        bars.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        arrived.removeIf(id -> Bukkit.getPlayer(id) == null);
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean here = near(p, plan);
            BossBar bar = bars.computeIfAbsent(p.getUniqueId(), id -> {
                BossBar b = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
                p.showBossBar(b);
                return b;
            });
            bar.name(text(p, plan, here, due, now));
            bar.progress(Math.clamp(left, 0f, 1f));
            // Yellow for the last minute. Never green: the day counter's pack makes green bars invisible.
            bar.color(!due && plan.startsAt - now <= 60_000 ? BossBar.Color.YELLOW : BossBar.Color.PURPLE);
            if (!here) {
                arrived.remove(p.getUniqueId());
            } else if (arrived.add(p.getUniqueId())) {
                p.showTitle(Title.title(Component.text(plan.kind.title, plan.kind.colour, TextDecoration.BOLD),
                        Component.text(due ? "will spawn here" : "will spawn here in " + clock(plan.startsAt - now), NamedTextColor.WHITE),
                        BossFight.times(10, 70, 20)));
                p.playSound(p.getLocation(), Sound.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1f, 0.8f);
            }
        }
        if (!arrived.isEmpty()) {
            mark(plan.spot);
        }
    }

    private static boolean near(Player p, Plan plan) {
        return p.getWorld() == plan.spot.getWorld()
                && Math.hypot(p.getX() - plan.spot.getX(), p.getZ() - plan.spot.getZ()) <= plan.radius;
    }

    private static Component text(Player p, Plan plan, boolean here, boolean due, long now) {
        Component name = Component.text(plan.kind.title, plan.kind.colour, TextDecoration.BOLD);
        String rest;
        if (here) {
            double up = plan.spot.getY() - p.getY();
            if (Math.abs(up) >= BossEvents.HEIGHT) {
                rest = " will spawn here, " + Math.round(Math.abs(up)) + " blocks " + (up > 0 ? "above" : "below") + " you";
                rest += due ? "" : ", in " + clock(plan.startsAt - now);
            } else if (!due) {
                rest = " will spawn here in " + clock(plan.startsAt - now);
            } else {
                rest = plan.missing > 0 ? " will spawn here when " + plan.missing + " more player" + (plan.missing == 1 ? " comes" : "s come")
                        + (now < plan.aloneAt ? ", or in " + clock(plan.aloneAt - now) : "")
                        : " will spawn here any moment";
            }
        } else {
            rest = (due ? " is waiting for you: " : " spawns in " + clock(plan.startsAt - now) + ": ") + BossEvents.way(p, plan.spot);
        }
        return name.append(Component.text(rest, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false));
    }

    /** A ring on the ground where he will stand. */
    private static void mark(Location spot) {
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI / 20;
            spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(5 * Math.cos(a), 0.3, 5 * Math.sin(a)), 1, 0, 0, 0, 0, PURPLE);
        }
        for (double y = 0.5; y < 8; y += 0.5) {
            spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, y, 0), 1, 0, 0, 0, 0, PURPLE);
        }
    }

    static String clock(long millis) {
        long s = Math.max(0, Math.ceilDiv(millis, 1000L));
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    void hide() {
        bars.forEach((id, bar) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.hideBossBar(bar);
            }
        });
        bars.clear();
        arrived.clear();
    }
}
