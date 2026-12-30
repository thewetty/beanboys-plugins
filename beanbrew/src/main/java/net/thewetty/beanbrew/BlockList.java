package net.thewetty.beanbrew;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Who may not have the drink, and until when.
 *
 * <p>An empty, missing or damaged list means nobody has said who must be kept out, so then nobody gets a drink.
 * A block that has run out stays on the list: it still proves that somebody filled it in.
 */
final class BlockList {

    /** until is the first day they may drink; null means never. id is null when only the name is known. */
    record Entry(String name, UUID id, LocalDate until) { }

    private final File file;
    private final List<Entry> entries = new ArrayList<>();
    private String problem = "";

    BlockList(File file) {
        this.file = file;
        load();
    }

    private void load() {
        if (!file.exists()) {
            problem = "nobody is on the block list yet";
            return;
        }
        List<Entry> read = new ArrayList<>();
        try {
            YamlConfiguration yml = new YamlConfiguration();
            yml.load(file);
            for (Map<?, ?> m : yml.getMapList("blocked")) {
                Object name = m.get("name");
                Object id = m.get("uuid");
                Object until = m.get("until");
                if (name == null || until == null) {
                    throw new InvalidConfigurationException("an entry has no name or no until");
                }
                read.add(new Entry(name.toString(), id == null ? null : UUID.fromString(id.toString()),
                        day(until)));
            }
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException | DateTimeException e) {
            problem = "blocked.yml can't be read (" + e.getMessage() + ")";
            return;
        }
        entries.addAll(read);
        problem = entries.isEmpty() ? "nobody is on the block list yet" : "";
    }

    /** Typed by hand without quotes, a day arrives as a Date at midnight UTC. */
    private static LocalDate day(Object until) {
        if (until instanceof Date d) {
            return LocalDate.ofInstant(d.toInstant(), ZoneOffset.UTC);
        }
        return until.toString().equals("never") ? null : LocalDate.parse(until.toString());
    }

    /** Empty when the list is usable. */
    String problem() {
        return problem;
    }

    List<Entry> entries() {
        return List.copyOf(entries);
    }

    /** The entry that keeps this player out today, or null. */
    Entry blocks(UUID id, String name, ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        for (Entry e : entries) {
            if ((id.equals(e.id) || name.equalsIgnoreCase(e.name)) && (e.until == null || today.isBefore(e.until))) {
                return e;
            }
        }
        return null;
    }

    void put(Entry entry) throws IOException {
        List<Entry> next = without(entry.name, entry.id);
        next.add(entry);
        save(next);
    }

    boolean remove(String name, UUID id) throws IOException {
        List<Entry> next = without(name, id);
        if (next.size() == entries.size()) {
            return false;
        }
        save(next);
        return true;
    }

    private List<Entry> without(String name, UUID id) {
        List<Entry> next = new ArrayList<>(entries);
        next.removeIf(e -> e.name.equalsIgnoreCase(name) || (id != null && id.equals(e.id)));
        return next;
    }

    private void save(List<Entry> next) throws IOException {
        if (problem.startsWith("blocked.yml")) {
            throw new IOException(problem + ". Fix or move that file first, then use brew reload");
        }
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(List.of("Who may not buy, pick up or drink from the cooler. until: the first day they may, or never.",
                "The cooler is closed for everyone while this list is empty. After editing: brew reload"));
        yml.set("blocked", next.stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", e.name);
            if (e.id != null) {
                m.put("uuid", e.id.toString());
            }
            m.put("until", e.until == null ? "never" : e.until.toString());
            return m;
        }).toList());
        File part = new File(file.getPath() + ".part");
        yml.save(part);
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        entries.clear();
        entries.addAll(next);
        problem = entries.isEmpty() ? "nobody is on the block list yet" : "";
    }
}
