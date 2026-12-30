package net.thewetty.newyear;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.boss.DragonBattle;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

/** One countdown with its fireworks: the real one, or a rehearsal. */
final class Show {
    /** The countdown takes the middle of the screen from here. */
    private static final int BIG_SECONDS = 10;
    /** Long enough before that for a new-day popup that has just begun to finish. */
    private static final int QUIET_SECONDS = 20;
    private static final int HAPPY_TICKS = 100;
    private static final int YEAR_TICKS = 260;
    private static final int FINALE_TICKS = 160;
    private static final int MAX_ROCKETS = 150;
    private static final int TICKS_PER_BEAT = 9;

    private static final TextColor GOLD = TextColor.color(255, 205, 70);
    private static final Color[] COLOURS = {Color.fromRGB(255, 205, 70), Color.fromRGB(255, 245, 215), Color.fromRGB(90, 215, 255),
            Color.fromRGB(255, 95, 160), Color.fromRGB(125, 235, 120), Color.fromRGB(175, 120, 255), Color.fromRGB(255, 135, 50)};

    /** Auld Lang Syne, verse and chorus: semitones from the note block's middle F sharp, and length in half beats. */
    private static final int[][] TUNE = {{-6, 2},
            {-1, 3}, {-1, 1}, {-1, 2}, {3, 2}, {1, 3}, {-1, 1}, {1, 2}, {3, 2}, {-1, 3}, {-1, 1}, {3, 2}, {6, 2}, {8, 6}, {8, 2},
            {6, 3}, {3, 1}, {3, 2}, {-1, 2}, {1, 3}, {-1, 1}, {1, 2}, {3, 2}, {-1, 3}, {-4, 1}, {-4, 2}, {-6, 2}, {-1, 6}, {8, 2},
            {6, 3}, {3, 1}, {3, 2}, {-1, 2}, {1, 3}, {-1, 1}, {1, 2}, {8, 2}, {6, 3}, {3, 1}, {3, 2}, {6, 2}, {8, 6}, {8, 2},
            {6, 3}, {3, 1}, {3, 2}, {-1, 2}, {1, 3}, {-1, 1}, {1, 2}, {3, 2}, {-1, 3}, {-4, 1}, {-4, 2}, {-6, 2}, {-1, 6}};
    /** One bass note a bar: F, C, F, B flat, F, C, D, F for each half. */
    private static final int[] BASS = {-1, -6, -1, 4, -1, -6, -4, -1};

    private static final Map<Character, String> DIGITS = Map.of(
            '0', "01110100011000110001100011000101110", '1', "00100011000010000100001000010001110",
            '2', "01110100010000100010001000100011111", '3', "11110000010000101110000010000111110",
            '4', "00010001100101010010111110001000010", '5', "11111100001111000001000011000101110",
            '6', "01110100001000011110100011000101110", '7', "11111000010001000100010000100001000",
            '8', "01110100011000101110100011000101110", '9', "01110100011000101111000010000101110");

    private final NewYearPartyPlugin plugin;
    private final boolean real;
    /** The only player who sees a rehearsal, or null for everyone. */
    private final UUID only;
    private final long midnight;
    private final int year;
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
    private final Set<UUID> night = new HashSet<>();
    private final Set<UUID> saluted = new HashSet<>();
    private final Set<Firework> rockets = new HashSet<>();
    /** Where the year hangs for each player: its middle, and the direction in which it is read. */
    private final Map<UUID, Location> yearAt = new HashMap<>();
    private final Map<UUID, Vector> yearAlong = new HashMap<>();
    /** Ticks since midnight, or -1 before it. */
    private int after = -1;
    private int ticks;
    private long shownLeft = Long.MAX_VALUE;
    private Plugin quieted;
    private boolean popupWasOn;
    private boolean over;

    Show(NewYearPartyPlugin plugin, long midnight, int year, boolean real, Player only) {
        this.plugin = plugin;
        this.midnight = midnight;
        this.year = year;
        this.real = real;
        this.only = only == null ? null : only.getUniqueId();
    }

    boolean isReal() {
        return real;
    }

    boolean isOver() {
        return over;
    }

