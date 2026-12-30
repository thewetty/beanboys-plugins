package net.thewetty.railwaystations;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class RailwayStationsPlugin extends JavaPlugin {
    private static final long POLL_TICKS = 4;
    /** Extra blocks to travel before a station can announce itself again. */
    private static final double LEAVE_MARGIN = 8;
    private static final int MAX_NAME = 32;
    /** Titles are drawn four times normal size, so longer names would run off the screen. */
    private static final int MAX_BIG_NAME = 16;
    /** How long DayCounter's new-day popup owns the middle of the screen. */
    private static final int DAY_POPUP_TICKS = 170;
    private static final TextColor DEFAULT_COLOR = NamedTextColor.GOLD;

    private static final Map<String, NamespacedKey> WORLDS = Map.of(
            "nether", NamespacedKey.minecraft("the_nether"),
            "overworld", NamespacedKey.minecraft("overworld"),
            "end", NamespacedKey.minecraft("the_end"));

    /** By lower-case name, in the order they were added. */
    private final Map<String, Station> stations = new LinkedHashMap<>();
    /** Everyone riding a minecart now. */
    private final Map<UUID, Ride> rides = new HashMap<>();
    private boolean stationsUnreadable;
    private long lastDay;
    private int dayPopupUntil;

    private static final class Ride {
        /** Lower-case name of the station the cart is at, or null. */
        String at;
        Station shown;
        int shownTick;
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        load();
        lastDay = day();
        getServer().getScheduler().runTaskTimer(this, this::poll, POLL_TICKS, POLL_TICKS);
        getLogger().info(stations.size() + " station(s) loaded.");
    }

    // ---- riding --------------------------------------------------------

    private void poll() {
        checkNewDay();
        rides.keySet().removeIf(id -> {
            Player p = Bukkit.getPlayer(id);
            return p == null || !(p.getVehicle() instanceof Minecart);
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!(p.getVehicle() instanceof Minecart cart)) {
                continue;
            }
            Location at = cart.getLocation();
            Ride ride = rides.get(p.getUniqueId());
            if (ride == null) {
                // Just got in. They can see where they are, so don't announce the station they start from.
                ride = new Ride();
                ride.at = key(nearest(at));
                rides.put(p.getUniqueId(), ride);
                continue;
            }
            Station here = nearest(at);
            if (here == null) {
                Station last = ride.at == null ? null : stations.get(ride.at);
                if (last == null || !last.within(at, radius(last) + LEAVE_MARGIN, height() + LEAVE_MARGIN)) {
                    ride.at = null;
                }
            } else if (!key(here).equals(ride.at)) {
                ride.at = key(here);
                ride.shown = here;
                ride.shownTick = Bukkit.getCurrentTick();
                announce(p, here);
            }
        }
    }

    private Station nearest(Location at) {
        double height = height();
        return stations.values().stream()
                .filter(s -> s.within(at, radius(s), height))
                .min(Comparator.comparingDouble(s -> s.distanceSquared(at)))
                .orElse(null);
    }

    private int radius(Station s) {
        return s.radius() > 0 ? s.radius() : Math.max(3, getConfig().getInt("radius", 20));
    }

    private double height() {
        return Math.max(1, getConfig().getDouble("height", 8));
    }

    private static String key(Station s) {
        return s == null ? null : key(s.name());
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    // ---- sharing the screen with DayCounter ----------------------------

    private static long day() {
        return Math.floorDiv(Bukkit.getWorlds().getFirst().getFullTime(), 24000L);
    }

    /** DayCounter shows its popup when the day goes up, in the same place on screen as the station name. */
    private void checkNewDay() {
        long day = day();
        if (day > lastDay && getServer().getPluginManager().isPluginEnabled("DayCounter")) {
            int now = Bukkit.getCurrentTick();
            dayPopupUntil = now + DAY_POPUP_TICKS;
            // A name that only just came up is about to be replaced, so repeat it above the hotbar.
            rides.forEach((id, ride) -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null && ride.shown != null && now - ride.shownTick < 60) {
                    p.sendActionBar(smallText(ride.shown));
                }
            });
        }
        lastDay = day;
    }

    // ---- the popup -----------------------------------------------------

    private String subtitle() {
        return getConfig().getString("popup.subtitle", "Now arriving");
    }

    private Component smallText(Station s) {
        Component name = Component.text(s.name(), s.color());
        return subtitle().isBlank() ? name : Component.text(subtitle() + ": ", NamedTextColor.WHITE).append(name);
    }

    private void announce(Player p, Station s) {
        checkNewDay();
        chime(p);
        if (Bukkit.getCurrentTick() < dayPopupUntil) {
            p.sendActionBar(smallText(s));
            return;
        }
        Component name = Component.text(s.name(), s.color());
        Component small = Component.text(subtitle(), NamedTextColor.WHITE);
        boolean big = s.name().length() <= MAX_BIG_NAME;
        p.showTitle(Title.title(big ? name : Component.empty(), big ? small : name, Title.Times.times(
                ticks("popup.fade-in-ticks", 8), ticks("popup.stay-ticks", 50), ticks("popup.fade-out-ticks", 20))));
    }

    private Duration ticks(String path, int fallback) {
        return Duration.ofMillis(Math.max(0, getConfig().getInt(path, fallback)) * 50L);
    }

    private void chime(Player p) {
        float volume = (float) getConfig().getDouble("sound.volume", 0.6);
        if (volume <= 0) {
            return;
        }
        String sound = getConfig().getString("sound.key", "minecraft:block.note_block.bell");
        if (!Key.parseable(sound)) {
            return;
        }
        play(p, sound, volume, 1.19f);
        getServer().getScheduler().runTaskLater(this, () -> play(p, sound, volume, 0.94f), 9L);
    }

    private static void play(Player p, String sound, float volume, float pitch) {
        p.playSound(Sound.sound(Key.key(sound), Sound.Source.MASTER, volume, pitch), Sound.Emitter.self());
    }

    // ---- stations.yml --------------------------------------------------

    private Path file() {
        return new File(getDataFolder(), "stations.yml").toPath();
    }

    private void load() {
        stations.clear();
        stationsUnreadable = false;
        if (!Files.exists(file())) {
            return;
        }
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.load(file().toFile());
        } catch (IOException | InvalidConfigurationException e) {
            // Saving now would wipe the file, so refuse changes until it is fixed.
            stationsUnreadable = true;
            getLogger().log(Level.SEVERE, "Can't read stations.yml. Fix it, then type: station reload", e);
            return;
        }
        for (Map<?, ?> m : yml.getMapList("stations")) {
            try {
                TextColor color = m.get("color") == null ? null : color(m.get("color").toString());
                Station s = new Station(m.get("name").toString(), NamespacedKey.fromString(m.get("world").toString()),
                        number(m.get("x")), number(m.get("y")), number(m.get("z")),
                        color == null ? DEFAULT_COLOR : color,
                        m.get("radius") == null ? 0 : (int) number(m.get("radius")));
                if (s.world() == null) {
                    throw new IllegalArgumentException("bad world");
                }
                stations.put(key(s), s);
            } catch (RuntimeException e) {
                stationsUnreadable = true;
                getLogger().severe("Bad entry in stations.yml: " + m + ". Fix it, then type: station reload");
            }
        }
    }

    private static double number(Object o) {
        return Double.parseDouble(String.valueOf(o));
    }

    private boolean save() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Station s : stations.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", s.name());
            m.put("world", s.world().toString());
            m.put("x", s.x());
            m.put("y", s.y());
            m.put("z", s.z());
            m.put("color", s.color().toString());
            if (s.radius() > 0) {
                m.put("radius", s.radius());
            }
            list.add(m);
        }
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("stations", list);
        try {
            Path tmp = file().resolveSibling("stations.yml.tmp");
            Files.createDirectories(tmp.getParent());
            Files.writeString(tmp, yml.saveToString());
            Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Can't save stations.yml", e);
            return false;
        }
    }

    private static TextColor color(String s) {
        TextColor named = NamedTextColor.NAMES.value(s.toLowerCase(Locale.ROOT));
        return named != null ? named : TextColor.fromHexString(s);
    }

    // ---- command -------------------------------------------------------

    private static final List<String> ADMIN = List.of("add", "addat", "remove", "rename", "color", "radius", "test", "reload");

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list") || !sender.hasPermission("railwaystations.admin")) {
            list(sender);
            return true;
        }
        if (sub.equals("reload")) {
            reloadConfig();
            load();
            say(sender, stationsUnreadable ? "stations.yml has a mistake in it. See the console."
                    : "Reloaded. " + stations.size() + " station(s).");
            return true;
        }
        if (stationsUnreadable && !sub.equals("test")) {
            say(sender, "stations.yml has a mistake in it, so nothing was changed. See the console.");
            return true;
        }
        switch (sub) {
            case "add" -> {
                if (!(sender instanceof Player p)) {
                    say(sender, "From the console use: station addat nether <x> <y> <z> <name>");
                } else {
                    // The cart if they are in one, because a rider sits a little higher than the track.
                    add(sender, p.getVehicle() instanceof Minecart c ? c.getLocation() : p.getLocation(), rest(args, 1));
                }
            }
            case "addat" -> addAt(sender, args);
            case "remove" -> {
                Station s = find(sender, rest(args, 1));
                if (s != null) {
                    stations.remove(key(s));
                    saved(sender, "Removed " + s.name() + ".");
                }
            }
            case "rename" -> rename(sender, rest(args, 1));
            case "color" -> {
                TextColor c = args.length < 3 ? null : color(args[1]);
                if (c == null) {
                    say(sender, "Use: /station color <color> <name>, for example /station color aqua Spawn");
                    return true;
                }
                Station s = find(sender, rest(args, 2));
                if (s != null) {
                    put(s.withColor(c));
                    saved(sender, "Changed the color of " + s.name() + ".");
                }
            }
            case "radius" -> {
                int r = args.length < 3 || !args[1].matches("\\d{1,3}") ? 0 : Integer.parseInt(args[1]);
                if (r < 3 || r > 200) {
                    say(sender, "Use: /station radius <3 to 200> <name>");
                    return true;
                }
                Station s = find(sender, rest(args, 2));
                if (s != null) {
                    put(s.withRadius(r));
                    saved(sender, s.name() + " now shows from " + r + " blocks away.");
                }
            }
            case "test" -> {
                Station s = find(sender, rest(args, 1));
                if (s != null && sender instanceof Player p) {
                    announce(p, s);
                } else if (s != null) {
                    Bukkit.getOnlinePlayers().forEach(p -> announce(p, s));
                    say(sender, "Showed " + s.name() + " to everyone online.");
                }
            }
            default -> say(sender, "Use /station with: list, " + String.join(", ", ADMIN));
        }
        return true;
    }

    private void add(CommandSender sender, Location at, String name) {
        if (!nameOk(sender, name)) {
            return;
        }
        Station s = new Station(name, at.getWorld().getKey(), round(at.getX()), round(at.getY()), round(at.getZ()), DEFAULT_COLOR, 0);
        put(s);
        // Whoever is sitting here already knows, so don't announce it to them as an arrival.
        rides.forEach((id, ride) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getVehicle() != null) {
                Station here = nearest(p.getVehicle().getLocation());
                if (here == s) {
                    ride.at = key(s);
                }
            }
        });
        if (saved(sender, "Added " + name + " at " + where(s) + ".") && sender instanceof Player p) {
            announce(p, s);
        }
    }

    /** The world can be left out in game, where it is the one the player is in. */
    private void addAt(CommandSender sender, String[] args) {
        NamespacedKey world = args.length < 2 ? null : WORLDS.get(args[1].toLowerCase(Locale.ROOT));
        int first = world == null ? 1 : 2;
        if (world == null && sender instanceof Player p) {
            world = p.getWorld().getKey();
        }
        if (world == null || Bukkit.getWorld(world) == null || args.length < first + 4
                || !Stream.of(args).skip(first).limit(3).allMatch(a -> a.matches("-?\\d{1,8}(\\.\\d{1,6})?"))) {
            say(sender, sender instanceof Player ? "Use: /station addat <x> <y> <z> <name>"
                    : "Use: station addat <nether|overworld|end> <x> <y> <z> <name>");
            return;
        }
        add(sender, new Location(Bukkit.getWorld(world), number(args[first]), number(args[first + 1]), number(args[first + 2])),
                rest(args, first + 3));
    }

    private void rename(CommandSender sender, String name) {
        Station s = sender instanceof Player p ? nearest(p.getLocation()) : null;
        if (s == null) {
            say(sender, "Stand at the station, then type: /station rename <new name>");
            return;
        }
        boolean sameName = key(name).equals(key(s));
        if (!sameName && !nameOk(sender, name)) {
            return;
        }
        stations.remove(key(s));
        put(s.withName(name));
        rides.values().stream().filter(r -> key(s).equals(r.at)).forEach(r -> r.at = key(name));
        saved(sender, "Renamed " + s.name() + " to " + name + ".");
    }

    private boolean nameOk(CommandSender sender, String name) {
        if (name.isEmpty() || name.length() > MAX_NAME) {
            say(sender, "Give the station a name of up to " + MAX_NAME + " letters, for example: /station add Spawn");
        } else if (stations.containsKey(key(name))) {
            say(sender, "There is already a station called " + stations.get(key(name)).name() + ".");
        } else {
            return true;
        }
        return false;
    }

    private void put(Station s) {
        stations.put(key(s), s);
    }

    private Station find(CommandSender sender, String name) {
        Station s = stations.get(key(name));
        if (s == null) {
            say(sender, name.isEmpty() ? "Which station? Type /station to see them." : "There is no station called " + name + ". Type /station to see them.");
        }
        return s;
    }

    private void list(CommandSender sender) {
        if (stations.isEmpty()) {
            say(sender, sender.hasPermission("railwaystations.admin")
                    ? "No stations yet. Stand on the platform and type: /station add <name>" : "No stations yet.");
            return;
        }
        say(sender, "Railway stations:");
        for (Station s : stations.values()) {
            sender.sendMessage(Component.text(s.name(), s.color())
                    .append(Component.text("  " + where(s) + (s.radius() > 0 ? ", radius " + s.radius() : ""), NamedTextColor.GRAY)));
        }
    }

    private static String where(Station s) {
        return String.format(Locale.ROOT, "%d %d %d in %s", (int) Math.floor(s.x()), (int) Math.floor(s.y()), (int) Math.floor(s.z()),
                WORLDS.entrySet().stream().filter(e -> e.getValue().equals(s.world())).map(e -> "the " + e.getKey())
                        .findFirst().orElse(s.world().toString()));
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static String rest(String[] args, int from) {
        return String.join(" ", Arrays.copyOfRange(args, Math.min(from, args.length), args.length)).trim();
    }

    private boolean saved(CommandSender sender, String message) {
        boolean ok = save();
        say(sender, ok ? message : "That works for now, but it could not be saved and will be lost on a restart. See the console.");
        return ok;
    }

    private static void say(CommandSender to, String message) {
        to.sendMessage(Component.text(message));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("railwaystations.admin")) {
            return List.of();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        Stream<String> options = Stream.empty();
        if (args.length == 1) {
            options = Stream.concat(Stream.of("list"), ADMIN.stream());
        } else if (args.length == 2 && sub.equals("color")) {
            options = NamedTextColor.NAMES.keys().stream();
        } else if (sub.equals("addat")) {
            // Offer the player's own position, one number at a time.
            int first = args.length > 2 && WORLDS.containsKey(args[1].toLowerCase(Locale.ROOT)) ? 2 : 1;
            int axis = args.length - 1 - first;
            if (sender instanceof Player p && axis >= 0 && axis < 3) {
                Location l = p.getLocation();
                options = Stream.of(String.valueOf(axis == 0 ? l.getBlockX() : axis == 1 ? l.getBlockY() : l.getBlockZ()));
            }
            if (args.length == 2) {
                options = Stream.concat(options, WORLDS.keySet().stream());
            }
        } else {
            int from = sub.equals("remove") || sub.equals("test") ? 1 : sub.equals("color") || sub.equals("radius") ? 2 : 99;
            if (args.length > from) {
                // Minecraft completes one word at a time, so offer only what is left of a longer name.
                String typed = key(String.join(" ", Arrays.copyOfRange(args, from, args.length)));
                int done = typed.lastIndexOf(' ') + 1;
                return stations.values().stream().map(Station::name)
                        .filter(n -> key(n).startsWith(typed)).map(n -> n.substring(done)).toList();
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(o -> o.startsWith(typed)).sorted().toList();
    }
}
