package net.thewetty.bedrockmodels;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Shows the models that other plugins build from displays, which Bedrock does not have, to Bedrock players. */
public final class BedrockModelsPlugin extends JavaPlugin implements Listener {
    private static final long DAY = 24000L;
    private static final NamespacedKey DAY_HIDDEN = new NamespacedKey("daycounter", "hidden");
    /** The models that can be any block or item. */
    static final Set<String> ANY = Set.of("block", "glass", "item");

    /** A display with no model of its own, shown as the one block or item it is. */
    private static final class Piece {
        final Display source;
        String model;
        Stand stand;

        Piece(Display source) {
            this.source = source;
        }
    }

    /** A model that follows one entity. */
    private static final class Follower {
        final Entity source;
        final String model;
        /** Everything it is made of, for the ones that move. */
        final List<BlockDisplay> parts;
        Stand stand;

        Follower(Entity source, String model, List<BlockDisplay> parts) {
            this.source = source;
            this.model = model;
            this.parts = parts;
        }
    }

    private static final class Worn {
        UUID display;
        /** What the display is, and the model that stands for it. */
        String looksLike;
        String model;
        Stand stand;
        float swim;
        int glideTicks;
        float spread;
        float flight;
        Location last;
        boolean hiddenFromSelf;
    }

    private static final class Boss {
        final Entity entity;
        Stand body;
        Stand shield;
        String model;
        int parts;

        Boss(Entity entity) {
            this.entity = entity;
        }
    }

