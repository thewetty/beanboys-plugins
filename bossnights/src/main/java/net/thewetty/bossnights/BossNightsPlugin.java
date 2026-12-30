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

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(new FightListener(this), this);
        getServer().getPluginManager().registerEvents(new Loot(), this);
        companions = new Companions(this);
        getServer().getPluginManager().registerEvents(companions, this);
        java.util.Objects.requireNonNull(getCommand("bosspet")).setExecutor(companions);
        getServer().getScheduler().runTaskTimer(this, companions::tick, 1L, 1L);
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
                    tell(sender, "No boss night is running.");
                } else {
                    fight.end();
                    fight = null;
                    Bukkit.broadcast(Component.text("The boss night was called off.", NamedTextColor.GRAY));
                }
            }
            case "status" -> tell(sender, fight() == null ? "No boss night is running." : fight.describe());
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
                tell(sender, "BossNights reloaded. Changes apply to the next fight.");
            }
            default -> tell(sender, "Use /bossnight start <" + String.join("|", Kind.ids()) + ">, stop, status or reload. The arena goes where you stand.");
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
        fight = new BossFight(this, kind, centre);
        latest = fight;
        tell(sender, "Boss night started. /bossnight stop ends it.");
    }

    private static void tell(CommandSender to, String text) {
        to.sendMessage(Component.text(text));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("start", "stop", "status", "companion", "reload").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("companion"))) {
            return Kind.ids().stream().filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        return args.length == 3 && (args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("companion")) ? null : List.of();
    }
}
