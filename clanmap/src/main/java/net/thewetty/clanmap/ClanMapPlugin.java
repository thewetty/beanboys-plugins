package net.thewetty.clanmap;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;

public final class ClanMapPlugin extends JavaPlugin implements Listener, PluginMessageListener {

    private static final String[] ARROWS = {"⬆", "⬈", "➡", "⬊", "⬇", "⬋", "⬅", "⬉"};

    /** What one player's client knows and asked for. */
    private static final class View {
        /** Channel to the map mod's network version, once it has answered. */
        final Map<String, Integer> mods = new HashMap<>();
        final Map<UUID, Location> sent = new HashMap<>();
        UUID marker;
        /** "boss", a player's UUID, or null. */
        Object finding;
    }

    private final Map<UUID, View> views = new HashMap<>();
    private final Map<UUID, Object> clans = new HashMap<>();
    private final Others others = new Others(this);
    private final Marker marker = new Marker(this);
    private NamespacedKey hidden;
    private Others.Boss boss;
    private String told;
    private int mapId;
    private int beat;
    private BukkitTask task;

    @Override
    public void onEnable() {
        hidden = new NamespacedKey(this, "hidden");
        saveDefaultConfig();
        mapId = getConfig().getInt("map-id");
        if (mapId == 0) {
            mapId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
            getConfig().set("map-id", mapId);
            saveConfig();
        }
        for (String c : Xaero.CHANNELS) {
            getServer().getMessenger().registerOutgoingPluginChannel(this, c);
            getServer().getMessenger().registerIncomingPluginChannel(this, c, this);
        }
        getServer().getPluginManager().registerEvents(this, this);
        load();
        for (Player p : Bukkit.getOnlinePlayers()) {
            views.put(p.getUniqueId(), new View());
            locatorBar(p);
            greet(p);
        }
    }

