package net.thewetty.newyear;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class NewYearPartyPlugin extends JavaPlugin implements Listener {
    private static final long MINUTE = 60_000L;
    private static final long REHEARSAL = 20_000L;
    /** A gift that did not fit is kept this long. After that the plugin looks forward to the next New Year. */
    private static final int GIFT_DAYS = 30;

    private NamespacedKey rocketKey;
    private ZoneId zone;
    private long midnight;
    private int year;
    private Gifts gifts;
    private Show show;
    private long lastLeft;
    private int ticks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        rocketKey = new NamespacedKey(this, "rocket");
        plan();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        getLogger().info("Next party: " + when());
    }

    @Override
    public void onDisable() {
        if (show != null) {
            show.end();
            show = null;
        }
    }

    NamespacedKey rocketKey() {
        return rocketKey;
    }

    Gifts gifts() {
        return gifts;
    }

    /** Works out which midnight is meant and reads that party's guest list. */
    private void plan() {
        try {
            zone = ZoneId.of(getConfig().getString("time-zone", "America/New_York"));
        } catch (DateTimeException e) {
            zone = ZoneId.of("America/New_York");
            getLogger().warning("time-zone in config.yml is not a time zone, so " + zone + " is used.");
        }
        ZonedDateTime at = null;
        Object set = getConfig().get("midnight", "auto");
        if (!String.valueOf(set).equalsIgnoreCase("auto")) {
            try {
                // Without quotes, YAML has already turned it into a Date, as if it were UTC.
                at = (set instanceof java.util.Date d ? LocalDateTime.ofInstant(d.toInstant(), ZoneOffset.UTC)
                        : LocalDateTime.parse(String.valueOf(set))).atZone(zone);
            } catch (DateTimeException e) {
                getLogger().warning("midnight in config.yml should look like 2027-01-01T00:00, so the next January 1 is used.");
            }
        }
        if (at == null) {
            at = LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone);
            if (at.plusDays(GIFT_DAYS).isBefore(ZonedDateTime.now(zone))) {
                at = at.toLocalDate().plusYears(1).atStartOfDay(zone);
            }
        }
        midnight = at.toInstant().toEpochMilli();
        year = at.getYear();
        gifts = new Gifts(this, year);
        lastLeft = left();
    }

    private long left() {
        return midnight - System.currentTimeMillis();
    }

    private long lateMillis() {
        return Math.clamp(getConfig().getInt("gift.late-minutes", 10), 0, 1440) * MINUTE;
    }

    // ---- the clock -----------------------------------------------------

    private void tick() {
        ticks++;
        if (show != null) {
            try {
                show.tick();
            } catch (RuntimeException e) {
                getLogger().log(Level.SEVERE, "The show stopped because of an error", e);
                show.end();
            }
            if (show.isOver()) {
                show = null;
            }
        }
        if (ticks % 5 != 0 || !gifts.usable()) {
            return;
        }
        long left = left();
        if (left > 0) {
            remind(left);
        }
        lastLeft = left;
        boolean anyone = !Bukkit.getOnlinePlayers().isEmpty();
        if (!gifts.held() && anyone && (show == null || !show.isReal())) {
            if (left > 0 && left <= Math.max(1, getConfig().getInt("bar-minutes", 10)) * MINUTE) {
                begin(midnight);
            } else if (left <= 0 && -left < lateMillis()) {
                // The server was down or empty at midnight. Better a few minutes late than not at all.
                begin(System.currentTimeMillis() + 15_000);
            }
        }
        if (ticks % 40 == 0 && gifts.held()) {
            if (left <= 0 && -left < lateMillis()) {
                gifts.welcome(Bukkit.getOnlinePlayers());
            }
            gifts.handOut();
        }
        // Weeks later: on to the next year without a restart.
        if (ticks % 72_000 == 0 && show == null && -left > GIFT_DAYS * 24 * 60 * MINUTE) {
            plan();
        }
    }

    private void begin(long at) {
        if (show != null) {
            show.end();
        }
        show = new Show(this, at, year, true, null);
    }

    /** Called by the real show when the countdown reaches zero. */
    void midnight() {
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        gifts.welcome(Bukkit.getOnlinePlayers());
        gifts.handOut();
        Bukkit.broadcast(rupert("Happy New Year! " + year + " is here. All systems report joy."));
    }

    private void remind(long left) {
        for (int minutes : getConfig().getIntegerList("reminders")) {
            if (lastLeft > minutes * MINUTE && left <= minutes * MINUTE) {
                Bukkit.broadcast(rupert(length(minutes * MINUTE) + " until " + year + "! Be online at "
                        + (atMidnight() ? "midnight" : clock()) + zoneName() + " for fireworks and a gift."));
                return;
            }
        }
    }

    // ---- words ---------------------------------------------------------

    static Component rupert(String line) {
        return Component.text("Rupert: ", NamedTextColor.AQUA).append(Component.text(line, NamedTextColor.WHITE));
    }

    private ZonedDateTime local() {
        return Instant.ofEpochMilli(midnight).atZone(zone);
    }

    private boolean atMidnight() {
        return local().toLocalTime().toSecondOfDay() == 0;
    }

    private String clock() {
        return java.time.format.DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(local());
    }

    private String zoneName() {
        String name = getConfig().getString("time-zone-name", "Eastern");
        return name.isBlank() ? "" : " " + name;
    }

    private String when() {
        return java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy, h:mm a", Locale.US).format(local()) + zoneName();
    }

    private static String length(long millis) {
        long minutes = Math.max(1, Math.round(millis / (double) MINUTE));
        long d = minutes / 1440;
        long h = minutes / 60 % 24;
        long m = minutes % 60;
        String text = (d > 0 ? d + (d == 1 ? " day " : " days ") : "") + (h > 0 ? h + (h == 1 ? " hour " : " hours ") : "")
                + (m > 0 && d == 0 ? m + (m == 1 ? " minute" : " minutes") : "");
        return text.trim();
    }

    private static void say(CommandSender to, String text) {
        to.sendMessage(Component.text(text));
    }

    // ---- command -------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 || !sender.hasPermission("newyearparty.admin") ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "rehearse" -> rehearse(sender, args.length > 1 && args[1].equalsIgnoreCase("all"));
            case "stop" -> {
                if (show == null) {
                    say(sender, "Nothing is running.");
                } else if (show.isReal() && !show.afterMidnight()) {
                    say(sender, "The real countdown is running. To call the party off, remove the plugin or change midnight in config.yml.");
                } else {
                    boolean real = show.isReal();
                    show.end();
                    show = null;
                    say(sender, real ? "The fireworks have stopped. Everyone still gets their gift." : "Rehearsal stopped.");
                }
            }
            case "status" -> say(sender, "Party: " + when() + ". " + (!gifts.usable() ? "The guest list can't be read. See the console."
                    : gifts.held() ? "It has been held, with " + gifts.guestCount() + " guest(s)." : "Not held yet.")
                    + " Gift: " + gifts.describe() + "." + (show == null ? "" : show.isReal() ? " The show is on." : " A rehearsal is on."));
            case "reload" -> {
                if (show != null) {
                    say(sender, "Not while the show is on. Try again when it is over.");
                } else {
                    reloadConfig();
                    plan();
                    say(sender, "Reloaded. Party: " + when() + ".");
                }
            }
            case "" -> say(sender, left() > 0 ? length(left()) + " until " + year + ". The party is on " + when() + "." : "Happy New Year " + year + "!");
            default -> say(sender, "Use /newyear, /newyear rehearse, /newyear rehearse all, /newyear stop, /newyear status or /newyear reload.");
        }
        return true;
    }

    private void rehearse(CommandSender sender, boolean all) {
        if (show != null) {
            say(sender, "A show is already running.");
        } else if (!gifts.held() && left() > -lateMillis() && left() < 15 * MINUTE) {
            say(sender, "The real party is too close for a rehearsal.");
        } else if (all || !(sender instanceof Player)) {
            show = new Show(this, System.currentTimeMillis() + REHEARSAL, year, false, null);
            Bukkit.broadcast(rupert("This is a rehearsal of the New Year's party. 20 seconds!"));
        } else {
            show = new Show(this, System.currentTimeMillis() + REHEARSAL, year, false, (Player) sender);
            say(sender, "Rehearsal in 20 seconds. Only you see it, and nobody gets a gift. /newyear stop ends it.");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("newyearparty.admin")) {
            return List.of();
        }
        List<String> options = args.length == 1 ? List.of("rehearse", "status", "stop", "reload")
                : args.length == 2 && args[0].equalsIgnoreCase("rehearse") ? List.of("all") : List.of();
        return options.stream().filter(o -> o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }

    // ---- players -------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && gifts.usable() && !gifts.held() && left() > MINUTE && left() < 24 * 60 * MINUTE) {
                p.sendMessage(rupert("New Year's party " + (atMidnight() ? "at midnight" : "at " + clock()) + zoneName() + ", in " + length(left())
                        + ". Be online for fireworks and a gift."));
            }
        }, 60L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (show != null) {
            show.forget(e.getPlayer());
        }
    }

    // ---- party rockets are only for looking at -------------------------

    private boolean isPartyRocket(Entity e) {
        return e != null && e.getPersistentDataContainer().has(rocketKey, PersistentDataType.BYTE);
    }

    /** Exploding stars normally hurt whoever is close, such as someone flying past. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (isPartyRocket(e.getDamager())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(ProjectileHitEvent e) {
        if (isPartyRocket(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    /** Keeps sculk sensors, and whatever is wired to them, from hearing the show. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onVibration(GenericGameEvent e) {
        // The burst itself names no entity, only a place.
        if (isPartyRocket(e.getEntity()) || e.getEntity() == null && show != null && show.hasRocketAt(e.getLocation())) {
            e.setCancelled(true);
        }
    }
}
