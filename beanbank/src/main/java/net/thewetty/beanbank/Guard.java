package net.thewetty.beanbank;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.thewetty.beanbank.LandBook.Plot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Golem;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.WaterMob;
import org.bukkit.entity.Wither;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.minecart.RideableMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.ItemStack;

/** Keeps other people from changing or emptying a plot, by hand or from outside its border. */
final class Guard implements Listener {

    /** Blocks a visitor may use: walking around, and things that keep nothing for anybody. */
    private static final Set<Material> OPEN = Set.of(Material.CRAFTING_TABLE, Material.ENDER_CHEST, Material.BELL, Material.STONECUTTER,
            Material.CARTOGRAPHY_TABLE, Material.LOOM, Material.GRINDSTONE, Material.SMITHING_TABLE);
    /** Items a visitor may use while looking at a block. Everything else could change it. */
    private static final Set<Material> HARMLESS = Set.of(Material.BOW, Material.CROSSBOW, Material.SHIELD, Material.ENDER_PEARL, Material.TRIDENT,
            Material.ENDER_EYE, Material.SPYGLASS, Material.GOAT_HORN, Material.FIREWORK_ROCKET, Material.FILLED_MAP, Material.WRITTEN_BOOK,
            Material.WRITABLE_BOOK, Material.FISHING_ROD);

    private final BeanBankPlugin plugin;
    private final Land land;
    private final LandBook book;
    private final Map<UUID, Long> inside = new HashMap<>();
    private final Map<UUID, Long> told = new HashMap<>();

    Guard(BeanBankPlugin plugin, Land land, LandBook book) {
        this.plugin = plugin;
        this.land = land;
        this.book = book;
    }

