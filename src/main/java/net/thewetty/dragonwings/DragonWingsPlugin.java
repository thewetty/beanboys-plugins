package net.thewetty.dragonwings;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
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
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

public final class DragonWingsPlugin extends JavaPlugin implements Listener {
    private static final int STEP_TICKS = 2;
    private static final Pattern MODEL_NAME = Pattern.compile("[a-z0-9_]+");

    /** A wearer's cosmetic is either this or the name of a backpack model in the pack. */
    private static final String WINGS = "wings";
    private static final String TEDDY = "teddy_backpack";

    /** Set on a player by another plugin that gives them different wings, so they never wear two pairs. */
    private static final String OTHER_WINGS = "rarewings_on";

    /**
     * The wearer is sent a model with this ending instead of the normal one. A turn shows on their screen before the
     * backpack or the wings can follow, so nothing of that model can be seen from the wearer's own eyes.
     */
    private static final String OWN = "_own";

    /** Who is sent a piece. */
    private enum Audience { OTHERS, WEARER }

    /** side is 0 for the backpack, +1 or -1 for a wing piece. */
    private record Piece(ItemDisplay display, int side, boolean tip, Audience audience) {}

    private static final class Wings {
        final List<Piece> pieces = new ArrayList<>();
        final String kind;
        double phase;
        float bodyYaw;
        float swim;
        float bank;
        /** How far an elytra is open and how far the body is into a glide, both from 0 to 1. */
        float spread;
        float flight;
        int glideTicks;
        boolean hiddenFromSelf;
        double lastX;
        double lastY;
        double lastZ;

        Wings(String kind) {
            this.kind = kind;
        }
    }

