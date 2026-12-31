package net.thewetty.hunts;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/**
 * Shards and danger levels live in the player's own file, beside the gear they pay for, so a crash can't split the two.
 * This file only holds the places, the best times, and what is waiting for players who are away.
 */
final class Store {
    private final HuntsPlugin plugin;
    private final File file;
    private boolean broken;
    final Map<String, Site> sites = new LinkedHashMap<>();
    final Map<UUID, int[]> waiting = new HashMap<>();
    /** Danger level: seconds, then names. */
    final Map<Integer, List<String>> best = new HashMap<>();
    private final NamespacedKey shards;
    private final NamespacedKey danger;
    private final NamespacedKey points;

    Store(HuntsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        this.shards = new NamespacedKey(plugin, "shards");
        this.danger = new NamespacedKey(plugin, "danger");
        this.points = new NamespacedKey(plugin, "points");
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            plugin.getLogger().severe("data.yml can't be read and is left alone; nothing new is saved: " + e.getMessage());
            return;
        }
        ConfigurationSection s = y.getConfigurationSection("sites");
        for (String id : s == null ? List.<String>of() : s.getKeys(false)) {
            String owner = s.getString(id + ".owner");
            sites.put(id, new Site(id, s.getString(id + ".place"), s.getString(id + ".structure"), s.getInt(id + ".x"), s.getInt(id + ".z"),
                    owner == null ? null : UUID.fromString(owner)));
        }
        ConfigurationSection w = y.getConfigurationSection("waiting");
        for (String id : w == null ? List.<String>of() : w.getKeys(false)) {
            waiting.put(UUID.fromString(id), new int[] {w.getInt(id + ".shards"), w.getInt(id + ".danger")});
        }
        ConfigurationSection b = y.getConfigurationSection("best");
        for (String id : b == null ? List.<String>of() : b.getKeys(false)) {
            best.put(Integer.parseInt(id), b.getStringList(id));
        }
    }

    void save() {
        if (broken) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        for (Site s : sites.values()) {
            y.set("sites." + s.id + ".place", s.place);
            y.set("sites." + s.id + ".structure", s.structure);
            y.set("sites." + s.id + ".x", s.x);
            y.set("sites." + s.id + ".z", s.z);
            y.set("sites." + s.id + ".owner", s.owner == null ? null : s.owner.toString());
        }
        waiting.forEach((id, v) -> {
            y.set("waiting." + id + ".shards", v[0]);
            y.set("waiting." + id + ".danger", v[1]);
        });
        best.forEach((d, v) -> y.set("best." + d, new ArrayList<>(v)));
        try {
            plugin.getDataFolder().mkdirs();
            File next = new File(plugin.getDataFolder(), "data.yml.new");
            Files.writeString(next.toPath(), y.saveToString());
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }

    int shards(Player p) {
        return p.getPersistentDataContainer().getOrDefault(shards, PersistentDataType.INTEGER, 0);
    }

    void setShards(Player p, int n) {
        p.getPersistentDataContainer().set(shards, PersistentDataType.INTEGER, Math.max(0, n));
    }

    /** The highest danger level beaten. Other plugins may read "hunts:danger" from the player. */
    int danger(Player p) {
        return p.getPersistentDataContainer().getOrDefault(danger, PersistentDataType.INTEGER, 0);
    }

    void setDanger(Player p, int n) {
        p.getPersistentDataContainer().set(danger, PersistentDataType.INTEGER, n);
    }

    int points(Player p) {
        return p.getPersistentDataContainer().getOrDefault(points, PersistentDataType.INTEGER, 0);
    }

    void setPoints(Player p, int n) {
        p.getPersistentDataContainer().set(points, PersistentDataType.INTEGER, n);
    }

    /** Pays now, or on the next join. */
    void pay(UUID id, Player online, int amount, int beaten) {
        if (online != null && online.isOnline()) {
            setShards(online, shards(online) + amount);
            if (beaten > danger(online)) {
                setDanger(online, beaten);
            }
            return;
        }
        int[] v = waiting.computeIfAbsent(id, k -> new int[2]);
        v[0] += amount;
        v[1] = Math.max(v[1], beaten);
        save();
    }

    /** What came in while the player was away. */
    int collect(Player p) {
        int[] v = waiting.remove(p.getUniqueId());
        if (v == null) {
            return 0;
        }
        pay(p.getUniqueId(), p, v[0], v[1]);
        save();
        return v[0];
    }
}
