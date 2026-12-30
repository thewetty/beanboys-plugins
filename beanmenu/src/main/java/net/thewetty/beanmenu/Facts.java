package net.thewetty.beanmenu;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Small facts read from the other plugins, for the line on top and for hiding buttons that would do nothing.
 * They have no public interface, so this uses reflection: when something is renamed, that fact is just left out.
 */
final class Facts {

    private Facts() {
    }

    private static Plugin plugin(String name) {
        Plugin p = Bukkit.getPluginManager().getPlugin(name);
        return p != null && p.isEnabled() ? p : null;
    }

    private static Object call(Object on, String method, Object... args) throws ReflectiveOperationException {
        for (Class<?> c = on.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length && fits(m, args)) {
                    m.setAccessible(true);
                    return m.invoke(on, args);
                }
            }
        }
        throw new NoSuchMethodException(method);
    }

    private static boolean fits(Method m, Object[] args) {
        for (int i = 0; i < args.length; i++) {
            Class<?> t = m.getParameterTypes()[i];
            if (!t.isInstance(args[i]) && !(t == long.class && args[i] instanceof Long)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a button with this condition is worth showing. Unknown means yes. */
    static boolean holds(Player p, String when) {
        if (when.isEmpty()) {
            return true;
        }
        Plugin bank = plugin("BeanBank");
        if (bank == null) {
            return true;
        }
        try {
            Object clan = call(call(bank, "bank"), "clanOf", p.getUniqueId());
            return switch (when) {
                case "clan" -> clan != null;
                case "no-clan" -> clan == null;
                case "invited" -> clan == null && !invites(p).isEmpty();
                case "clan-leader" -> clan != null && ((UUID) call(clan, "leader")).equals(p.getUniqueId());
                default -> true;
            };
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /** The clans that invited this player. */
    static List<String> invites(Player p) {
        try {
            return names((List<?>) call(call(plugin("BeanBank"), "bank"), "invites", p.getUniqueId()));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of();
        }
    }

    /** The other people in this player's clan, online or not. */
    static List<String> clanmates(Player p) {
        try {
            Object bank = call(plugin("BeanBank"), "bank");
            List<String> all = names((List<?>) call(bank, "members", call(bank, "clanOf", p.getUniqueId())));
            all.remove(p.getName());
            return all;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> names(List<?> records) throws ReflectiveOperationException {
        List<String> out = new ArrayList<>();
        for (Object r : records) {
            out.add((String) call(r, "name"));
        }
        return out;
    }

    /** The lines under the title: the day, the player's money and a running boss fight. */
    static List<Component> now(Player p) {
        List<Component> parts = new ArrayList<>();
        Plugin days = plugin("DayCounter");
        if (days != null) {
            World w = Bukkit.getWorlds().getFirst();
            parts.add(Component.text(String.format(java.util.Locale.US, "Day %,d", w.getFullTime() / 24000L + days.getConfig().getLong("day-offset")), NamedTextColor.GREEN));
        }
        Plugin bank = plugin("BeanBank");
        if (bank != null) {
            try {
                parts.add(Component.text((String) call(bank, "money", (Long) call(bank, "balance", p)), NamedTextColor.GOLD));
            } catch (ReflectiveOperationException | RuntimeException e) {
                // Left out.
            }
        }
        parts.add(Component.text(Bukkit.getOnlinePlayers().size() + " online", NamedTextColor.GRAY));
        List<Component> lines = new ArrayList<>();
        lines.add(Component.join(net.kyori.adventure.text.JoinConfiguration.separator(Component.text("   |   ", NamedTextColor.DARK_GRAY)), parts));
        if (fighting()) {
            lines.add(Component.text("A boss fight is on right now!", NamedTextColor.LIGHT_PURPLE));
        }
        return lines;
    }

    private static boolean fighting() {
        Plugin boss = plugin("BossNights");
        try {
            return boss != null && call(boss, "fight") != null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** What BossNights 1.1.0 and newer has planned. */
    static List<Component> boss() {
        if (fighting()) {
            return List.of(Component.text("A boss fight is on right now!", NamedTextColor.LIGHT_PURPLE));
        }
        try {
            Plugin boss = plugin("BossNights");
            Field f = boss.getClass().getDeclaredField("events");
            f.setAccessible(true);
            String plan = (String) call(f.get(boss), "describe");
            return plan.startsWith("No boss night") ? List.of() : List.of(Component.text(plan, NamedTextColor.LIGHT_PURPLE));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of();
        }
    }
}