    private final Map<UUID, Wings> worn = new HashMap<>();
    /** Players whose game has loaded the pack. Only they are shown the wings. */
    private final Set<UUID> packLoaded = new HashSet<>();
    private final Map<String, String> wearers = new HashMap<>();
    private UUID packId;
    private int tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::update, 1L, 1L);
        Bukkit.getOnlinePlayers().forEach(this::sendPack);
    }

    @Override
    public void onDisable() {
        List.copyOf(worn.keySet()).forEach(this::remove);
        // The server saves players after plugins stop, so hand back normal elytras now.
        Bukkit.getOnlinePlayers().forEach(DragonElytra::restoreAll);
    }

    private void loadSettings() {
        reloadConfig();
        wearers.clear();
        ConfigurationSection backpacks = getConfig().getConfigurationSection("backpacks");
        if (backpacks != null) {
            for (String model : backpacks.getKeys(false)) {
                if (MODEL_NAME.matcher(model).matches()) {
                    addWearers(backpacks.getStringList(model), model);
                } else {
                    getLogger().warning("Ignoring backpack '" + model + "': use small letters, digits and _ only.");
                }
            }
        }
        addWearers(getConfig().getStringList("teddy-backpack-wearers"), TEDDY);
        addWearers(getConfig().getStringList("wearers"), WINGS);
        String sha1 = getConfig().getString("resource-pack.sha1", "");
        packId = UUID.nameUUIDFromBytes(("dragonwings:" + sha1).getBytes());
    }

    private void addWearers(List<String> names, String cosmetic) {
        names.forEach(n -> wearers.put(n.toLowerCase(Locale.ROOT), cosmetic));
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
                .required(false)
                .replace(false)
                .build());
    }

    // ---- wearing -------------------------------------------------------

    private String cosmeticOf(Player p) {
        return wearers.get(p.getName().toLowerCase(Locale.ROOT));
    }

    private boolean shouldWear(Player p) {
        String cosmetic = cosmeticOf(p);
        return cosmetic != null
                && !p.isDead()
                && p.getGameMode() != GameMode.SPECTATOR
                && !p.hasPotionEffect(PotionEffectType.INVISIBILITY)
                && p.getPose() != Pose.SLEEPING
                && !(WINGS.equals(cosmetic) && (wearsElytra(p) || p.hasMetadata(OTHER_WINGS)));
    }

    private static boolean wearsElytra(Player p) {
        return DragonElytra.isElytra(p.getInventory().getChestplate());
    }

    private void update() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean wearer = WINGS.equals(cosmeticOf(p)) && !p.hasMetadata(OTHER_WINGS);
            if (wearer || tick % 20 == 0) {
                DragonElytra.refresh(p, wearer);
            }
            Wings wings = worn.get(p.getUniqueId());
            if (!shouldWear(p)) {
                if (wings != null) {
                    remove(p.getUniqueId());
                }
                continue;
            }
            if (wings != null && !attached(p, wings)) {
                remove(p.getUniqueId());
                wings = null;
            }
            if (wings == null) {
                wings = spawn(p);
            }
            float yaw = turnBody(p, wings);
            for (Piece piece : wings.pieces) {
                piece.display().setRotation(yaw, 0f);
            }
            boolean gliding = p.isGliding();
            wings.glideTicks = gliding ? wings.glideTicks + 1 : 0;
            // In first person the back of a gliding or swimming player is right in front of the camera.
            // After a swim it stays hidden until the body is upright again.
            boolean ahead = gliding || p.getPose() == Pose.SWIMMING || wings.swim > 0 || p.isRiptiding();
            hideFromSelf(p, wings, ahead && getConfig().getBoolean("hide-own-while-gliding", true));
            // A gliding body tilts quickly, so follow it every tick.
            if (gliding || tick % STEP_TICKS == 0) {
                animate(p, wings, gliding ? 1 : STEP_TICKS);
            }
        }
    }

    /**
     * Follows the body the way the game client draws it. The server's own body
     * yaw ignores walking direction for players and can be 50 degrees out.
     */
    private static float turnBody(Player p, Wings wings) {
        double dx = p.getX() - wings.lastX;
        double dy = p.getY() - wings.lastY;
        double dz = p.getZ() - wings.lastZ;
        wings.lastX = p.getX();
        wings.lastY = p.getY();
        wings.lastZ = p.getZ();
        // The game opens and folds an elytra by three tenths of the way each tick.
        boolean gliding = p.isGliding();
        wings.spread += ((gliding ? WingPose.spread(dx, dy, dz) : 0f) - wings.spread) * 0.3f;
        wings.flight += ((gliding ? 1f : 0f) - wings.flight) * 0.3f;
        var look = p.getLocation().getDirection();
        wings.bank = WingPose.bank(dx, dz, look.getX(), look.getZ());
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
        for (Piece piece : wings.pieces) {
            if (!piece.display().isValid() || !riding.contains(piece.display())) {
                return false;
            }
        }
        return true;
    }

    private Wings spawn(Player p) {
        Wings wings = new Wings(cosmeticOf(p));
        wings.bodyYaw = p.getYaw();
        wings.lastX = p.getX();
        wings.lastY = p.getY();
        wings.lastZ = p.getZ();
        worn.put(p.getUniqueId(), wings);
        // What others see goes first: other plugins take the first they find.
        if (!WINGS.equals(wings.kind)) {
            wings.pieces.add(new Piece(display(p, wings.kind), 0, false, Audience.OTHERS));
            wings.pieces.add(new Piece(display(p, wings.kind + OWN), 0, false, Audience.WEARER));
        } else {
            for (Audience audience : Audience.values()) {
                String end = audience == Audience.WEARER ? OWN : "";
                for (int side : new int[] {1, -1}) {
                    String name = (side > 0 ? "right" : "left") + end;
                    wings.pieces.add(new Piece(display(p, "wing_inner_" + name), side, false, audience));
                    wings.pieces.add(new Piece(display(p, "wing_tip_" + name), side, true, audience));
                }
            }
        }
        animate(p, wings, STEP_TICKS);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (packLoaded.contains(viewer.getUniqueId())) {
                show(viewer, wings, viewer.equals(p));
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
        meta.setItemModel(new NamespacedKey("dragonwings", model));
        stack.setItemMeta(meta);
        return stack;
    }

    private void animate(Player p, Wings wings, int ticks) {
        boolean moving = p.isSprinting() || !p.isOnGround();
        double seconds = Math.max(0.4, getConfig().getDouble(moving ? "flap.moving-seconds" : "flap.idle-seconds", 2.0));
        wings.phase += 2 * Math.PI * ticks / (20.0 * seconds);
        float scale = (float) getConfig().getDouble("scale", 0.65);
        boolean swimPose = p.getPose() == Pose.SWIMMING;
        wings.swim = Math.clamp(wings.swim + (swimPose ? 0.09f : -0.09f) * ticks, 0f, 1f);
        boolean spinning = p.isRiptiding();
        var lying = wings.glideTicks > 0 ? WingPose.gliding(wings.glideTicks, p.getPitch(), wings.bank)
                : WingPose.lying(spinning ? 1f : wings.swim, spinning || p.isInWater(), p.getPitch(), swimPose);
        float height = (float) p.getHeight();
        boolean elytra = wearsElytra(p);
        for (Piece piece : wings.pieces) {
            piece.display().setInterpolationDelay(0);
            boolean sneaking = p.getPose() == Pose.SNEAKING;
            piece.display().setTransformationMatrix(!WINGS.equals(wings.kind)
                    ? WingPose.backpack(sneaking, height, lying, elytra, wings.spread, wings.flight)
                    : WingPose.matrix(piece.side(), piece.tip(), wings.phase, moving ? 1.0 : 0.45,
                            sneaking, height, lying, scale, piece.audience() == Audience.WEARER));
        }
    }

    /** Other players still see it. */
    private void hideFromSelf(Player p, Wings wings, boolean hide) {
        if (hide == wings.hiddenFromSelf) {
            return;
        }
        wings.hiddenFromSelf = hide;
        if (hide) {
            wings.pieces.forEach(piece -> p.hideEntity(this, piece.display()));
        } else if (packLoaded.contains(p.getUniqueId())) {
            show(p, wings, true);
        }
    }

    private void show(Player viewer, Wings wings, boolean own) {
        for (Piece piece : wings.pieces) {
            if (own == (piece.audience() == Audience.WEARER)) {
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

    // ---- events --------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendPack(e.getPlayer());
        ConfigurationSection gags = getConfig().getConfigurationSection("join-gags");
        if (gags != null) {
            for (String key : gags.getKeys(false)) {
                ConfigurationSection gag = gags.getConfigurationSection(key);
                if (gag != null && gag.getStringList("players").stream().anyMatch(e.getPlayer().getName()::equalsIgnoreCase)) {
                    UUID id = e.getPlayer().getUniqueId();
                    // Wait until the player's game has finished loading in, or they miss the sounds.
                    getServer().getScheduler().runTaskLater(this, () -> playGag(id, gag), 60L);
                }
            }
        }
    }

    /** One random line in chat for everyone, then the sounds, half a second apart, around the player. */
    private void playGag(UUID id, ConfigurationSection gag) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            return;
        }
        List<String> lines = gag.getStringList("messages");
        if (!lines.isEmpty()) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            Bukkit.broadcast(MiniMessage.miniMessage().deserialize(lines.get(random.nextInt(lines.size())),
                    Placeholder.unparsed("player", p.getName()),
                    Placeholder.unparsed("number", String.valueOf(random.nextInt(24, 100)))));
        }
        long delay = 0;
        for (String sound : gag.getStringList("sounds")) {
            getServer().getScheduler().runTaskLater(this, () -> {
                if (p.isOnline() && !p.isDead()) {
                    p.getWorld().playSound(p.getLocation(), sound, SoundCategory.PLAYERS, 1f, 1f);
                }
            }, delay += 10);
        }
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (!e.getID().equals(packId)) {
            return;
        }
        UUID id = e.getPlayer().getUniqueId();
        if (e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            packLoaded.add(id);
            worn.forEach((wearer, w) -> {
                if (!(w.hiddenFromSelf && wearer.equals(id))) {
                    show(e.getPlayer(), w, wearer.equals(id));
                }
            });
        }
    }

    /** Something riding a player can block a teleport, so take the wings off first. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent e) {
        remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        remove(e.getPlayer().getUniqueId());
        packLoaded.remove(e.getPlayer().getUniqueId());
        DragonElytra.restoreAll(e.getPlayer());
    }

    /** Dropped or left behind on death: the elytra goes back to its normal look. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onItemSpawn(ItemSpawnEvent e) {
        ItemStack stack = e.getEntity().getItemStack();
        if (DragonElytra.restore(stack)) {
            e.getEntity().setItemStack(stack);
        }
    }

    // ---- admin ---------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadSettings();
            List.copyOf(worn.keySet()).forEach(this::remove);
            packLoaded.clear();
            Bukkit.getOnlinePlayers().forEach(this::sendPack);
            sender.sendMessage("DragonWings reloaded.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            sender.sendMessage("Wearers: " + wearers + ". Wearing now: " + worn.size()
                    + ". Players with the pack loaded: " + packLoaded.size() + ".");
            return true;
        }
        return false;
    }
}
