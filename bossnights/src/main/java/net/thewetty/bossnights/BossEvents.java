package net.thewetty.bossnights;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Boss nights that start by themselves, at a random open place in the wild. */
final class BossEvents implements Listener {
    private static final long MINUTE = 60_000L;
    /** How far above or below the place still counts as being there. */
    static final int HEIGHT = 24;
    /** One player who came alone gets to fight after this. */
    private static final long PATIENCE = 3 * MINUTE;

    private final BossNightsPlugin plugin;
    private final File file;
    private final YamlConfiguration state;

    // The event that is being set up or has been announced. Null when there is none.
    private Kind kind;
    private Location spot;
    private long startsAt;
    private boolean scheduled;
    private boolean announced;
    private boolean searching;
    /** Counts up, so a search that was called off can't come back with a place. */
    private int search;
    private int warned;
    /** When people were told, so the bar starts out full. */
    private long toldAt;
    private final Countdown countdown = new Countdown();

    BossEvents(BossNightsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "schedule-state.yml");
        this.state = YamlConfiguration.loadConfiguration(file);
        resume();
    }

    private FileConfiguration config() {
        return plugin.getConfig();
    }

    // ---- the calendar -------------------------------------------------------

    private ZoneId zone() {
        try {
            return ZoneId.of(String.valueOf(config().getString("schedule.time-zone")));
        } catch (java.time.DateTimeException ex) {
            return ZoneId.of("America/New_York");
        }
    }

    private Set<DayOfWeek> days() {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String day : config().getStringList("schedule.days")) {
            try {
                days.add(DayOfWeek.valueOf(day.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("schedule.days: \"" + day + "\" is not a day of the week.");
            }
        }
        return days;
    }

    /** The first start time after this moment, or null if there is none. */
    private ZonedDateTime nextAfter(Instant moment) {
        Set<DayOfWeek> days = days();
        LocalTime time;
        try {
            time = LocalTime.parse(String.valueOf(config().getString("schedule.time")).trim());
        } catch (java.time.DateTimeException ex) {
            plugin.getLogger().warning("schedule.time must look like \"20:00\".");
            return null;
        }
        ZonedDateTime from = moment.atZone(zone());
        for (int i = 0; i <= 7; i++) {
            ZonedDateTime at = from.toLocalDate().plusDays(i).atTime(time).atZone(zone());
            if (days.contains(at.getDayOfWeek()) && at.toInstant().isAfter(moment)) {
                return at;
            }
        }
        return null;
    }

    private long warningMillis() {
        return Math.clamp(config().getLong("schedule.warning-minutes"), 1, 120) * MINUTE;
    }

    private long waitMillis() {
        return Math.clamp(config().getLong("schedule.wait-minutes"), 1, 120) * MINUTE;
    }

    private int minimumPlayers() {
        return Math.max(1, config().getInt("schedule.minimum-players"));
    }

    /** Takes turns, so every scheduled night has a different boss. */
    private Kind nextKind() {
        List<Kind> turns = config().getStringList("schedule.bosses").stream().map(Kind::of).filter(k -> k != null).toList();
        if (turns.isEmpty()) {
            turns = Kind.bill();
        }
        int last = turns.indexOf(Kind.of(state.getString("last-boss", "")));
        return turns.get((last + 1) % turns.size());
    }

    String describe() {
        if (kind != null) {
            String when = startsAt > System.currentTimeMillis()
                    ? "in " + minutes(startsAt - System.currentTimeMillis()) : "waiting for players";
            return kind.title + (spot == null ? ", looking for a place. " : " at " + place() + ". ") + "Start: " + when + ".";
        }
        ZonedDateTime next = config().getBoolean("schedule.enabled")
                ? nextAfter(Instant.ofEpochMilli(Math.max(System.currentTimeMillis(), state.getLong("done")))) : null;
        return next == null ? "No boss night is planned. See \"schedule\" in config.yml."
                : "Next boss night: " + nextKind().title + ", "
                        + next.format(DateTimeFormatter.ofPattern("EEEE, MMMM d 'at' h:mm a z", Locale.US)) + ".";
    }

    // ---- every second -------------------------------------------------------

    void tick() {
        long now = System.currentTimeMillis();
        if (kind == null) {
            if (config().getBoolean("schedule.enabled")) {
                // A start time still counts from the warning until everyone would have given up waiting.
                ZonedDateTime due = nextAfter(Instant.ofEpochMilli(Math.max(now - 1000, state.getLong("done"))));
                if (due != null && now >= due.toInstant().toEpochMilli() - warningMillis()) {
                    prepare(nextKind(), due.toInstant().toEpochMilli(), true);
                }
            }
            return;
        }
        if (spot == null) {
            if (!searching && now >= startsAt) {
                giveUp("Skipped a boss night: no safe place was found.");
            }
            return;
        }
        int online = Bukkit.getOnlinePlayers().size();
        if (!announced) {
            if (scheduled && now >= startsAt) {
                giveUp("Skipped the boss night: fewer than " + minimumPlayers() + " players online.");
            } else if (!scheduled || online >= minimumPlayers()) {
                announced = true;
                toldAt = now;
                warned = minutesLeft(now);
                save();
                announce(Bukkit.getOnlinePlayers());
            }
            return;
        }
        long here = Bukkit.getOnlinePlayers().stream().filter(p -> isHere(p)).count();
        // Give the others a few minutes to arrive before one player has to do it alone.
        long wanted = now < startsAt + PATIENCE ? Math.min(online, minimumPlayers()) : 1;
        if (config().getBoolean("schedule.countdown") && plugin.fight() == null) {
            countdown.tick(new Countdown.Plan(kind, spot, radius(), startsAt, startsAt - toldAt, startsAt + waitMillis(),
                    (int) Math.max(0, wanted - here), startsAt + PATIENCE), now);
        } else {
            countdown.hide();
        }
        if (now < startsAt) {
            int left = minutesLeft(now);
            if (left < warned && (left == 5 || left == 1)) {
                announce(Bukkit.getOnlinePlayers());
            }
            warned = Math.min(warned, left);
            return;
        }
        if (warned > 0) {
            warned = 0;
            Bukkit.broadcast(Component.text(kind.title + " is waiting at " + place() + "!", kind.colour));
        }
        if (now > startsAt + waitMillis()) {
            Bukkit.broadcast(Component.text("Rupert: ", NamedTextColor.AQUA)
                    .append(Component.text("Nobody came. " + kind.title + " has gone home.", NamedTextColor.WHITE)));
            giveUp(null);
            return;
        }
        if (here == 0 || here < wanted || plugin.fight() != null) {
            return;
        }
        if (spot.getWorld().getDifficulty() == Difficulty.PEACEFUL) {
            giveUp("Skipped the boss night: the difficulty is Peaceful.");
            return;
        }
        Location centre = Arena.ground(spot);
        if (centre == null || Arena.openShare(centre) < 0.5) {
            // Someone built here since the place was chosen.
            Bukkit.broadcast(Component.text("The boss night was called off: something is in the way.", NamedTextColor.GRAY));
            giveUp(null);
            return;
        }
        Kind boss = kind;
        String id = "night-" + startsAt;
        finish();
        plugin.begin(boss, centre, id);
    }

    private static int minutesLeft(long now, long then) {
        return (int) Math.ceilDiv(Math.max(0, then - now), MINUTE);
    }

    private int minutesLeft(long now) {
        return minutesLeft(now, startsAt);
    }

    private static String minutes(long millis) {
        long m = Math.max(1, Math.round(millis / (double) MINUTE));
        return m + (m == 1 ? " minute" : " minutes");
    }

    private boolean isHere(Player p) {
        return !p.isDead() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR && p.getWorld() == spot.getWorld()
                && Math.abs(p.getY() - spot.getY()) < HEIGHT
                && Math.hypot(p.getX() - spot.getX(), p.getZ() - spot.getZ()) <= radius();
    }

    private double radius() {
        return Math.clamp(config().getDouble("arena-radius", 32), 16, 64);
    }

    // ---- planning -----------------------------------------------------------

    /** An extra one right now, asked for by an op. */
    boolean call(Kind boss, int inMinutes) {
        if (kind != null) {
            return false;
        }
        prepare(boss == null ? nextKind() : boss, System.currentTimeMillis() + inMinutes * MINUTE, false);
        return true;
    }

    private void prepare(Kind boss, long at, boolean fromCalendar) {
        kind = boss;
        startsAt = at;
        scheduled = fromCalendar;
        announced = false;
        spot = null;
        searching = true;
        int mine = ++search;
        String name = config().getString("schedule.world");
        World world = name == null ? null : Bukkit.getWorld(name);
        if (world == null) {
            giveUp("Skipped a boss night: there is no world called \"" + name + "\".");
            return;
        }
        new SpotFinder(plugin, world).find().whenComplete((found, problem) -> {
            if (mine != search) {
                return;
            }
            searching = false;
            if (problem != null) {
                plugin.getLogger().log(Level.WARNING, "Looking for a boss night place failed", problem);
            }
            if (found == null) {
                giveUp("Skipped a boss night: no safe place was found.");
                return;
            }
            spot = found;
            plugin.getLogger().info("Boss night place for " + kind.title + ": " + place() + ".");
            save();
        });
    }

    /** True if there was one to call off. */
    boolean cancel() {
        if (kind == null) {
            return false;
        }
        boolean told = announced;
        giveUp(null);
        if (told) {
            Bukkit.broadcast(Component.text("The boss night was called off.", NamedTextColor.GRAY));
        }
        return true;
    }

    private void giveUp(String why) {
        if (why != null) {
            plugin.getLogger().info(why);
            Bukkit.getOnlinePlayers().stream().filter(p -> p.hasPermission("bossnights.admin"))
                    .forEach(p -> p.sendMessage(Component.text(why, NamedTextColor.GRAY)));
        }
        finish();
        // A boss nobody met keeps his turn.
        state.set("last-boss", state.getString("boss-before"));
        store();
    }

    private void finish() {
        if (scheduled) {
            state.set("done", startsAt);
            state.set("boss-before", state.getString("last-boss"));
            state.set("last-boss", kind.id());
        } else {
            state.set("boss-before", state.getString("last-boss"));
        }
        countdown.hide();
        search++;
        kind = null;
        spot = null;
        announced = false;
        searching = false;
        state.set("pending", null);
        store();
    }

    // ---- telling people -----------------------------------------------------

    private String place() {
        return "X " + spot.getBlockX() + ", Y " + spot.getBlockY() + ", Z " + spot.getBlockZ();
    }

    private void announce(Iterable<? extends Player> to) {
        long left = startsAt - System.currentTimeMillis();
        Component line = Component.text("Boss night! ", NamedTextColor.GOLD)
                .append(Component.text(kind.title, kind.colour))
                .append(Component.text(left <= 0 ? " is waiting at " : " appears in " + minutes(left) + " at ", NamedTextColor.WHITE))
                .append(Component.text(place(), NamedTextColor.YELLOW));
        for (Player p : to) {
            p.sendMessage(line.append(Component.text(" (" + way(p, spot) + (p.getWorld() == spot.getWorld() ? " of you)" : ")"), NamedTextColor.GRAY)));
            p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, SoundCategory.HOSTILE, 1f, 0.7f);
        }
        plugin.getLogger().info("Told players: " + kind.title + " at " + place() + ".");
    }

    /** "640 blocks northeast", or the world if that is another one. */
    static String way(Player p, Location spot) {
        if (p.getWorld() != spot.getWorld()) {
            return "in the Overworld";
        }
        double dx = spot.getX() - p.getX();
        double dz = spot.getZ() - p.getZ();
        String[] names = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
        int i = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-dx, dz)) / 45), 8);
        return Math.round(Math.hypot(dx, dz)) + " blocks " + names[i];
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (announced && spot != null) {
            announce(List.of(e.getPlayer()));
        }
    }

    /** For the map: null until players have been told. */
    java.util.Map<String, Object> onMap() {
        return !announced || spot == null ? null : BossNightsPlugin.mapEntry("night-" + startsAt, kind, spot, "announced", startsAt);
    }

    // ---- surviving a restart ------------------------------------------------

    private void save() {
        state.set("pending.boss", kind.id());
        state.set("pending.starts-at", startsAt);
        state.set("pending.scheduled", scheduled);
        state.set("pending.announced", announced);
        state.set("pending.world", spot.getWorld().getName());
        state.set("pending.x", spot.getBlockX());
        state.set("pending.y", spot.getBlockY());
        state.set("pending.z", spot.getBlockZ());
        store();
    }

    private void resume() {
        Kind boss = Kind.of(state.getString("pending.boss", ""));
        World world = Bukkit.getWorld(state.getString("pending.world", ""));
        long at = state.getLong("pending.starts-at");
        if (boss == null || world == null || System.currentTimeMillis() > at + waitMillis()) {
            state.set("pending", null);
            return;
        }
        kind = boss;
        startsAt = at;
        scheduled = state.getBoolean("pending.scheduled");
        announced = state.getBoolean("pending.announced");
        warned = minutesLeft(System.currentTimeMillis());
        toldAt = Math.min(System.currentTimeMillis(), startsAt - warningMillis());
        spot = new Location(world, state.getInt("pending.x") + 0.5, state.getInt("pending.y"), state.getInt("pending.z") + 0.5);
    }

    private void store() {
        try {
            state.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not save " + file.getName(), ex);
        }
    }

    /** The plugin is being switched off. The plan itself stays saved. */
    void close() {
        countdown.hide();
    }
}
