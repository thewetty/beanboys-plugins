package net.thewetty.communityquests;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

/** One quest from config.yml. Throws IllegalArgumentException with a readable reason when it is written wrong. */
record Quest(String id, String title, String goal, Type type, Set<String> targets, Set<String> exclude,
             int amount, int levels, List<ItemStack> items) {

    enum Type { MINE, HARVEST, KILL, FISH, BREED, TRADE }

    static final String MONSTERS = "MONSTERS";

    static Quest read(String id, ConfigurationSection c) {
        Type type;
        try {
            type = Type.valueOf(c.getString("type", "").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown type \"" + c.getString("type") + "\"");
        }
        int amount = c.getInt("amount");
        if (amount < 1) {
            throw new IllegalArgumentException("amount must be 1 or more");
        }
        Set<String> targets = names(type, c.getStringList("targets"));
        if (targets.isEmpty() && (type == Type.MINE || type == Type.HARVEST)) {
            throw new IllegalArgumentException("targets is empty");
        }
        List<ItemStack> items = new ArrayList<>();
        for (String line : c.getStringList("reward.items")) {
            items.add(item(line.trim()));
        }
        String goal = c.getString("goal", id).replace("{amount}", String.format(Locale.US, "%,d", amount));
        return new Quest(id, c.getString("title", id), goal, type, targets, names(type, c.getStringList("exclude")),
                amount, Math.max(0, c.getInt("reward.levels")), List.copyOf(items));
    }

    private static Set<String> names(Type type, List<String> raw) {
        Set<String> out = raw.stream().map(s -> s.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        for (String name : out) {
            boolean known = switch (type) {
                case KILL, BREED -> name.equals(MONSTERS) || isEntity(name);
                default -> Material.getMaterial(name) != null;
            };
            if (!known) {
                throw new IllegalArgumentException("unknown name \"" + name + "\"");
            }
        }
        return out;
    }

    private static boolean isEntity(String name) {
        try {
            EntityType.valueOf(name);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static ItemStack item(String line) {
        int amount = 1;
        String what = line;
        int space = line.lastIndexOf(' ');
        if (space > 0 && line.substring(space + 1).matches("\\d{1,4}")) {
            amount = Integer.parseInt(line.substring(space + 1));
            what = line.substring(0, space);
        }
        ItemStack stack = Bukkit.getItemFactory().createItemStack(what);
        if (stack.isEmpty() || amount < 1) {
            throw new IllegalArgumentException("bad reward \"" + line + "\"");
        }
        stack.setAmount(amount);
        return stack;
    }

    boolean counts(String name) {
        return (targets.isEmpty() || targets.contains(name)) && !exclude.contains(name);
    }
}
