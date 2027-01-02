package net.thewetty.bossnights;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class BossNightsPlugin extends JavaPlugin {
    /** Kept after it ends, because someone can still die of the last hit. */
    private BossFight latest;
    private BossFight fight;
    private Companions companions;
    private BossEvents events;
    private String fightId;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addNewSettings();
        Kind.rename(getConfig());
        getServer().getPluginManager().registerEvents(new FightListener(this), this);
        getServer().getPluginManager().registerEvents(new Loot(), this);
        companions = new Companions(this);
        getServer().getPluginManager().registerEvents(companions, this);
        java.util.Objects.requireNonNull(getCommand("bosspet")).setExecutor(companions);
        java.util.Objects.requireNonNull(getCommand("bosslore")).setExecutor(new Lore());
        java.util.Objects.requireNonNull(getCommand("beanboy")).setExecutor(new CallBeanBoy(this));
        getServer().getScheduler().runTaskTimer(this, companions::tick, 1L, 1L);
        events = new BossEvents(this);
        getServer().getPluginManager().registerEvents(events, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                events.tick();
            } catch (RuntimeException ex) {
                getLogger().log(java.util.logging.Level.SEVERE, "The planned boss night was dropped because of an error", ex);
                events.cancel();
            }
        }, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, () -> {
            if (fight == null) {
                return;
            }
            try {
                fight.tick();
            } catch (RuntimeException ex) {
                // Never leave a half-working boss behind.
                getLogger().log(java.util.logging.Level.SEVERE, "Boss fight stopped because of an error", ex);
                fight.end();
            }
            if (fight.isOver()) {
                fight = null;
            }
        }, 1L, 1L);
    }

    @Override
    public void onDisable() {
        if (companions != null) {
            companions.removeAll();
        }
        if (events != null) {
            events.close();
        }
        if (fight != null) {
            fight.end();
            fight = null;
        }
    }

    Companions companions() {
        return companions;
    }

    /** The fight whose rules cover a death right now, or null. */
    BossFight coveringDeaths() {
        return latest != null && latest.coversDeaths() ? latest : null;
    }

    /** The running fight, or null. */
    BossFight fight() {
        return fight != null && !fight.isOver() ? fight : null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "start" -> start(sender, args);
            case "stop" -> {
                if (fight() == null) {
                    tell(sender, events.cancel() ? "The planned boss night was called off." : "No boss night is running.");
                } else {
                    fight.end();
                    fight = null;
                    Bukkit.broadcast(Component.text("The boss night was called off.", NamedTextColor.GRAY));
                }
            }
            case "status" -> tell(sender, fight() == null ? "No boss night is running. " + events.describe() : fight.describe());
            case "schedule" -> tell(sender, events.describe());
            case "event" -> event(sender, args);
            // Makes the boss use one attack now. For showing off or testing.
            case "attack" -> {
                boolean done = false;
                try {
                    done = fight() != null && args.length > 1 && fight.force(args[1]);
                } catch (IllegalArgumentException ignored) {
                    // Not the name of an attack.
                }
                tell(sender, done ? "Attack started." : "Use this during a fight: /bossnight attack <name of the attack>.");
            }
            // For someone who missed out, for example because they lost their connection.
            case "companion" -> {
                Player to = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                Kind kind = args.length > 1 ? Kind.of(args[1]) : null;
                if (to == null || kind == null) {
                    tell(sender, "Use /bossnight companion <boss> <player>. The player must be online.");
                } else {
                    companions.unlock(to.getUniqueId(), kind);
                    tell(sender, to.getName() + " has " + Companions.name(kind) + " now.");
                }
            }
            case "reload" -> {
                reloadConfig();
                Kind.rename(getConfig());
                tell(sender, "BossNights reloaded. Changes apply to the next fight.");
            }
            default -> tell(sender, "Use /bossnight start <" + String.join("|", Kind.ids()) + ">, stop, status, event, schedule or reload. The arena goes where you stand.");
        }
        return true;
    }

    private void start(CommandSender sender, String[] args) {
        Kind kind = args.length > 1 ? Kind.of(args[1]) : null;
        if (kind == null) {
            tell(sender, "Which boss? Use /bossnight start " + String.join(", ", Kind.ids()) + ".");
            return;
        }
        Player at = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player p ? p : null;
        if (at == null) {
            tell(sender, args.length > 2 ? "That player is not online." : "From the console, use: bossnight start <boss> <player>");
            return;
        }
        if (fight() != null) {
            tell(sender, "A boss night is already running. Use /bossnight stop to end it.");
            return;
        }
        if (at.getWorld().getDifficulty() == Difficulty.PEACEFUL) {
            tell(sender, "The boss can't appear on Peaceful difficulty.");
            return;
        }
        Location centre = Arena.ground(at.getLocation());
        if (centre == null || Arena.openShare(centre) < 0.7) {
            tell(sender, "There isn't enough open, flat ground here. The boss needs about 16 by 16 blocks with 8 blocks of air above.");
            return;
        }
        begin(kind, centre, "fight-" + System.currentTimeMillis());
        tell(sender, "Boss night started. /bossnight stop ends it.");
    }

    void begin(Kind kind, Location centre, String id) {
        fight = new BossFight(this, kind, centre);
        latest = fight;
        fightId = id;
    }

    /** One like the scheduled ones, but now: /bossnight event [boss] [minutes]. */
    private void event(CommandSender sender, String[] args) {
        Kind kind = args.length > 1 ? Kind.of(args[1]) : null;
        if (args.length > 1 && kind == null && !args[1].equalsIgnoreCase("next")) {
            tell(sender, "Which boss? Use /bossnight event " + String.join(", ", Kind.ids()) + " or next.");
            return;
        }
        int minutes = getConfig().getInt("schedule.warning-minutes");
        if (args.length > 2) {
            try {
                minutes = Math.clamp(Integer.parseInt(args[2]), 1, 120);
            } catch (NumberFormatException ex) {
                tell(sender, "The minutes must be a whole number, such as 15.");
                return;
            }
        }
        tell(sender, events.call(kind, minutes)
                ? "Looking for a place in the wild. Everyone will be told where it is. /bossnight stop calls it off."
                : "There is one already. " + events.describe());
    }

    /**
     * For map plugins: the boss that has been announced or is being fought, or null. Call it on the main thread.
     * Keys: id, boss, name, location, state (announced, countdown or fighting) and startsAt (epoch milliseconds).
     */
    public java.util.Map<String, Object> bossOnMap() {
        return fight() != null ? fight.onMap(fightId) : events == null ? null : events.onMap();
    }

    static java.util.Map<String, Object> mapEntry(String id, Kind kind, Location at, String state, long startsAt) {
        return java.util.Map.of("id", id, "boss", kind.id(), "name", kind.title, "location", at.clone(), "state", state, "startsAt", startsAt);
    }

    /** Versions before 1.1.0 wrote a config.yml without the schedule. Adds that part and leaves the rest as it is. */
    private void addNewSettings() {
        java.nio.file.Path file = getDataFolder().toPath().resolve("config.yml");
        try (java.io.InputStream in = getResource("config.yml")) {
            String mine = java.nio.file.Files.readString(file);
            // Version 1.1.0 knew five bosses. If nobody changed that list, the new ones join it.
            String five = "bosses: [shadow, jasper, jimmy, suckalot, hollow]";
            if (mine.contains(five)) {
                mine = mine.replace(five, "bosses: [" + String.join(", ", Kind.ids()) + "]");
                java.nio.file.Files.writeString(file, mine);
                reloadConfig();
                getLogger().info("Added the new bosses to the schedule in config.yml.");
            }
            if (in == null || java.util.regex.Pattern.compile("(?m)^schedule:").matcher(mine).find()) {
                return;
            }
            String full = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            // The old default was only a guess.
            mine = mine.replaceFirst("(?m)^shadow-coat: ashen[ \\t]*$", "shadow-coat: black");
            java.nio.file.Files.writeString(file, mine.stripTrailing() + "\n\n" + full.substring(full.indexOf("# Boss nights that start by themselves")));
            reloadConfig();
            getLogger().info("Added the schedule settings to config.yml.");
        } catch (java.io.IOException ex) {
            getLogger().log(java.util.logging.Level.WARNING, "Could not add the schedule settings to config.yml", ex);
        }
    }

    private static void tell(CommandSender to, String text) {
        to.sendMessage(Component.text(text));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("start", "stop", "status", "event", "schedule", "companion", "reload").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("companion")
                || args[0].equalsIgnoreCase("event"))) {
            return Kind.ids().stream().filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        return args.length == 3 && (args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("companion")) ? null : List.of();
    }
}
