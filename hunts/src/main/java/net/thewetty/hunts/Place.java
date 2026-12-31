package net.thewetty.hunts;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.generator.structure.Structure;

/** A dimension hunts can happen in. Everything is looked up by name, so a later dimension needs settings and no code. */
record Place(String id, NamespacedKey dimension, int nearest, int farthest, List<Structure> structures, List<EntityType> monsters,
             EntityType leader, String leaderName) {

    World world() {
        return Bukkit.getWorld(dimension);
    }

    static List<Place> read(HuntsPlugin plugin) {
        List<Place> all = new ArrayList<>();
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("places");
        if (root == null) {
            return all;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(id);
            NamespacedKey key = c == null ? null : NamespacedKey.fromString(c.getString("dimension", ""));
            if (key == null || Bukkit.getWorld(key) == null) {
                plugin.getLogger().info("Hunts: this server has no dimension for \"" + id + "\", skipped.");
                continue;
            }
            List<String> unknown = new ArrayList<>();
            List<Structure> structures = new ArrayList<>();
            Registry<Structure> known = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
            for (String name : c.getStringList("structures")) {
                NamespacedKey k = NamespacedKey.fromString(name);
                Structure s = k == null ? null : known.get(k);
                if (s == null) {
                    unknown.add(name);
                } else {
                    structures.add(s);
                }
            }
            List<EntityType> monsters = new ArrayList<>();
            for (String name : c.getStringList("monsters")) {
                EntityType t = mob(name);
                if (t == null) {
                    unknown.add(name);
                } else {
                    monsters.add(t);
                }
            }
            EntityType leader = mob(c.getString("leader", ""));
            if (!unknown.isEmpty()) {
                plugin.getLogger().info("Hunts: not on this server, skipped in \"" + id + "\": " + String.join(", ", unknown));
            }
            if (structures.isEmpty() || monsters.isEmpty()) {
                plugin.getLogger().warning("Hunts: \"" + id + "\" has no usable structures or monsters, so no hunts there.");
                continue;
            }
            int near = Math.max(0, c.getInt("nearest"));
            all.add(new Place(id, key, near, Math.max(near + 500, c.getInt("farthest")), List.copyOf(structures), List.copyOf(monsters),
                    leader == null ? monsters.getFirst() : leader, c.getString("leader-name", "The Leader")));
        }
        return all;
    }

    private static EntityType mob(String name) {
        NamespacedKey k = NamespacedKey.fromString(name);
        EntityType t = k == null ? null : Registry.ENTITY_TYPE.get(k);
        return t != null && t.getEntityClass() != null && Mob.class.isAssignableFrom(t.getEntityClass()) ? t : null;
    }
}