    private boolean stop(Player p, Plot plot) {
        if (plot == null || land.may(p, plot)) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - told.getOrDefault(p.getUniqueId(), 0L) > 1500) {
            told.put(p.getUniqueId(), now);
            p.sendActionBar(Component.text("This is " + land.nameOf(plot) + ".", NamedTextColor.RED));
        }
        return true;
    }

    private void check(Cancellable e, Player p, Block b) {
        if (stop(p, book.at(b))) {
            e.setCancelled(true);
        }
    }

    private static boolean same(Plot a, Plot b) {
        return a == b || a != null && b != null && a.owner().equals(b.owner());
    }

    /** Something on "from" reaches over to "to". Going out into free land is fine. */
    private boolean crosses(Plot from, Plot to) {
        return to != null && !same(from, to);
    }

    // ---- by hand -------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        check(e, e.getPlayer(), e.getBlock());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        check(e, e.getPlayer(), e.getBlock());
        if (e instanceof BlockMultiPlaceEvent m) {
            for (BlockState s : m.getReplacedBlockStates()) {
                check(e, e.getPlayer(), s.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent e) {
        check(e, e.getPlayer(), e.getBlock());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent e) {
        check(e, e.getPlayer(), e.getBlock());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        check(e, e.getPlayer(), e.getBlock());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        Plot plot = b == null ? null : book.at(b);
        if (plot == null || land.may(e.getPlayer(), plot)) {
            return;
        }
        Material m = b.getType();
        if (e.getAction() == Action.PHYSICAL) {
            if (m == Material.FARMLAND || m == Material.TURTLE_EGG) {
                e.setCancelled(true);
            }
            return;
        }
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (m == Material.DRAGON_EGG) {
                e.setCancelled(true);
            }
            return;
        }
        if (b.getState(false) instanceof org.bukkit.block.Container && land.mayFetch(e.getPlayer(), plot)) {
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        boolean open = Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m) || Tag.BUTTONS.isTagged(m)
                || m == Material.LEVER || OPEN.contains(m);
        if (!open) {
            e.setUseInteractedBlock(Event.Result.DENY);
            if (m.isInteractable()) {
                stop(e.getPlayer(), plot);
            }
        }
        ItemStack held = e.getItem();
        // Placing blocks has its own event, but it is denied here too, so that nothing flickers.
        if (held != null && !held.isEmpty() && !HARMLESS.contains(held.getType()) && (!held.getType().isEdible() || held.getType().isBlock())) {
            e.setUseItemInHand(Event.Result.DENY);
            stop(e.getPlayer(), plot);
        }
    }

    /** Things that belong to somebody. Monsters never do. */
    private static boolean kept(Entity e) {
        return !(e instanceof Enemy) && (e instanceof Animals || e instanceof WaterMob || e instanceof AbstractVillager || e instanceof Golem || e instanceof Allay
                || e instanceof ArmorStand || e instanceof Hanging || e instanceof Vehicle || e instanceof EnderCrystal);
    }

    private boolean stopEntity(Player p, Entity target) {
        if (!kept(target) || target instanceof Tameable t && p.getUniqueId().equals(t.getOwnerUniqueId())) {
            return false;
        }
        return stop(p, book.at(target.getLocation()));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent e) {
        useEntity(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityAt(PlayerInteractAtEntityEvent e) {
        useEntity(e);
    }

    private void useEntity(PlayerInteractEntityEvent e) {
        Entity t = e.getRightClicked();
        // Trading and riding the railway are for everyone.
        if (!(t instanceof AbstractVillager) && !(t instanceof RideableMinecart) && stopEntity(e.getPlayer(), t)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        if (stopEntity(e.getPlayer(), e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    private static Player behind(Entity e) {
        return e instanceof Player p ? p : e instanceof Projectile j && j.getShooter() instanceof Player p ? p
                : e instanceof TNTPrimed t && t.getSource() instanceof Player p ? p : null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHurt(EntityDamageByEntityEvent e) {
        if (!kept(e.getEntity())) {
            return;
        }
        Player p = e.getDamageSource().getCausingEntity() instanceof Player c ? c : behind(e.getDamager());
        if (p != null) {
            if (stopEntity(p, e.getEntity())) {
                e.setCancelled(true);
            }
        } else if (blast(e.getDamager()) && crosses(origin(e.getDamager()), book.at(e.getEntity().getLocation()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleHit(VehicleDamageEvent e) {
        Player p = behind(e.getAttacker());
        if (p != null && stopEntity(p, e.getVehicle())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleBreak(VehicleDestroyEvent e) {
        Player p = behind(e.getAttacker());
        if (p != null && stopEntity(p, e.getVehicle())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHang(HangingPlaceEvent e) {
        if (e.getPlayer() != null && stop(e.getPlayer(), book.at(e.getEntity().getLocation()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUnhang(HangingBreakEvent e) {
        Plot plot = book.at(e.getEntity().getLocation());
        if (plot == null) {
            return;
        }
        Player p = e instanceof HangingBreakByEntityEvent b ? behind(b.getRemover()) : null;
        if (p != null ? stop(p, plot) : e.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPut(EntityPlaceEvent e) {
        if (e.getPlayer() != null && stop(e.getPlayer(), book.at(e.getEntity().getLocation()))) {
            e.setCancelled(true);
        }
    }

    // ---- explosions ----------------------------------------------------

    private static boolean blast(Entity e) {
        return e instanceof TNTPrimed || e instanceof ExplosiveMinecart || e instanceof EnderCrystal || e instanceof WitherSkull
                || e instanceof org.bukkit.entity.Creeper;
    }

    /** The plot an explosive was lit or put down on. */
    private Plot origin(Entity e) {
        return book.at(e.getOrigin() == null ? e.getLocation() : e.getOrigin());
    }

    /** TNT works on the plot where it was lit, so owners can use it. Nothing else breaks blocks on a plot. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlast(EntityExplodeEvent e) {
        Entity what = e.getEntity();
        boolean mine = what instanceof TNTPrimed || what instanceof ExplosiveMinecart || what instanceof EnderCrystal;
        Plot from = mine ? origin(what) : null;
        e.blockList().removeIf(b -> mine ? crosses(from, book.at(b)) : book.at(b) != null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockBlast(BlockExplodeEvent e) {
        Plot from = book.at(e.getBlock());
        e.blockList().removeIf(b -> crosses(from, book.at(b)));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPrime(TNTPrimeEvent e) {
        Player p = e.getPrimingEntity() == null ? null : behind(e.getPrimingEntity());
        if (p != null) {
            check(e, p, e.getBlock());
        }
    }

    // ---- over the border -----------------------------------------------

    private boolean pushes(Block piston, List<Block> blocks, BlockFace to) {
        Plot from = book.at(piston);
        for (Block b : blocks) {
            if (crosses(from, book.at(b)) || crosses(from, book.at(b.getRelative(to)))) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) {
        if (pushes(e.getBlock(), e.getBlocks(), e.getDirection()) || crosses(book.at(e.getBlock()), book.at(e.getBlock().getRelative(e.getDirection())))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlock().getBlockData() instanceof Directional d && pushes(e.getBlock(), e.getBlocks(), d.getFacing().getOppositeFace())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (crosses(book.at(e.getBlock()), book.at(e.getToBlock()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (e.getBlock().getBlockData() instanceof Directional d && crosses(book.at(e.getBlock()), book.at(e.getBlock().getRelative(d.getFacing())))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        Plot from = book.at(e.getLocation());
        e.getBlocks().removeIf(s -> crosses(from, book.at(s.getBlock())));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Plot plot = book.at(e.getBlock());
        if (plot == null) {
            return;
        }
        if (e.getPlayer() != null) {
            check(e, e.getPlayer(), e.getBlock());
        } else if (e.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL || e.getIgnitingBlock() != null && crosses(book.at(e.getIgnitingBlock()), plot)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (book.at(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMobChange(EntityChangeBlockEvent e) {
        Plot plot = book.at(e.getBlock());
        if (plot == null) {
            return;
        }
        Entity by = e.getEntity();
        Player p = behind(by);
        if (p != null ? stop(p, plot) : by instanceof Enderman || by instanceof Ravager || by instanceof Wither
                || by instanceof FallingBlock && e.getTo() != Material.AIR && crosses(origin(by), plot)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDoor(EntityBreakDoorEvent e) {
        if (book.at(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    // ---- walking in ----------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.hasChangedBlock()) {
            entered(e.getPlayer(), e.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        entered(e.getPlayer(), e.getTo());
    }

    private void entered(Player p, Location to) {
        Plot plot = book.at(to);
        Long id = plot == null ? null : plot.id();
        Long before = id == null ? inside.remove(p.getUniqueId()) : inside.put(p.getUniqueId(), id);
        if (id != null && !Objects.equals(before, id) && plugin.land().getBoolean("land.show-name-on-entering")) {
            p.sendActionBar(Component.text(plot.owner().equals(p.getUniqueId()) ? "Your land" : land.nameOf(plot), NamedTextColor.GOLD));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        inside.remove(u);
        told.remove(u);
        land.forget(u);
    }
}
