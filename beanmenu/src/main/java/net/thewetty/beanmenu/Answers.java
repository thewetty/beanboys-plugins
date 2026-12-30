package net.thewetty.beanmenu;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;

/** Runs another plugin's command for a player and keeps its chat answer, so the menu can show it. */
final class Answers {

    private Answers() {
    }

    /** The answer's lines, or null when the command can't be used this way. */
    static List<Component> ask(Player player, String line) {
        String[] words = line.trim().split(" +");
        PluginCommand command = Bukkit.getPluginCommand(words[0]);
        if (command == null || !command.getPlugin().isEnabled() || !command.testPermissionSilent(player)) {
            return null;
        }
        List<Component> lines = new ArrayList<>();
        // The same player in every way, except that chat lines sent straight to it land in the list.
        Player listener = (Player) Proxy.newProxyInstance(Answers.class.getClassLoader(), new Class<?>[] {Player.class}, (self, method, args) -> {
            if (method.getName().equals("sendMessage") && args != null && keep(lines, args)) {
                return null;
            }
            if (method.getName().equals("equals")) {
                return args[0] == self || player.equals(args[0]);
            }
            try {
                return method.invoke(player, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        String[] rest = new String[words.length - 1];
        System.arraycopy(words, 1, rest, 0, rest.length);
        command.getExecutor().onCommand(listener, command, words[0], rest);
        return lines;
    }

    private static boolean keep(List<Component> lines, Object[] args) {
        // The message is the last argument, or the only one before a message type.
        for (Object a : args) {
            if (a instanceof ComponentLike c) {
                lines.add(c.asComponent());
                return true;
            }
            if (a instanceof String s) {
                lines.add(LegacyComponentSerializer.legacySection().deserialize(s));
                return true;
            }
            if (a instanceof String[] all) {
                for (String s : all) {
                    lines.add(LegacyComponentSerializer.legacySection().deserialize(s));
                }
                return true;
            }
        }
        return false;
    }

    /** What the player could type next after these words. */
    static List<String> options(Player player, String line) {
        String[] words = line.split(" ", -1);
        PluginCommand command = Bukkit.getPluginCommand(words[0]);
        if (command == null || !command.testPermissionSilent(player)) {
            return List.of();
        }
        String[] rest = new String[words.length - 1];
        System.arraycopy(words, 1, rest, 0, rest.length);
        return command.tabComplete(player, words[0], rest);
    }
}
