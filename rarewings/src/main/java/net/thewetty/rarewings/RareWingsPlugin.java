package net.thewetty.rarewings;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class RareWingsPlugin extends JavaPlugin implements Listener {
    private static final int STEP_TICKS = 2;
    /** While a player has this, DragonWings leaves its own wings off them. Never saved. */
    private static final String ON = "rarewings_on";

    /**
     * own is for the pair that only the wearer is sent. A turn shows on their screen before the wings can follow, so
     * nothing of that pair can be seen from the wearer's own eyes.
     */
    private record Piece(ItemDisplay display, int side, boolean tip, boolean own) {}

    private static final class Wings {
        final List<Piece> pieces = new ArrayList<>();
        final Tier tier;
        double phase;
        float bodyYaw;
        float swim;
        boolean hiddenFromSelf;
        double lastX;
        double lastZ;

        Wings(Tier tier) {
            this.tier = tier;
        }
    }

    private record Trial(Tier tier, int until) {}

    private final Map<UUID, Wings> worn = new HashMap<>();
    /** Players whose game has loaded the pack. Only they are shown the wings. */
    private final Set<UUID> packLoaded = new HashSet<>();
    private final Map<UUID, Trial> trials = new HashMap<>();
    /** Where each wing tip was a tick ago. */
    private final Map<UUID, Location[]> tips = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    /** The boss's or quest's own fanfare comes first. */
    private final Map<UUID, Integer> waitUntil = new HashMap<>();
    private Progress progress;
    private UUID packId;
    private int tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        readPack();
        progress = new Progress(this);
        progress.listenForWins();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::update, 1L, 1L);
        Bukkit.getOnlinePlayers().forEach(this::sendPack);
    }

    @Override
    public void onDisable() {
        List.copyOf(worn.keySet()).forEach(this::remove);
        // The server saves players after plugins stop, so hand back normal elytras now.
        for (Player p : Bukkit.getOnlinePlayers()) {
            WingElytra.restoreAll(p);
            p.removeMetadata(ON, this);
        }
        if (progress != null) {
            progress.save();
        }
    }

    // ---- resource pack --------------------------------------------------

    private void readPack() {
        packId = UUID.nameUUIDFromBytes(("rarewings:" + getConfig().getString("resource-pack.sha1", "")).getBytes());
    }

    private void sendPack(Player player) {
        String url = getConfig().getString("resource-pack.url", "");
        String sha1 = getConfig().getString("resource-pack.sha1", "");
        if (url.isBlank() || sha1.isBlank()) {
            return;
        }
        player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(packId, URI.create(url), sha1.toLowerCase(Locale.ROOT)))
                .prompt(Component.text(getConfig().getString("resource-pack.prompt", "")))
                .required(false).replace(false).build());
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (e.getID().equals(packId) && e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            packLoaded.add(e.getPlayer().getUniqueId());
            worn.forEach((wearer, w) -> show(e.getPlayer(), w, wearer));
        }
    }

    // ---- who wears what ---------------------------------------------------

    /** What this player should be wearing now, or null. */
    private Tier tierOf(Player p) {
        Trial trial = trials.get(p.getUniqueId());
        if (trial != null) {
            if (tick < trial.until) {
                return trial.tier;
            }
            trials.remove(p.getUniqueId());
        }
        Tier tier = progress.of(p).wear;
        // Someone who has the dragon wings from the server itself keeps those. They are the same pair.
        return tier == Tier.DRAGON && hasDragonWings(p) ? null : tier;
    }

    private static boolean hasDragonWings(Player p) {
        Plugin other = Bukkit.getPluginManager().getPlugin("DragonWings");
        return other != null && other.isEnabled()
                && other.getConfig().getStringList("wearers").stream().anyMatch(p.getName()::equalsIgnoreCase);
    }

    private static boolean visible(Player p) {
        return !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.isInvisible()
                && !p.hasPotionEffect(PotionEffectType.INVISIBILITY) && p.getPose() != Pose.SLEEPING;
    }

    private void update() {
        tick++;
        progress.watchFight();
        if (tick % 20 == 0) {
            progress.watchQuest();
        }
        if (tick % 1200 == 0) {
            progress.save();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if ((tick + (id.hashCode() & 63)) % 100 == 0) {
                checkEarned(p);
            }
            Tier tier = tierOf(p);
            if (tier != null != p.hasMetadata(ON)) {
                if (tier != null) {
                    p.setMetadata(ON, new FixedMetadataValue(this, true));
                } else {
                    p.removeMetadata(ON, this);
                }
            }
            if (tier != null || tick % 20 == 0) {
                WingElytra.refresh(p, tier);
            }
            Wings wings = worn.get(id);
            boolean elytra = WingElytra.isElytra(p.getInventory().getChestplate());
            if (tier == null || elytra || !visible(p)) {
                if (wings != null) {
                    remove(id);
                }
                if (tier != null && elytra && visible(p)) {
                    trail(p, tier, null);
                } else {
                    tips.remove(id);
                }
                continue;
            }
            if (wings != null && (wings.tier != tier || !attached(p, wings))) {
                remove(id);
                wings = null;
            }
            if (wings == null) {
                wings = spawn(p, tier);
            }
            float yaw = turnBody(p, wings);
            for (Piece piece : wings.pieces) {
                piece.display().setRotation(yaw, 0f);
            }
            // A swimming body lies right in front of the wearer's camera. It is upright again when swim is back at 0.
            boolean ahead = p.getPose() == Pose.SWIMMING || wings.swim > 0 || p.isRiptiding();
            if (ahead != wings.hiddenFromSelf) {
                wings.hiddenFromSelf = ahead;
                if (ahead) {
                    wings.pieces.forEach(piece -> p.hideEntity(this, piece.display()));
                } else if (packLoaded.contains(id)) {
                    show(p, wings, id);
                }
            }
            if (tick % STEP_TICKS == 0) {
                animate(p, wings);
            }
            trail(p, tier, wings);
        }
    }

    /** Follows the body the way the game client draws it, as DragonWings does. */
    private static float turnBody(Player p, Wings wings) {
        double dx = p.getX() - wings.lastX;
        double dz = p.getZ() - wings.lastZ;
        wings.lastX = p.getX();
        wings.lastZ = p.getZ();
        float head = p.getYaw();
        if (p.isInsideVehicle()) {
            return wings.bodyYaw = p.getBodyYaw();
        }
        float target = wings.bodyYaw;
        if (dx * dx + dz * dz > 0.0025) {
            float walk = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
            // Walking backwards keeps the body facing forwards.
            target = Math.abs(wrap(head - walk)) > 95f ? walk - 180f : walk;
        }
        float yaw = wings.bodyYaw + wrap(target - wings.bodyYaw) * 0.3f;
        float off = wrap(head - yaw);
        if (Math.abs(off) > 50f) {
            yaw += off - Math.copySign(50f, off);
        }
        return wings.bodyYaw = wrap(yaw);
    }

    private static float wrap(float degrees) {
        float d = degrees % 360f;
        return d >= 180f ? d - 360f : d < -180f ? d + 360f : d;
    }

    private static boolean attached(Player p, Wings wings) {
        List<Entity> riding = p.getPassengers();
        return wings.pieces.stream().allMatch(piece -> piece.display().isValid() && riding.contains(piece.display()));
    }

    // ---- the wings themselves ----------------------------------------------

    private Wings spawn(Player p, Tier tier) {
        Wings wings = new Wings(tier);
        wings.bodyYaw = p.getYaw();
        wings.lastX = p.getX();
        wings.lastZ = p.getZ();
        worn.put(p.getUniqueId(), wings);
        // What others see goes first: other plugins take the first they find.
        for (boolean own : new boolean[] {false, true}) {
            for (int side : new int[] {1, -1}) {
                String name = (side > 0 ? "right" : "left") + (own ? "_own" : "");
                wings.pieces.add(new Piece(display(p, tier.id() + "_inner_" + name), side, false, own));
                wings.pieces.add(new Piece(display(p, tier.id() + "_tip_" + name), side, true, own));
            }
        }
        animate(p, wings);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (packLoaded.contains(viewer.getUniqueId())) {
                show(viewer, wings, p.getUniqueId());
            }
        }
        return wings;
    }

    private static ItemDisplay display(Player p, String model) {
        ItemDisplay d = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setItemStack(item(model));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBillboard(Display.Billboard.FIXED);
            e.setTeleportDuration(1);
            e.setInterpolationDuration(STEP_TICKS);
            e.setViewRange(1.5f);
            e.setRotation(p.getBodyYaw(), 0f);
        });
        p.addPassenger(d);
        return d;
    }

    private static ItemStack item(String model) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("rarewings", model));
        stack.setItemMeta(meta);
        return stack;
    }

    /** A backpack from DragonWings rides the player too. The wings then sit on either side of it. */
    private static boolean hasBackpack(Player p) {
        for (Entity e : p.getPassengers()) {
            if (e instanceof ItemDisplay d && d.getItemStack().hasItemMeta() && d.getItemStack().getItemMeta().hasItemModel()) {
                NamespacedKey key = d.getItemStack().getItemMeta().getItemModel();
                if (key.getNamespace().equals("dragonwings") && !key.getKey().startsWith("wing_")) {
                    return true;
                }
            }
        }
        return false;
    }

    private Matrix4f piece(Player p, Wings wings, int side, boolean tip, boolean own) {
        boolean moving = p.isSprinting() || !((Entity) p).isOnGround();
        boolean spinning = p.isRiptiding();
        Matrix4f lying = WingPose.lying(spinning ? 1f : wings.swim, spinning || p.isInWater(), p.getPitch(), p.getPose() == Pose.SWIMMING);
        return WingPose.piece(side, tip, wings.phase, moving ? 1.0 : 0.45, p.getPose() == Pose.SNEAKING, lying, wings.tier.scale,
                hasBackpack(p) ? 0.36f : 0.10f, own);
    }

    private void animate(Player p, Wings wings) {
        boolean moving = p.isSprinting() || !((Entity) p).isOnGround();
        double seconds = Math.max(0.4, getConfig().getDouble(moving ? "flap.moving-seconds" : "flap.idle-seconds", 2.0));
        wings.phase += 2 * Math.PI * STEP_TICKS / (20.0 * seconds);
        wings.swim = Math.clamp(wings.swim + (p.getPose() == Pose.SWIMMING ? 0.09f : -0.09f) * STEP_TICKS, 0f, 1f);
        float height = (float) p.getHeight();
        for (Piece piece : wings.pieces) {
            piece.display().setInterpolationDelay(0);
            piece.display().setTransformationMatrix(WingPose.forDisplay(piece(p, wings, piece.side(), piece.tip(), piece.own()), height));
        }
    }

    private void show(Player viewer, Wings wings, UUID wearer) {
        boolean own = viewer.getUniqueId().equals(wearer);
        if (own && wings.hiddenFromSelf) {
            return;
        }
        for (Piece piece : wings.pieces) {
            if (piece.own() == own) {
                viewer.showEntity(this, piece.display());
            }
        }
    }

    private void remove(UUID id) {
        Wings wings = worn.remove(id);
        if (wings != null) {
            wings.pieces.forEach(piece -> piece.display().remove());
        }
    }

    // ---- trails ----------------------------------------------------------------

    /** Wings is null while they glide or stand with an elytra on. */
    private void trail(Player p, Tier tier, Wings wings) {
        if (tier.bright == null || p.getPose() == Pose.SNEAKING) {
            tips.remove(p.getUniqueId());
            lastSeen.remove(p.getUniqueId());
            return;
        }
        Location feet = p.getLocation();
        Location before = lastSeen.put(p.getUniqueId(), feet);
        boolean moving = before != null && before.getWorld() == feet.getWorld() && before.distanceSquared(feet) > 0.03;
        boolean gliding = p.isGliding();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        boolean sparkle = random.nextInt(moving ? (tier == Tier.STARFALL ? 2 : 3) : 12) == 0;
        boolean ribbon = moving && (gliding || p.isSprinting() || p.isFlying()) && tier != Tier.AMETHYST;
        if (!sparkle && !ribbon) {
            tips.remove(p.getUniqueId());
            return;
        }
        List<Player> to = viewers(p);
        if (to.isEmpty()) {
            return;
        }
        Location[] now = {point(p, wings, 1, 1f, 0f), point(p, wings, -1, 1f, 0f)};
        if (ribbon) {
            Location[] old = tips.put(p.getUniqueId(), now);
            for (int i = 0; i < 2; i++) {
                Effects.ribbon(to, tier, old == null ? now[i] : old[i], now[i], gliding ? 1.3f : 0.9f);
            }
        } else {
            tips.remove(p.getUniqueId());
        }
        if (sparkle) {
            Location at = point(p, wings, random.nextBoolean() ? 1 : -1, random.nextFloat(0.1f, 0.9f), random.nextFloat(0.05f, 0.6f));
            Effects.sparkle(to, tier, at, tier == Tier.STARFALL);
            if (tier == Tier.VOID && moving) {
                Effects.portal(to, at);
            }
        }
    }

    /** A spot on the wing out in the world. With an elytra on it is a spot on the elytra. */
    private Location point(Player p, Wings wings, int side, float along, float down) {
        Location at = p.getLocation();
        Vector3f v;
        float yaw;
        if (wings != null) {
            v = WingPose.spot(piece(p, wings, side, true, false), side, along, down * 0.8f);
            yaw = wings.bodyYaw;
        } else if (p.isGliding()) {
            // The body lies along the way they look: spread out sideways, a little behind the shoulders.
            org.bukkit.util.Vector back = at.getDirection().multiply(-1);
            double turn = Math.toRadians(at.getYaw());
            double out = side * (0.3 + 0.85 * along);
            return at.add(back.multiply(0.3 + 0.9 * down + 0.5 * along)).add(-Math.cos(turn) * out, 0.35, -Math.sin(turn) * out);
        } else {
            v = new Vector3f(side * (0.12f + 0.3f * along), 1.3f - 0.9f * along * (0.4f + down), 0.32f);
            yaw = p.getBodyYaw();
        }
        double turn = Math.toRadians(yaw);
        double sin = Math.sin(turn);
        double cos = Math.cos(turn);
        return at.add(-cos * v.x + sin * v.z, v.y, -sin * v.x - cos * v.z);
    }

    private List<Player> viewers(Player of) {
        double range = getConfig().getDouble("effects-range", 48);
        List<Player> to = new ArrayList<>();
        for (Player v : of.getWorld().getPlayers()) {
            if (v.getLocation().distanceSquared(of.getLocation()) <= range * range && range > 0 && v.canSee(of) && !progress.of(v).effectsOff) {
                to.add(v);
            }
        }
        return to;
    }

    // ---- earning -----------------------------------------------------------------

    void celebrateLater(UUID id) {
        waitUntil.put(id, tick + 160);
    }

    private void checkEarned(Player p) {
        Progress.Entry e = progress.of(p);
        if (e.blocked || p.isDead() || tick < waitUntil.getOrDefault(p.getUniqueId(), 0) || e.owned >= Tier.values().length) {
            return;
        }
        waitUntil.remove(p.getUniqueId());
        Tier next = Tier.values()[e.owned];
        if (progress.earned(p, next)) {
            e.owned++;
            // One pair at a time, each with its own moment.
            celebrateLater(p.getUniqueId());
            own(p, next);
        }
    }

    /** They have just got this pair: put it on and tell everyone. */
    private void own(Player p, Tier tier) {
        Progress.Entry e = progress.of(p);
        boolean keep = e.wear == null && hasDragonWings(p);
        if (!keep) {
            e.wear = tier;
        }
        progress.changed();
        progress.save();
        int owners = progress.owners(tier);
        p.showTitle(Title.title(tier.label(), Component.text(tier == Tier.DRAGON ? "You earned them. Few ever will" : "Your wings have grown", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(5), Duration.ofSeconds(1))));
        Bukkit.broadcast(tag().append(Component.text(p.getName(), NamedTextColor.WHITE)).append(Tier.plain(" has earned the "))
                .append(tier.label()).append(Tier.plain(owners <= 1 ? "! Nobody had them before." : "! Only " + owners + " players have them.")));
        p.sendMessage(tag().append(Tier.plain(keep ? "Your own dragon wings stay on. To wear these instead, type "
                : "Type ")).append(Component.text(keep ? "/wings wear " + tier.id() : "/wings", NamedTextColor.WHITE))
                .append(Tier.plain(keep ? "." : " to change them or see what comes next.")));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.PLAYERS, 0.8f, 1.1f);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.PLAYERS, 0.8f, 1f);
        new BukkitRunnable() {
            private int age;

            @Override
            public void run() {
                if (!p.isOnline() || !visible(p) || ++age > 80) {
                    cancel();
                    return;
                }
                Effects.spiral(viewers(p), tier, p.getLocation(), age);
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    // ---- events ------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendPack(e.getPlayer());
        celebrateLater(e.getPlayer().getUniqueId());
    }

    /** Something riding a player can block a teleport, so take the wings off first. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent e) {
        remove(e.getPlayer().getUniqueId());
        tips.remove(e.getPlayer().getUniqueId());
    }

    /**
     * Somebody comes into view. Send their wings once more when their body is surely there: once in testing the
     * game showed the player without the wings until they teleported.
     */
    @EventHandler
    public void onSeen(io.papermc.paper.event.player.PlayerTrackEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !worn.containsKey(p.getUniqueId())) {
            return;
        }
        Player viewer = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Wings wings = worn.get(p.getUniqueId());
            if (wings != null && viewer.isOnline() && packLoaded.contains(viewer.getUniqueId())) {
                wings.pieces.forEach(piece -> viewer.hideEntity(this, piece.display()));
                show(viewer, wings, p.getUniqueId());
            }
        }, 5L);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        remove(id);
        packLoaded.remove(id);
        trials.remove(id);
        tips.remove(id);
        lastSeen.remove(id);
        waitUntil.remove(id);
        e.getPlayer().removeMetadata(ON, this);
        WingElytra.restoreAll(e.getPlayer());
    }

    /** Dropped or left behind on death: the elytra goes back to its normal look. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onItemSpawn(ItemSpawnEvent e) {
        ItemStack stack = e.getEntity().getItemStack();
        if (WingElytra.restore(stack)) {
            e.getEntity().setItemStack(stack);
        }
    }

    // ---- command -------------------------------------------------------------------

    private static Component tag() {
        return Component.text("✦ ", net.kyori.adventure.text.format.TextColor.color(0xC77DFF));
    }

    private static void tell(CommandSender to, String text) {
        to.sendMessage(tag().append(Tier.plain(text)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("rarewings.admin");
        Tier named = args.length > 1 ? Tier.of(args[1]) : null;
        switch (sub) {
            case "give", "take", "try", "reload", "status" -> {
                if (!admin) {
                    tell(sender, "Only ops can do that.");
                    return true;
                }
                admin(sender, sub, named, args);
            }
            case "", "wear", "off", "effects" -> {
                if (!(sender instanceof Player p)) {
                    tell(sender, "Only players have wings. From the console: wings give <wings> <player>, take <player>, try <wings> <player>, status, reload.");
                    return true;
                }
                Progress.Entry e = progress.of(p);
                if (sub.isEmpty()) {
                    status(p);
                } else if (sub.equals("effects")) {
                    e.effectsOff = !e.effectsOff;
                    progress.changed();
                    tell(p, e.effectsOff ? "You no longer see the trails behind wings. Type /wings effects to bring them back." : "You see the trails behind wings again.");
                } else if (sub.equals("off")) {
                    trials.remove(p.getUniqueId());
                    e.wear = null;
                    progress.changed();
                    tell(p, "Your wings are off. They stay yours.");
                } else if (named == null) {
                    tell(p, e.owned == 0 ? "You don't have any wings yet. Type /wings to see how to earn them."
                            : "Which ones? Type /wings wear and then " + String.join(", ", owned(e)) + ".");
                } else if (named.ordinal() >= e.owned) {
                    tell(p, "You haven't earned the " + named.title + " yet. Type /wings to see how.");
                } else {
                    trials.remove(p.getUniqueId());
                    e.wear = named;
                    progress.changed();
                    p.sendMessage(tag().append(Tier.plain("You are wearing the ")).append(named.label()).append(Tier.plain(".")));
                }
            }
            default -> {
                Tier direct = Tier.of(sub);
                if (direct != null) {
                    return onCommand(sender, command, label, new String[] {"wear", sub});
                }
                tell(sender, "Use /wings, /wings wear <wings>, /wings off or /wings effects.");
            }
        }
        return true;
    }

    private void admin(CommandSender sender, String sub, Tier named, String[] args) {
        switch (sub) {
            case "give", "try" -> {
                Player to = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : sub.equals("try") && sender instanceof Player p ? p : null;
                if (named == null || to == null) {
                    tell(sender, "Use /wings " + sub + " <" + String.join("|", ids()) + "> " + (sub.equals("give") ? "<player>" : "[player]") + ". The player must be online.");
                    return;
                }
                if (sub.equals("try")) {
                    trials.put(to.getUniqueId(), new Trial(named, tick + 1200));
                    tell(sender, to.getName() + " wears the " + named.title + " for one minute. Nothing is earned.");
                    return;
                }
                Progress.Entry e = progress.of(to);
                e.blocked = false;
                if (e.owned > named.ordinal()) {
                    tell(sender, to.getName() + " already has the " + named.title + ".");
                    return;
                }
                e.owned = named.ordinal() + 1;
                own(to, named);
                tell(sender, to.getName() + " has the " + named.title + " now.");
            }
            case "take" -> {
                Player from = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
                if (from == null) {
                    tell(sender, "Use /wings take <player>. The player must be online.");
                    return;
                }
                Progress.Entry e = progress.of(from);
                e.owned = 0;
                e.wear = null;
                e.blocked = true;
                trials.remove(from.getUniqueId());
                progress.changed();
                tell(sender, from.getName() + " has no earned wings now, and won't earn any until you give some back with /wings give.");
            }
            case "reload" -> {
                reloadConfig();
                readPack();
                List.copyOf(worn.keySet()).forEach(this::remove);
                packLoaded.clear();
                Bukkit.getOnlinePlayers().forEach(this::sendPack);
                tell(sender, "RareWings reloaded.");
            }
            default -> tell(sender, "Owners: " + String.join(", ", Arrays.stream(Tier.values()).map(t -> t.id() + " " + progress.owners(t)).toList())
                    + ". Wearing now: " + worn.size() + ". Players with the pack loaded: " + packLoaded.size() + ".");
        }
    }

    private void status(Player p) {
        Progress.Entry e = progress.of(p);
        p.sendMessage(tag().append(Component.text("Rare wings", NamedTextColor.WHITE, TextDecoration.BOLD)));
        for (Tier t : Tier.values()) {
            Progress.Needs n = progress.needs(t);
            if (t.ordinal() < e.owned) {
                boolean on = e.wear == t;
                p.sendMessage(Component.text("✔ ", NamedTextColor.GREEN).append(t.label()).append(on ? Tier.plain("  wearing now")
                        : Component.text("  [Wear]", NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand("/wings wear " + t.id()))));
            } else if (n == null || e.blocked) {
                p.sendMessage(Component.text("✘ ", NamedTextColor.DARK_GRAY).append(t.label()));
            } else if (t.ordinal() == e.owned) {
                p.sendMessage(Component.text("➤ ", NamedTextColor.YELLOW).append(t.label()).append(Tier.plain("  what you still need:")));
                if (n.everyBoss()) {
                    List<String> missing = progress.missingBosses(p);
                    int all = getConfig().getStringList("bosses").size();
                    step(p, missing.isEmpty(), "Beat every boss: " + (all - missing.size()) + " of " + all);
                    if (!missing.isEmpty() && missing.size() <= 5) {
                        p.sendMessage(Tier.plain("      Left: " + String.join(", ", missing.stream().map(progress::bossName).toList())));
                    }
                }
                count(p, "Win boss fights", progress.wins(p), n.wins(), "");
                count(p, "Help finish weekly quests", e.quests, n.quests(), "");
                count(p, "Fly with an elytra", Progress.elytraKm(p), n.elytraKm(), " km");
            } else {
                List<String> parts = new ArrayList<>();
                if (n.wins() > 0) {
                    parts.add(n.wins() + " boss wins");
                }
                if (n.quests() > 0) {
                    parts.add(n.quests() + " weekly quests");
                }
                if (n.elytraKm() > 0) {
                    parts.add(n.elytraKm() + " km by elytra");
                }
                p.sendMessage(Component.text("✘ ", NamedTextColor.DARK_GRAY).append(t.label()).append(Tier.plain("  " + String.join(", ", parts))));
            }
        }
    }

    private static void count(Player p, String what, int have, int need, String unit) {
        if (need > 0) {
            step(p, have >= need, what + ": " + Math.min(have, need) + " of " + need + unit);
        }
    }

    private static void step(Player p, boolean done, String text) {
        p.sendMessage(Component.text(done ? "   ✔ " : "   • ", done ? NamedTextColor.GREEN : NamedTextColor.GRAY)
                .append(Component.text(text, done ? NamedTextColor.GREEN : NamedTextColor.WHITE)));
    }

    private static List<String> ids() {
        return Arrays.stream(Tier.values()).map(Tier::id).toList();
    }

    private static List<String> owned(Progress.Entry e) {
        return ids().subList(0, e.owned);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("rarewings.admin");
        String sub = args[0].toLowerCase(Locale.ROOT);
        List<String> all = List.of();
        if (args.length == 1) {
            all = new ArrayList<>(List.of("wear", "off", "effects"));
            if (admin) {
                all.addAll(List.of("try", "give", "take", "status", "reload"));
            }
        } else if (args.length == 2 && sub.equals("wear") && sender instanceof Player p) {
            all = owned(progress.of(p));
        } else if (args.length == 2 && admin && (sub.equals("give") || sub.equals("try"))) {
            all = ids();
        } else if (admin && (args.length == 2 && sub.equals("take") || args.length == 3 && (sub.equals("give") || sub.equals("try")))) {
            return null;
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return all.stream().filter(s -> s.startsWith(typed)).toList();
    }
}