    private GeyserLink geyser;
    private Looks looks;
    private List<String> models = List.of();
    private final List<Entity> fresh = new ArrayList<>();
    private final List<Follower> followers = new ArrayList<>();
    private final Map<UUID, Piece> pieces = new java.util.LinkedHashMap<>();
    private final Map<String, Integer> pictures = new HashMap<>();
    private final List<Boss> bosses = new ArrayList<>();
    private final Map<UUID, Worn> worn = new HashMap<>();
    private final Map<UUID, Worn> wornWings = new HashMap<>();
    private final List<Stand> samples = new ArrayList<>();
    private final Map<UUID, String> days = new HashMap<>();
    private final Set<UUID> seen = new java.util.HashSet<>();
    private final Set<String> missing = new TreeSet<>();
    private List<Player> viewers = List.of();
    private List<UUID> viewerIds = List.of();
    private int tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try (InputStream in = getResource("models.txt")) {
            models = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).toList();
            try (InputStream list = getResource("pictures.txt")) {
                new String(list.readAllBytes(), StandardCharsets.UTF_8).lines().map(l -> l.split(" ")).forEach(l -> pictures.put(l[0] + " " + l[1], Integer.parseInt(l[2])));
            }
            try (InputStream list = getResource("looks.txt")) {
                looks = new Looks(new String(list.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
            }
            geyser = new GeyserLink(this, models, looks);
            geyser.register();
        } catch (IOException | LinkageError | RuntimeException ex) {
            getLogger().log(Level.SEVERE, "This version of Geyser can't show custom models. Turning off; nothing else is affected.", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        for (World w : Bukkit.getWorlds()) {
            fresh.addAll(w.getEntities());
        }
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override
    public void onDisable() {
        removeStands();
    }

    private void removeStands() {
        followers.forEach(f -> f.stand = drop(f.stand));
        pieces.values().forEach(p -> p.stand = drop(p.stand));
        bosses.forEach(b -> {
            b.body = drop(b.body);
            b.shield = drop(b.shield);
        });
        worn.values().forEach(w -> drop(w.stand));
        worn.clear();
        wornWings.values().forEach(w -> drop(w.stand));
        wornWings.clear();
        samples.forEach(this::drop);
        samples.clear();
    }

    private Stand drop(Stand s) {
        if (s != null) {
            s.remove();
        }
        return null;
    }

    // ---- every tick ---------------------------------------------------------

    private void tick() {
        tick++;
        sort();
        followers.removeIf(f -> {
            if (!f.source.isValid()) {
                drop(f.stand);
                return true;
            }
            return false;
        });
        pieces.values().removeIf(p -> {
            if (!p.source.isValid()) {
                drop(p.stand);
                return true;
            }
            return false;
        });
        bosses.removeIf(b -> {
            if (!b.entity.isValid()) {
                drop(b.body);
                drop(b.shield);
                return true;
            }
            return false;
        });
        if (!geyser.ready()) {
            return;
        }
        findViewers();
        if (viewers.isEmpty()) {
            removeStands();
            return;
        }
        for (Follower f : followers) {
            f.stand = follow(f.stand, f.model, f.source.getLocation(), null, looks.pose(f.model, f.parts));
        }
        bosses.forEach(this::follow);
        pieces.values().forEach(this::follow);
        if (getConfig().getBoolean("cosmetics", true)) {
            Bukkit.getOnlinePlayers().forEach(this::dress);
        }
        stands().forEach(s -> s.settle(viewerIds));
        if (tick % 10 == 0 && getConfig().getBoolean("day-counter", true)) {
            tellDay();
        }
    }

    private void findViewers() {
        List<Player> now = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (GeyserLink.isBedrock(p.getUniqueId())) {
                now.add(p);
                if (seen.add(p.getUniqueId())) {
                    stands().forEach(s -> s.show(this, p));
                }
            }
        }
        viewers = now;
        viewerIds = now.stream().map(Player::getUniqueId).toList();
    }

    private List<Stand> stands() {
        List<Stand> all = new ArrayList<>(samples);
        followers.forEach(f -> all.add(f.stand));
        pieces.values().forEach(p -> all.add(p.stand));
        bosses.forEach(b -> {
            all.add(b.body);
            all.add(b.shield);
        });
        worn.values().forEach(w -> all.add(w.stand));
        wornWings.values().forEach(w -> all.add(w.stand));
        all.removeIf(java.util.Objects::isNull);
        return all;
    }

    private Stand follow(Stand s, String model, Location at, Part part, float[] bend) {
        if (s != null && (!s.usable() || !s.model.equals(model))) {
            s = drop(s);
        }
        if (s == null) {
            return new Stand(this, geyser, model, at, null, viewers, part, bend);
        }
        s.moveTo(at, viewerIds);
        if (bend != null) {
            geyser.bend(s.id(), bend, viewerIds);
        }
        return s;
    }

    private void follow(Boss b) {
        BlockDisplay shield = null;
        List<BlockDisplay> parts = new ArrayList<>();
        for (Entity e : b.entity.getPassengers()) {
            if (e instanceof BlockDisplay d) {
                if (d.getBlock().getMaterial() == Material.PURPLE_STAINED_GLASS) {
                    shield = d;
                } else {
                    parts.add(d);
                }
            }
        }
        if (parts.size() != b.parts) {
            b.parts = parts.size();
            b.model = looks.find("boss", parts);
            parts.forEach(p -> {
                if (b.model == null) {
                    piece(p);
                } else {
                    forget(p);
                }
            });
        }
        Location at = b.entity.getLocation();
        if (!parts.isEmpty()) {
            at.setYaw(parts.getFirst().getYaw());
        }
        b.body = b.model != null ? follow(b.body, b.model, at, null, looks.pose(b.model, parts)) : drop(b.body);
        String around = shield == null ? null : looks.shield(shield);
        b.shield = around != null ? follow(b.shield, around, at, null, null) : drop(b.shield);
        if (shield != null) {
            if (around == null) {
                piece(shield);
            } else {
                forget(shield);
            }
        }
    }

    private void piece(Display d) {
        if (getConfig().getBoolean("other-displays", true) && !pieces.containsKey(d.getUniqueId())
                && pieces.size() < getConfig().getInt("other-displays-limit", 200)) {
            pieces.put(d.getUniqueId(), new Piece(d));
        }
    }

    private void forget(Display d) {
        Piece p = pieces.remove(d.getUniqueId());
        if (p != null) {
            drop(p.stand);
        }
    }

    private void follow(Piece p) {
        Part part = Part.of(p.source, pictures);
        if (part == null || !part.model().equals(p.model)) {
            p.stand = drop(p.stand);
            p.model = part == null ? null : part.model();
        }
        if (part == null) {
            return;
        }
        Location at = p.source.getLocation();
        if (part.face()) {
            at.setYaw(0);
        }
        p.stand = follow(p.stand, p.model, at, part, null);
        geyser.part(p.stand.id(), part, viewerIds);
    }

    // ---- finding what to show -------------------------------------------------

    @EventHandler
    public void onAdd(EntityAddToWorldEvent e) {
        if (e.getEntity() instanceof Display || e.getEntity().getScoreboardTags().contains(Finder.BOSS)) {
            fresh.add(e.getEntity());
        }
    }

    /** Geyser has no block or item displays. It writes a long complaint in the log for every one it gets, so they stay out of its way. */
    @EventHandler
    public void onTrack(PlayerTrackEntityEvent e) {
        if ((e.getEntity() instanceof BlockDisplay || e.getEntity() instanceof ItemDisplay) && GeyserLink.isBedrock(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    /** Looks at what appeared last tick, once the plugin that made it has finished with it. */
    private void sort() {
        if (fresh.isEmpty()) {
            return;
        }
        List<BlockDisplay> group = new ArrayList<>();
        for (Entity e : fresh) {
            if (!e.isValid() || Stand.isStand(e)) {
                continue;
            }
            Set<String> tags = e.getScoreboardTags();
            if (tags.contains(Finder.BOSS)) {
                if (getConfig().getBoolean("bosses", true) && bosses.stream().noneMatch(b -> b.entity.equals(e))) {
                    bosses.add(new Boss(e));
                }
            } else if (e instanceof BlockDisplay d && (tags.contains(Finder.COMPANION) || tags.contains(Finder.HELPER))) {
                // The parts of one companion or helper appear together, in one place.
                if (!group.isEmpty() && !d.getLocation().equals(group.getFirst().getLocation())) {
                    companion(group);
                    group.clear();
                }
                group.add(d);
            } else if (e instanceof Display d) {
                String model = Finder.single(d);
                if (model != null && !models.contains(model)) {
                    model = null;
                }
                if (model == null) {
                    // A boss sorts out what it wears by itself.
                    boolean worn = d.getVehicle() != null && d.getVehicle().getScoreboardTags().contains(Finder.BOSS);
                    if (!worn && Part.of(d, pictures) != null) {
                        piece(d);
                    }
                } else if (getConfig().getBoolean(model.startsWith("thrown_") ? "bosses" : "trophies", true)) {
                    track(d, model, List.of());
                }
            }
        }
        companion(group);
        fresh.clear();
    }

    private void companion(List<BlockDisplay> parts) {
        if (!parts.isEmpty() && getConfig().getBoolean("bosses", true)) {
            String model = looks.find(parts.getFirst().getScoreboardTags().contains(Finder.HELPER) ? "helper" : "mini", parts);
            if (model != null && models.contains(model)) {
                track(parts.getFirst(), model, List.copyOf(parts));
            } else {
                parts.forEach(this::piece);
            }
        }
    }

    private void track(Entity source, String model, List<BlockDisplay> parts) {
        if (has(model) && followers.stream().noneMatch(f -> f.source.equals(source))) {
            followers.add(new Follower(source, model, parts));
        }
    }

    private boolean has(String model) {
        if (model != null && !models.contains(model) && missing.add(model)) {
            getLogger().info("There is no Bedrock version of '" + model + "' yet, so Bedrock players won't see it.");
        }
        return model != null && models.contains(model);
    }

    // ---- wings and backpacks ----------------------------------------------------

    /** A player can wear a backpack and a pair of wings at the same time. */
    private void dress(Player p) {
        Worn pack = worn.get(p.getUniqueId());
        Worn wings = wornWings.get(p.getUniqueId());
        ItemDisplay packNow = null;
        ItemDisplay wingsNow = null;
        String packModel = null;
        String wingsModel = null;
        for (Entity e : p.getPassengers()) {
            if (!(e instanceof ItemDisplay d) || packNow != null && wingsNow != null) {
                continue;
            }
            // Reading an item takes time, so what is already known is not read again.
            String model = pack != null && d.getUniqueId().equals(pack.display) ? pack.looksLike
                    : wings != null && d.getUniqueId().equals(wings.display) ? wings.looksLike : Finder.cosmetic(d);
            if (model == null) {
                continue;
            }
            if (Finder.isWings(model)) {
                if (wingsNow == null) {
                    wingsNow = d;
                    wingsModel = model;
                }
            } else if (packNow == null) {
                packNow = d;
                packModel = model;
            }
        }
        wear(p, worn, packNow, packModel, packModel);
        wear(p, wornWings, wingsNow, wingsModel, wingsModel != null && wingsModel.startsWith(Finder.RARE) && packNow != null ? wingsModel + "_wide" : wingsModel);
    }

    private void wear(Player p, Map<UUID, Worn> all, ItemDisplay display, String looksLike, String model) {
        Worn w = all.get(p.getUniqueId());
        if (w != null && (display == null || !display.getUniqueId().equals(w.display) || !model.equals(w.model) || w.stand != null && !w.stand.usable())) {
            drop(w.stand);
            all.remove(p.getUniqueId());
            w = null;
        }
        if (display == null) {
            return;
        }
        if (w == null) {
            w = new Worn();
            w.display = display.getUniqueId();
            w.looksLike = looksLike;
            w.model = model;
            all.put(p.getUniqueId(), w);
            if (has(model)) {
                Location at = p.getLocation();
                at.setYaw(display.getYaw());
                w.stand = new Stand(this, geyser, model, at, p, viewers, null, null);
            }
        }
        if (w.stand != null) {
            w.stand.turn(display.getYaw(), viewerIds);
            geyser.pose(w.stand.id(), pose(p, w), viewerIds);
            // In first person a gliding player's back is right in front of the camera.
            if (p.isGliding() != w.hiddenFromSelf && viewerIds.contains(p.getUniqueId())) {
                w.hiddenFromSelf = p.isGliding();
                if (w.hiddenFromSelf) {
                    w.stand.hide(this, p);
                } else {
                    w.stand.show(this, p);
                }
            }
        }
    }

    /** The same rules as DragonWings uses for its own animation. */
    private static GeyserLink.Pose pose(Player p, Worn w) {
        boolean swimming = p.getPose() == Pose.SWIMMING;
        w.swim = Math.clamp(w.swim + (swimming ? 0.09f : -0.09f), 0f, 1f);
        boolean spinning = p.isRiptiding();
        float amount = spinning ? 1f : w.swim;
        float lie = amount * (spinning || p.isInWater() ? -90f - p.getPitch() : -90f);
        boolean gliding = p.isGliding();
        w.glideTicks = gliding ? w.glideTicks + 1 : 0;
        if (gliding) {
            lie = Math.min(1f, w.glideTicks * w.glideTicks / 100f) * (-90f - p.getPitch());
        }
        Location now = p.getLocation();
        float open = 0;
        if (gliding) {
            // The game folds the elytra in a steep dive.
            var move = w.last == null || w.last.getWorld() != now.getWorld() ? now.toVector().zero() : now.toVector().subtract(w.last.toVector());
            double speed = move.length();
            open = move.getY() >= 0 || speed < 0.003 ? 1f : (float) (1 - Math.pow(-move.getY() / speed, 1.5));
        }
        w.last = now;
        w.spread += (open - w.spread) * 0.3f;
        w.flight += ((gliding ? 1f : 0f) - w.flight) * 0.3f;
        var chest = p.getInventory().getChestplate();
        boolean elytra = chest != null && chest.getType() == Material.ELYTRA;
        return new GeyserLink.Pose(p.isSprinting() || !((Entity) p).isOnGround(), p.getPose() == Pose.SNEAKING,
                !gliding && amount > 0 && swimming, Math.round(lie * 2) / 2f, elytra, Math.round(w.spread * 20) / 20f, Math.round(w.flight * 20) / 20f);
    }

    private void undress(Player p) {
        for (Map<UUID, Worn> all : List.of(worn, wornWings)) {
            Worn w = all.remove(p.getUniqueId());
            if (w != null) {
                drop(w.stand);
            }
        }
    }

    /** Something riding a player can block a teleport. DragonWings takes its own things off at the same moment. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent e) {
        undress(e.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        undress(e.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        undress(e.getPlayer());
        seen.remove(e.getPlayer().getUniqueId());
        days.remove(e.getPlayer().getUniqueId());
    }

    // ---- the day --------------------------------------------------------------------

    private void tellDay() {
        Plugin counter = getServer().getPluginManager().getPlugin("DayCounter");
        if (counter == null || !counter.isEnabled()) {
            return;
        }
        long full = Bukkit.getWorlds().getFirst().getFullTime();
        long time = Math.floorMod(full, DAY);
        // The same colours and the same idea of night as DayCounter.
        String text = (time >= 12542 && time < 23460 ? "§b" : "§e") + "Day "
                + String.format(Locale.US, "%,d", Math.floorDiv(full, DAY) + counter.getConfig().getLong("day-offset"));
        for (Player p : viewers) {
            boolean hide = !counter.getConfig().getBoolean("counter.enabled", true)
                    || p.getPersistentDataContainer().has(DAY_HIDDEN, PersistentDataType.BYTE);
            String mine = hide ? "" : text;
            // Again every few seconds, in case the game rebuilt its screen.
            if (!mine.equals(days.put(p.getUniqueId(), mine)) || tick % 100 == 0) {
                geyser.day(p.getUniqueId(), mine);
            }
        }
    }

    // ---- admin ------------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> sender.sendMessage((geyser.ready() ? "Ready with " + models.size() + " models." : "Not ready: Geyser has not loaded the models.")
                    + " Bedrock players online: " + viewers.size() + ". Models showing now: " + stands().size() + ".");
            case "test" -> {
                Player p = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player s ? s : null;
                if (args.length < 2 || p == null || !args[1].equals("all") && (!models.contains(args[1]) || ANY.contains(args[1]))) {
                    sender.sendMessage("Use /bedrockmodels test all, or test with one of: " + String.join(", ", models) + ". From the console, add a player's name.");
                } else if (viewers.isEmpty()) {
                    sender.sendMessage("Only Bedrock players can see these, and none are online.");
                } else {
                    show(p, args[1].equals("all") ? models.stream().filter(m -> !ANY.contains(m)).toList() : List.of(args[1]));
                    sender.sendMessage("Showing it in front of " + p.getName() + " for Bedrock players. /bedrockmodels clear takes it away.");
                }
            }
            case "clear" -> {
                samples.forEach(this::drop);
                samples.clear();
                sender.sendMessage("Cleared.");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Lines models up in front of a player, facing them. */
    private void show(Player p, List<String> names) {
        Location base = p.getLocation();
        base.setPitch(0);
        base.setYaw(Math.round(base.getYaw() / 90f) * 90f);
        var ahead = base.getDirection();
        var right = ahead.clone().rotateAroundY(-Math.PI / 2);
        Iterator<String> it = names.iterator();
        for (int i = 0; it.hasNext(); i++) {
            int across = names.size() == 1 ? 0 : i % 7 - 3;
            Location at = base.clone().add(ahead.clone().multiply(5 + i / 7 * 9)).add(right.clone().multiply(across * 8));
            at.setYaw(Location.normalizeYaw(base.getYaw() + 180));
            samples.add(new Stand(this, geyser, it.next(), at, null, viewers, null, null));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = args.length == 1 ? List.of("status", "test", "clear") : args.length == 2 && args[0].equals("test") ? models : List.of();
        return options.stream().filter(o -> o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }
}
