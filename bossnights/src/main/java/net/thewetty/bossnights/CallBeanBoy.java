package net.thewetty.bossnights;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

/** /beanboy: pays with levels or beans, and he comes. Nobody pays when he can't. */
final class CallBeanBoy implements TabExecutor {
    private final BossNightsPlugin plugin;
    private final Map<UUID, Integer> asked = new HashMap<>();

    CallBeanBoy(BossNightsPlugin plugin) {
        this.plugin = plugin;
    }

    private static boolean bank() {
        return Bukkit.getPluginManager().isPluginEnabled("BeanBank");
    }

    /** One line with both prices to click, or null when he is switched off. */
    static Component offer(FileConfiguration config) {
        if (!config.getBoolean("beanboy.enabled")) {
            return null;
        }
        Component line = Component.text("Need a hand? Call The BeanBoy: ", NamedTextColor.GRAY);
        int levels = config.getInt("beanboy.levels");
        int beans = config.getInt("beanboy.beans");
        if (levels > 0) {
            line = line.append(button(levels + " levels", "levels"));
        }
        if (beans > 0 && bank()) {
            line = line.append(Component.text(levels > 0 ? " or " : "", NamedTextColor.GRAY)).append(button(beans + " beans", "beans"));
        }
        return line;
    }

    private static Component button(String text, String how) {
        return Component.text(text, NamedTextColor.GOLD, TextDecoration.UNDERLINED).clickEvent(ClickEvent.runCommand("/beanboy " + how))
                .append(Component.text(" (/beanboy " + how + ")", NamedTextColor.AQUA).decoration(TextDecoration.UNDERLINED, false));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Only players can call him, during a boss fight."));
            return true;
        }
        FileConfiguration config = plugin.getConfig();
        String how = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        Component offer = offer(config);
        if (offer == null) {
            no(p, "The BeanBoy is on holiday.");
        } else if (how.equals("levels") && config.getInt("beanboy.levels") > 0) {
            call(p, true, config.getInt("beanboy.levels"));
        } else if (how.equals("beans") && config.getInt("beanboy.beans") > 0 && bank()) {
            call(p, false, config.getInt("beanboy.beans"));
        } else {
            p.sendMessage(offer);
            p.sendMessage(Component.text("He joins a boss fight for " + config.getInt("beanboy.seconds")
                    + " seconds. He hits the boss, distracts him and cheers you on. Once per fight.", NamedTextColor.GRAY));
        }
        return true;
    }

    private void call(Player p, boolean levels, int price) {
        // Bedrock can send one tap twice.
        Integer last = asked.put(p.getUniqueId(), Bukkit.getCurrentTick());
        if (last != null && Bukkit.getCurrentTick() - last < 10) {
            return;
        }
        // The bank only answers at once when it isn't asked from inside another command.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                payAndCall(p, levels, price);
            }
        });
    }

    private void payAndCall(Player p, boolean levels, int price) {
        BossFight fight = plugin.fight();
        String why = fight == null ? "He only comes to boss fights." : fight.whyNoHelper(p);
        if (why != null) {
            no(p, why);
            return;
        }
        Location where = fight.helperSpot(p);
        if (where == null) {
            no(p, "There is no room for him here. Stand on open ground.");
            return;
        }
        if (levels) {
            if (p.getLevel() < price) {
                no(p, "He asks for " + price + " levels, and you have " + p.getLevel() + ".");
                return;
            }
            p.setLevel(p.getLevel() - price);
        } else if (!charge(p, price)) {
            return;
        }
        try {
            fight.call(where, p);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "The BeanBoy could not come, so " + (levels ? "the levels" : "the beans") + " go back", ex);
            if (levels) {
                p.setLevel(p.getLevel() + price);
            } else {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "beanbank:bank payout " + p.getUniqueId() + " " + price + " refund-" + UUID.randomUUID() + " The BeanBoy could not come");
            }
            no(p, "He couldn't make it. You have your " + (levels ? "levels" : "beans") + " back.");
        }
    }

    /** BeanBank answers in words. Only " now has " means that the beans are gone. */
    private boolean charge(Player p, int beans) {
        StringBuilder answer = new StringBuilder();
        try {
            Bukkit.dispatchCommand(Bukkit.createCommandSender(c -> answer.append(PlainTextComponentSerializer.plainText().serialize(c)).append('\n')),
                    "beanbank:bank take " + p.getUniqueId() + " " + beans + " Called The BeanBoy");
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "BeanBank did not answer", ex);
        }
        if (answer.indexOf(" now has ") >= 0) {
            return true;
        }
        no(p, answer.indexOf("not enough") >= 0 ? "He asks for " + beans + " beans, and you don't have that many." : "The bank isn't answering. Nothing was paid.");
        return false;
    }

    private static void no(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length != 1 ? List.of() : (bank() ? List.of("levels", "beans") : List.of("levels")).stream()
                .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