    private void load() {
        if (task != null) {
            task.cancel();
        }
        int ticks = Math.clamp(getConfig().getInt("update-ticks", 10), 2, 100);
        task = Bukkit.getScheduler().runTaskTimer(this, this::update, ticks, ticks);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            View v = views.get(p.getUniqueId());
            if (v != null) {
                show(p, v, Map.of(), null);
            }
            transmit(p, false);
        }
    }

    // ---- map mods --------------------------------------------------------

    @EventHandler
    public void onChannel(PlayerRegisterChannelEvent e) {
        for (String c : Xaero.CHANNELS) {
            if (c.equals(e.getChannel())) {
                Bukkit.getScheduler().runTask(this, () -> greet(e.getPlayer()));
            }
        }
    }

    /** Harmless to repeat. */
    private void greet(Player p) {
        if (!p.isOnline()) {
            return;
        }
        send(p, Xaero.hello());
        world(p);
    }

    private void world(Player p) {
        send(p, Xaero.world(mapId));
        send(p, Xaero.rules(getConfig().getBoolean("cave-map"), getConfig().getBoolean("nether-cave-map"),
                getConfig().getBoolean("entity-radar")));
    }

    private void send(Player p, byte[] message) {
        for (String c : Xaero.CHANNELS) {
            if (p.getListeningPluginChannels().contains(c)) {
                p.sendPluginMessage(this, c, message);
            }
        }
    }

    @Override
    public void onPluginMessageReceived(String channel, Player p, byte[] m) {
        View v = views.get(p.getUniqueId());
        if (v != null && m.length == 5 && m[0] == 1) {
            v.mods.put(channel, ByteBuffer.wrap(m, 1, 4).getInt());
            v.sent.clear();
        }
    }

    /** The mods forget the world's name and rules whenever the client makes a new world. */
    private void newWorld(Player p) {
        world(p);
        View v = views.get(p.getUniqueId());
        if (v != null) {
            v.sent.clear();
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline()) {
                world(p);
            }
        }, 20);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        newWorld(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerPostRespawnEvent e) {
        newWorld(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        views.put(p.getUniqueId(), new View());
        locatorBar(p);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            greet(p);
            if (boss != null && p.isOnline()) {
                hint(p);
            }
        }, 40);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        views.remove(e.getPlayer().getUniqueId());
        clans.remove(e.getPlayer().getUniqueId());
    }

    // ---- positions -------------------------------------------------------

    private void update() {
        if (beat++ % 4 == 0) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                clans.put(p.getUniqueId(), others.clanOf(p.getUniqueId()));
            }
        }
        boss = others.boss();
        if (boss != null && !boss.id().equals(told)) {
            told = boss.id();
            Bukkit.getOnlinePlayers().forEach(this::hint);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            View v = views.get(p.getUniqueId());
            if (v == null) {
                continue;
            }
            if (!v.mods.isEmpty()) {
                Map<UUID, Location> now = new HashMap<>();
                for (Player mate : mates(p)) {
                    now.put(mate.getUniqueId(), mate.getLocation());
                }
                show(p, v, now, boss);
            }
            if (v.finding != null) {
                point(p, v);
            }
        }
    }

    private void show(Player p, View v, Map<UUID, Location> now, Others.Boss b) {
        UUID id = b == null ? null : UUID.nameUUIDFromBytes(("clanmap:" + b.id()).getBytes(StandardCharsets.UTF_8));
        if (v.marker != null && !v.marker.equals(id)) {
            drop(p, v, v.marker);
            marker.hide(p, v.marker);
            v.marker = null;
        }
        if (id != null) {
            if (v.marker == null && marker.show(p, id, b.name())) {
                v.marker = id;
            }
            if (v.marker != null) {
                now.put(id, b.at());
            }
        }
        for (UUID gone : new ArrayList<>(v.sent.keySet())) {
            if (!now.containsKey(gone)) {
                drop(p, v, gone);
            }
        }
        now.forEach((who, at) -> {
            Location last = v.sent.get(who);
            if (last != null && Objects.equals(last.getWorld(), at.getWorld()) && last.distanceSquared(at) < 0.25) {
                return;
            }
            v.sent.put(who, at);
            v.mods.forEach((channel, version) -> p.sendPluginMessage(this, channel, Xaero.position(version, who, at)));
        });
    }

    private void drop(Player p, View v, UUID who) {
        v.sent.remove(who);
        v.mods.forEach((channel, version) -> p.sendPluginMessage(this, channel, Xaero.remove(version, who)));
    }

    /** Clanmates this player may see now. */
    private List<Player> mates(Player p) {
        Object clan = clans.get(p.getUniqueId());
        List<Player> found = new ArrayList<>();
        if (clan == null) {
            return found;
        }
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o != p && clan.equals(clans.get(o.getUniqueId())) && !isHidden(o)
                    && o.getGameMode() != GameMode.SPECTATOR && p.canSee(o)) {
                found.add(o);
            }
        }
        return found;
    }

    // ---- hiding ----------------------------------------------------------

    private boolean isHidden(Player p) {
        return p.getPersistentDataContainer().has(hidden, PersistentDataType.BYTE);
    }

    private void locatorBar(Player p) {
        transmit(p, isHidden(p));
    }

    /** The game's own locator bar shows everyone to everyone, so hiding has to switch that off too. */
    private void transmit(Player p, boolean hide) {
        AttributeInstance range = p.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
        if (range == null) {
            return;
        }
        range.removeModifier(hidden);
        if (hide) {
            range.addTransientModifier(new AttributeModifier(hidden, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
    }

    // ---- /find -----------------------------------------------------------

    private void hint(Player p) {
        View v = views.get(p.getUniqueId());
        boolean map = v != null && v.mods.containsKey("xaeroworldmap:main");
        p.sendMessage(Component.text(boss.name() + (map ? " is on your map. Press M to see where, or type " : ": for an arrow to the fight, type "),
                NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("/find boss", NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand("/find boss"))));
    }

    private void point(Player p, View v) {
        String name;
        Location to;
        String when = "";
        if (v.finding instanceof UUID id) {
            Player mate = Bukkit.getPlayer(id);
            if (mate == null || !mates(p).contains(mate)) {
                v.finding = null;
                p.sendActionBar(Component.text("You can't see them any more.", NamedTextColor.GRAY));
                return;
            }
            name = mate.getName();
            to = mate.getLocation();
        } else if (boss != null) {
            name = boss.name();
            to = boss.at();
            when = boss.when();
        } else {
            v.finding = null;
            p.sendActionBar(Component.text("The boss is gone.", NamedTextColor.GRAY));
            return;
        }
        p.sendActionBar(Component.text(name + " ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(where(p.getLocation(), to, when), NamedTextColor.WHITE)));
    }

    /** With a "when", he isn't there yet, and the words must say so. */
    static String where(Location from, Location to, String when) {
        String way = where(from, to);
        return when.isEmpty() ? way : way.replace("is right here", "will spawn right here").replace("is in ", "will spawn in ") + " (" + when + ")";
    }

    static String where(Location from, Location to) {
        if (!from.getWorld().equals(to.getWorld())) {
            return "is in " + place(to.getWorld());
        }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        long far = Math.round(Math.hypot(dx, dz));
        if (far < 8) {
            double up = to.getY() - from.getY();
            return "is right here" + (up > 8 ? ", above you" : up < -8 ? ", below you" : "");
        }
        double turn = Math.toDegrees(Math.atan2(-dx, dz)) - from.getYaw();
        return ARROWS[Math.floorMod(Math.round(turn / 45), 8)] + " " + far + " blocks";
    }

    private static String place(World w) {
        return switch (w.getEnvironment()) {
            case NETHER -> "the Nether";
            case THE_END -> "the End";
            default -> "the Overworld";
        };
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);
        if (what.equals("reload") && sender.hasPermission("clanmap.admin")) {
            reloadConfig();
            load();
            Bukkit.getOnlinePlayers().forEach(this::world);
            sender.sendMessage("ClanMap reloaded");
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("From the console only: find reload");
            return true;
        }
        View v = views.get(p.getUniqueId());
        if (v == null) {
            return true;
        }
        List<Player> mates = mates(p);
        switch (what) {
            case "" -> {
                if (boss != null) {
                    line(p, boss.name(), boss.at());
                }
                mates.forEach(m -> line(p, m.getName(), m.getLocation()));
                if (boss == null && mates.isEmpty()) {
                    say(p, "There is no boss now, and none of your clan is online.");
                }
                say(p, "/find boss or /find <clanmate> shows an arrow, /find off stops it. "
                        + (isHidden(p) ? "You are hidden: /find show" : "/find hide hides you."));
            }
            case "off", "stop" -> {
                v.finding = null;
                p.sendActionBar(Component.empty());
                say(p, "Arrow off.");
            }
            case "hide" -> {
                p.getPersistentDataContainer().set(hidden, PersistentDataType.BYTE, (byte) 1);
                locatorBar(p);
                say(p, "You are hidden from your clan's map and everyone's locator bar until you type /find show.");
            }
            case "show" -> {
                p.getPersistentDataContainer().remove(hidden);
                locatorBar(p);
                say(p, "Your clan can see you on the map again.");
            }
            case "boss" -> {
                if (boss == null) {
                    say(p, "There is no boss right now.");
                } else {
                    v.finding = "boss";
                    line(p, boss.name(), boss.at());
                }
            }
            default -> {
                for (Player m : mates) {
                    if (m.getName().equalsIgnoreCase(args[0])) {
                        v.finding = m.getUniqueId();
                        line(p, m.getName(), m.getLocation());
                        return true;
                    }
                }
                say(p, "You can only find the boss or a clanmate who is online and not hiding.");
            }
        }
        return true;
    }

    private static void line(Player p, String name, Location at) {
        say(p, name + ": " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + " in " + place(at.getWorld())
                + (p.getWorld().equals(at.getWorld()) ? ", " + where(p.getLocation(), at) : ""));
    }

    private static void say(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> all = new ArrayList<>();
        if (args.length == 1) {
            all.addAll(List.of("boss", "off", "hide", "show"));
            if (sender instanceof Player p) {
                mates(p).forEach(m -> all.add(m.getName()));
            }
            if (sender.hasPermission("clanmap.admin")) {
                all.add("reload");
            }
            all.removeIf(s -> !s.toLowerCase(java.util.Locale.ROOT).startsWith(args[0].toLowerCase(java.util.Locale.ROOT)));
        }
        return all;
    }
}