    boolean afterMidnight() {
        return after >= 0;
    }

    Collection<? extends Player> audience() {
        if (only == null) {
            return Bukkit.getOnlinePlayers();
        }
        Player p = Bukkit.getPlayer(only);
        return p == null ? List.of() : List.of(p);
    }

    /**
     * Someone with another bar on screen is in a boss fight. They get the countdown in the bar only, so nothing covers the fight.
     * Green is the day counter in the corner, which everybody has.
     */
    private boolean busy(Player p) {
        for (BossBar b : p.activeBossBars()) {
            if (b != bar && b.color() != BossBar.Color.GREEN) {
                return true;
            }
        }
        DragonBattle dragon = p.getWorld().getEnderDragonBattle();
        return dragon != null && dragon.getBossBar().getPlayers().contains(p);
    }

    void tick() {
        ticks++;
        if (only != null && audience().isEmpty()) {
            end();
            return;
        }
        if (after < 0) {
            countDown();
        } else {
            after++;
            celebrate();
        }
    }

    // ---- before midnight -----------------------------------------------

    private void countDown() {
        long millis = midnight - System.currentTimeMillis();
        if (millis <= 0) {
            begin();
            return;
        }
        long left = (millis + 999) / 1000;
        boolean changed = left != shownLeft;
        shownLeft = left;
        if (changed) {
            bar.name(Component.text((real ? "" : "Rehearsal: ") + year + " in ", NamedTextColor.WHITE)
                    .append(Component.text(String.format("%d:%02d", left / 60, left % 60), GOLD, TextDecoration.BOLD)));
            long whole = real ? Math.max(1, plugin.getConfig().getInt("bar-minutes", 10)) * 60L : QUIET_SECONDS;
            bar.progress(Math.clamp(left / (float) whole, 0f, 1f));
            audience().forEach(p -> p.showBossBar(bar));
        }
        if (left <= QUIET_SECONDS) {
            quiet();
        }
        if (left > BIG_SECONDS) {
            return;
        }
        if (changed) {
            darken();
        }
        // Sent again twice a second, so that a station name can't stay in front of the number.
        if (changed || ticks % 10 == 0) {
            Title title = Title.title(Component.text(left, left <= 3 ? NamedTextColor.WHITE : GOLD, TextDecoration.BOLD),
                    Component.empty(), Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(200)));
            for (Player p : audience()) {
                if (busy(p)) {
                    continue;
                }
                p.showTitle(title);
                if (changed) {
                    play(p, "block.note_block.pling", 1f, (int) (left <= 3 ? 6 : -6));
                }
            }
        }
    }

    // ---- midnight ------------------------------------------------------

    private void begin() {
        after = 0;
        darken();
        bar.name(Component.text("Happy New Year " + year + "!", GOLD, TextDecoration.BOLD));
        bar.progress(1f);
        // Before the decorations, so nothing that goes wrong with those can cost anyone their gift.
        if (real) {
            plugin.midnight();
        } else {
            audience().forEach(p -> p.sendMessage(NewYearPartyPlugin.rupert("Happy New Year! This was only a rehearsal. At the real party you get: "
                    + plugin.gifts().describe() + ".")));
        }
        celebrate();
    }

    private void salute(Player p) {
        play(p, "ui.toast.challenge_complete", 0.8f, 0);
        play(p, "block.bell.use", 1f, 0);
        if (plugin.getConfig().getBoolean("year-in-the-sky", true) && openSky(p)) {
            // In front of them and up, on the way they are looking.
            double yaw = Math.toRadians(p.getLocation().getYaw());
            Vector ahead = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
            yearAt.put(p.getUniqueId(), p.getEyeLocation().add(ahead.clone().multiply(30)).add(0, 19, 0));
            yearAlong.put(p.getUniqueId(), new Vector(-ahead.getZ(), 0, ahead.getX()));
        }
    }

    private void celebrate() {
        rockets.removeIf(f -> !f.isValid());
        int show = Math.clamp(plugin.getConfig().getInt("fireworks-seconds", 60), 5, 600) * 20;
        if (after >= show + 40) {
            end();
            return;
        }
        if (after % 20 == 0) {
            darken();
            audience().forEach(p -> p.showBossBar(bar));
        }
        if (after == HAPPY_TICKS + 60) {
            unquiet();
        }
        for (Player p : audience()) {
            if (busy(p)) {
                continue;
            }
            if (after < HAPPY_TICKS) {
                if (saluted.add(p.getUniqueId())) {
                    salute(p);
                }
                if (after % 10 == 0) {
                    p.showTitle(Title.title(Component.text("Happy New Year!", GOLD, TextDecoration.BOLD),
                            Component.text("Welcome to " + year, NamedTextColor.WHITE),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(1000))));
                }
            }
            if (after < 200 && after % 25 == 0) {
                p.spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 2.2, 0), 45, 0.9, 0.5, 0.9, 0.35);
            }
            if (after < YEAR_TICKS && after % 16 == 0) {
                year(p);
            }
        }
        tune(after - 50);
        if (after < show) {
            int every = after > show - FINALE_TICKS ? 3 : 9;
            if (after % every == 0) {
                volley();
            }
        }
    }

    // ---- the year in lights --------------------------------------------

    private void year(Player p) {
        Location middle = yearAt.get(p.getUniqueId());
        if (middle == null || middle.getWorld() != p.getWorld()) {
            return;
        }
        String text = String.valueOf(year);
        double cell = 1.05;
        Vector along = yearAlong.get(p.getUniqueId());
        for (int i = 0; i < text.length(); i++) {
            String dots = DIGITS.get(text.charAt(i));
            for (int d = 0; dots != null && d < dots.length(); d++) {
                if (dots.charAt(d) == '1') {
                    double x = (i * 6 + d % 5 - (text.length() * 6 - 2) / 2.0) * cell;
                    Location at = middle.clone().add(along.clone().multiply(x)).add(0, (3 - d / 5) * cell, 0);
                    // End rod sparks glow in the dark. Coloured dust would be as dim as the night around it.
                    p.spawnParticle(Particle.END_ROD, at, 6, 0.2, 0.2, 0.2, 0, null, true);
                }
            }
        }
    }

    // ---- fireworks -----------------------------------------------------

    /** False in caves and under the Nether roof, where a rocket would have no sky to go to. */
    private static boolean openSky(Player p) {
        World w = p.getWorld();
        Location at = p.getLocation();
        if (w.hasCeiling()) {
            return at.getY() >= w.getLogicalHeight() - 1;
        }
        return at.getY() > w.getHighestBlockYAt(at) - 20;
    }

    /** One rocket near each player. People standing together share them, so a crowd does not mean a storm. */
    private void volley() {
        List<Location> sites = new ArrayList<>();
        for (Player p : audience()) {
            Location at = p.getLocation();
            if (openSky(p) && sites.stream().noneMatch(s -> s.getWorld() == at.getWorld() && s.distanceSquared(at) < 32 * 32)) {
                sites.add(at);
                launch(at);
            }
        }
    }

    private void launch(Location from) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // Most of them where the player is looking, the rest all around.
        double angle = Math.toRadians(from.getYaw() + 90 + (r.nextInt(3) > 0 ? r.nextDouble(-45, 45) : r.nextDouble(360)));
        double away = r.nextDouble(22, 42);
        Location at = from.clone().add(Math.cos(angle) * away, 0, Math.sin(angle) * away);
        World w = at.getWorld();
        if (rockets.size() >= MAX_ROCKETS || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        // Always starts well above the highest block there, so it can't touch a build and its sparks stay out of reach.
        at.setY(Math.max(from.getY(), w.getHighestBlockYAt(at)) + r.nextDouble(12, 18));
        rockets.add(w.spawn(at, Firework.class, f -> {
            f.getPersistentDataContainer().set(plugin.rocketKey(), PersistentDataType.BYTE, (byte) 1);
            f.setPersistent(false);
            FireworkMeta meta = f.getFireworkMeta();
            meta.addEffect(effect(r));
            if (r.nextBoolean()) {
                meta.addEffect(effect(r));
            }
            f.setFireworkMeta(meta);
            f.setTicksToDetonate(r.nextInt(14, 24));
            f.setVelocity(new Vector(r.nextDouble(-0.04, 0.04), 0.35, r.nextDouble(-0.04, 0.04)));
            if (only != null) {
                f.setVisibleByDefault(false);
                f.setSilent(true);
                audience().forEach(p -> p.showEntity(plugin, f));
            }
        }));
    }

    boolean hasRocketAt(Location at) {
        for (Firework f : rockets) {
            if (f.getWorld() == at.getWorld() && f.getLocation().distanceSquared(at) < 1) {
                return true;
            }
        }
        return false;
    }

    private static FireworkEffect effect(ThreadLocalRandom r) {
        FireworkEffect.Type[] types = {FireworkEffect.Type.BALL_LARGE, FireworkEffect.Type.BALL_LARGE, FireworkEffect.Type.BALL,
                FireworkEffect.Type.STAR, FireworkEffect.Type.BURST};
        return FireworkEffect.builder().with(types[r.nextInt(types.length)])
                .withColor(COLOURS[r.nextInt(COLOURS.length)], COLOURS[r.nextInt(COLOURS.length)])
                .withFade(COLOURS[r.nextInt(COLOURS.length)]).trail(r.nextBoolean()).build();
    }

    // ---- sound ---------------------------------------------------------

    private void tune(int t) {
        if (t < 0) {
            return;
        }
        int at = 0;
        for (int[] note : TUNE) {
            if (at * TICKS_PER_BEAT / 2 == t) {
                everyone("block.note_block.bell", 0.55f, note[0]);
                everyone("block.note_block.harp", 0.9f, note[0]);
            }
            at += note[1];
        }
        // The first note is a pickup beat, then come sixteen bars of four beats.
        int bar = t - TICKS_PER_BEAT;
        if (bar >= 0 && bar % (4 * TICKS_PER_BEAT) == 0 && bar / (4 * TICKS_PER_BEAT) < 16) {
            everyone("block.note_block.bass", 0.8f, BASS[bar / (4 * TICKS_PER_BEAT) % 8]);
        }
    }

    private void everyone(String sound, float loud, int semitones) {
        for (Player p : audience()) {
            if (!busy(p)) {
                play(p, sound, loud, semitones);
            }
        }
    }

    private void play(Player p, String sound, float loud, int semitones) {
        float volume = (float) plugin.getConfig().getDouble("volume", 0.7) * loud;
        if (volume > 0) {
            p.playSound(Sound.sound(Key.key("minecraft", sound), Sound.Source.MASTER, volume, (float) Math.pow(2, semitones / 12.0)),
                    Sound.Emitter.self());
        }
    }

    // ---- borrowed for the show, and given back ---------------------------

    /** The night sky is only in the players' own view. */
    private void darken() {
        if (!plugin.getConfig().getBoolean("night-sky", true)) {
            return;
        }
        for (Player p : audience()) {
            if (p.getWorld().getEnvironment() == World.Environment.NORMAL && !busy(p) && night.add(p.getUniqueId())) {
                p.setPlayerTime(18000, false);
                p.setPlayerWeather(WeatherType.CLEAR);
            }
        }
    }

    /** DayCounter types its new-day popup where the countdown is. Its setting is changed in memory only, never in its file. */
    private void quiet() {
        Plugin days = Bukkit.getPluginManager().getPlugin("DayCounter");
        if (quieted == null && days != null && days.isEnabled()) {
            quieted = days;
            popupWasOn = days.getConfig().getBoolean("popup.enabled", true);
            days.getConfig().set("popup.enabled", false);
        }
    }

    private void unquiet() {
        if (quieted != null) {
            quieted.getConfig().set("popup.enabled", popupWasOn);
            quieted = null;
        }
    }

    void forget(Player p) {
        night.remove(p.getUniqueId());
    }

    void end() {
        over = true;
        unquiet();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(bar);
            // A boss fight sets its own sky, and gives it back itself.
            if (night.contains(p.getUniqueId())) {
                p.resetPlayerWeather();
                if (!busy(p)) {
                    p.resetPlayerTime();
                }
            }
        }
        rockets.forEach(Firework::remove);
        rockets.clear();
    }
}
