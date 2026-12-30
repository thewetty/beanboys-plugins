package net.thewetty.beanmenu;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Collects the menu's parts: our own menu.yml, and beanmenu.yml from any other plugin's jar. The jars are read from
 * the folder because the menu on the G key is made before any plugin is loaded.
 */
final class Sections {

    private Sections() {
    }

    static List<Section> load(Path plugins, Consumer<String> warn) {
        Map<String, Section> all = new LinkedHashMap<>();
        try (InputStream in = Sections.class.getResourceAsStream("/menu.yml")) {
            add(all, in, "menu.yml", null, warn);
        } catch (IOException e) {
            warn.accept("menu.yml can't be read: " + e);
        }
        Set<String> present = new HashSet<>();
        Set<String> commands = new HashSet<>();
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(plugins, "*.jar")) {
            for (Path jar : jars) {
                try (ZipFile zip = new ZipFile(jar.toFile())) {
                    String name = name(zip, commands);
                    if (name == null) {
                        continue;
                    }
                    present.add(name);
                    ZipEntry extra = zip.getEntry("beanmenu.yml");
                    if (extra != null) {
                        try (InputStream in = zip.getInputStream(extra)) {
                            add(all, in, jar.getFileName() + "/beanmenu.yml", name, warn);
                        }
                    }
                } catch (IOException | InvalidConfigurationException e) {
                    warn.accept(jar.getFileName() + " is left out of the menu: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            warn.accept("The plugins folder can't be read: " + e);
        }
        List<Section> out = new ArrayList<>(all.values());
        out.removeIf(s -> !s.plugin().isEmpty() && !present.contains(s.plugin())
                || !s.command().isEmpty() && !commands.contains(s.command()));
        out.sort(Comparator.comparingInt(Section::order));
        return List.copyOf(out);
    }

    /** The plugin's name. Its commands are added to the set. */
    private static String name(ZipFile zip, Set<String> commands) throws IOException, InvalidConfigurationException {
        for (String file : List.of("paper-plugin.yml", "plugin.yml")) {
            ZipEntry e = zip.getEntry(file);
            if (e != null) {
                try (InputStream in = zip.getInputStream(e)) {
                    YamlConfiguration y = yaml(in);
                    ConfigurationSection c = y.getConfigurationSection("commands");
                    if (c != null) {
                        commands.addAll(c.getKeys(false));
                    }
                    return y.getString("name");
                }
            }
        }
        return null;
    }

    private static YamlConfiguration yaml(InputStream in) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        return y;
    }

    private static void add(Map<String, Section> all, InputStream in, String from, String plugin, Consumer<String> warn) {
        try {
            ConfigurationSection c = yaml(in).getConfigurationSection("sections");
            if (c == null) {
                return;
            }
            for (String id : c.getKeys(false)) {
                ConfigurationSection s = c.getConfigurationSection(id);
                if (!id.matches("[a-z0-9_-]+") || s == null) {
                    throw new IllegalArgumentException("\"" + id + "\" is not a usable part");
                }
                if (plugin != null && !s.contains("plugin")) {
                    s.set("plugin", plugin);
                }
                all.put(id, Section.read(id, s));
            }
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            warn.accept(from + " is left out of the menu: " + e.getMessage());
        }
    }
}
