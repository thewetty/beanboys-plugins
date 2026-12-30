package net.thewetty.trophyhall;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

/** One kind of trophy, as set up in config.yml. */
record Trophy(String id, String title, TextColor color, List<Stat> stats, String show,
              Material hand, Material chest, Material icon) {

    record Stat(Statistic statistic, Material material, EntityType entity) {
        static Stat parse(String text) {
            String[] parts = text.toUpperCase(Locale.ROOT).split(":", 2);
            Statistic s = Statistic.valueOf(parts[0].trim());
            String of = parts.length > 1 ? parts[1].trim() : "";
            return switch (s.getType()) {
                case UNTYPED -> new Stat(s, null, null);
                case ENTITY -> new Stat(s, null, EntityType.valueOf(of));
                case BLOCK, ITEM -> new Stat(s, Material.valueOf(of), null);
            };
        }

        int read(OfflinePlayer p) {
            return material != null ? p.getStatistic(statistic, material)
                    : entity != null ? p.getStatistic(statistic, entity) : p.getStatistic(statistic);
        }
    }

    static Trophy parse(String id, ConfigurationSection c) {
        List<Stat> stats = new ArrayList<>();
        c.getStringList("statistics").forEach(s -> stats.add(Stat.parse(s)));
        if (stats.isEmpty()) {
            throw new IllegalArgumentException("no statistics listed");
        }
        TextColor color = TextColor.fromHexString(c.getString("color", "#ffd700"));
        return new Trophy(id, c.getString("title", id), color == null ? NamedTextColor.GOLD : color, List.copyOf(stats),
                c.getString("show", "number"), item(c, "hand"), item(c, "chest"), item(c, "icon"));
    }

    private static Material item(ConfigurationSection c, String key) {
        String name = c.getString(key, "");
        if (name.isBlank()) {
            return null;
        }
        Material m = Material.matchMaterial(name);
        if (m == null || !m.isItem()) {
            throw new IllegalArgumentException(key + ": unknown item " + name);
        }
        return m;
    }

    long read(OfflinePlayer p) {
        long sum = 0;
        for (Stat s : stats) {
            sum += s.read(p);
        }
        return sum;
    }

    String format(long score) {
        return switch (show) {
            case "distance" -> score >= 100_000 ? String.format(Locale.US, "%,.1f km", score / 100_000.0)
                    : score / 100 + " m";
            case "time" -> String.format(Locale.US, "%,.1f hours", score / 72_000.0);
            default -> String.format(Locale.US, "%,d", score);
        };
    }
}
