package net.thewetty.beanmenu;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

/** One part of the menu, as written in menu.yml or in another plugin's beanmenu.yml. */
record Section(String id, int order, String plugin, String command, String name, Icon icon, String tip, String live,
        List<String> about, List<String> guide, List<Entry> buttons, List<Entry> tools, String toolsPermission) {

    /** A texture's name in the Java game and in the Bedrock game. */
    record Icon(String java, String bedrock) {
        static Icon of(String s) {
            if (s == null || s.isBlank()) {
                return null;
            }
            String[] p = s.trim().split(" +");
            return new Icon(p[0], p.length > 1 ? p[1] : p[0]);
        }
    }

    /** A button. "show" puts the command's answer in the menu, "run" types it for the player. */
    record Entry(String label, Icon icon, String tip, String show, String run, String when, String needs,
            String permission, String confirm) {
    }

    static Section read(String id, ConfigurationSection c) {
        return new Section(id, c.getInt("order", 100), c.getString("plugin", ""), c.getString("command", ""), c.getString("name", id), Icon.of(c.getString("icon")),
                c.getString("tip", ""), c.getString("live"), c.getStringList("about"), c.getStringList("guide"),
                entries(c, "buttons"), entries(c, "tools"), c.getString("tools-permission", "beanmenu.admin"));
    }

    private static List<Entry> entries(ConfigurationSection c, String key) {
        List<Entry> out = new ArrayList<>();
        for (var raw : c.getMapList(key)) {
            MemoryConfiguration e = new MemoryConfiguration();
            raw.forEach((k, v) -> e.set(String.valueOf(k), v));
            if (e.getString("label") == null || (e.getString("show") == null) == (e.getString("run") == null)) {
                throw new IllegalArgumentException("a button in " + key + " needs a label and either show or run");
            }
            out.add(new Entry(e.getString("label"), Icon.of(e.getString("icon")), e.getString("tip", ""), e.getString("show"),
                    e.getString("run"), e.getString("when", ""), e.getString("needs", ""), e.getString("permission", ""), e.getString("confirm")));
        }
        return out;
    }
}
