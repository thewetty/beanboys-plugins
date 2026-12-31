package net.thewetty.bossnights;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.SlimeSplitEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;

/** Keeps the fight between the boss and the players, and the world out of it. */
final class FightListener implements Listener {
    private final BossNightsPlugin plugin;
    /** Beaten mobs lie about for a second, and one that is thrown onto a field could still trample it. */
    private final Set<Entity> fallen = Collections.newSetFromMap(new WeakHashMap<>());

    FightListener(BossNightsPlugin plugin) {
        this.plugin = plugin;
    }

    private BossFight fightOf(Entity e) {
        BossFight fight = plugin.fight();
        return fight != null && fight.owns(e) ? fight : null;
    }

    private void block(Entity e, Cancellable event) {
        if (fightOf(e) != null || fallen.contains(e)) {
            event.setCancelled(true);
        }
    }

    // ---- the world stays as it is --------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChangeBlock(EntityChangeBlockEvent e) {
        block(e.getEntity(), e);
    }

    /** Farmland, turtle eggs, pressure plates and tripwires. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onStep(EntityInteractEvent e) {
        block(e.getEntity(), e);
    }

    /** Fighters get thrown about, so their landings don't ruin crops or turtle eggs either. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerStep(PlayerInteractEvent e) {
        BossFight fight = plugin.coveringDeaths();
        if (fight == null || e.getAction() != Action.PHYSICAL || e.getClickedBlock() == null) {
            return;
        }
        Material on = e.getClickedBlock().getType();
        if ((on == Material.FARMLAND || on == Material.TURTLE_EGG) && fight.inArena(e.getPlayer().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(EntityPortalEvent e) {
        block(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicle(VehicleEnterEvent e) {
        block(e.getEntered(), e);
    }

    /** No taming, leading, naming or feeding a boss. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEntityEvent e) {
        BossFight fight = fightOf(e.getRightClicked());
        if (fight != null) {
            e.setCancelled(true);
            if (e.getHand() == org.bukkit.inventory.EquipmentSlot.HAND && fight.isBoss(e.getRightClicked()) && fight.isFighter(e.getPlayer())) {
                fight.puzzle.pet(e.getPlayer());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSplit(SlimeSplitEvent e) {
        // The fight has already let go of a defeated one by now, so go by its tag.
        if (e.getEntity().getScoreboardTags().stream().anyMatch(t -> t.startsWith("bossnights_"))) {
            e.setCancelled(true);
        }
    }

    // ---- only players are targets --------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent e) {
        BossFight fight = fightOf(e.getEntity());
        if (fight != null && e.getTarget() != null && !(e.getTarget() instanceof Player p && fight.isFighter(p))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHitOther(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            block(e.getDamager(), e);
            return;
        }
        // Touching a walking boss or a tennis ball doesn't hurt. Only his own swings do.
        BossFight fight = fightOf(e.getDamager());
        if (fight != null && !fight.walksItself() && !fight.striking() && fight.touchIsHarmless(e.getDamager())) {
            e.setCancelled(true);
        }
    }

    /** Swings meant for the boss also sweep whoever stands beside him. Pets, villagers and armour stands are left alone. */
    private boolean bystander(Entity e) {
        BossFight fight = plugin.fight();
        return fight != null && !(e instanceof Player) && !fight.owns(e) && fight.inArena(e.getLocation());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSweep(EntityDamageByEntityEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK && bystander(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onShove(EntityKnockbackEvent e) {
        if (e.getCause() == EntityKnockbackEvent.Cause.SWEEP_ATTACK && bystander(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    // ---- hitting the boss ----------------------------------------------

    private static Player attacker(EntityDamageEvent e) {
        if (e.getDamageSource().getCausingEntity() instanceof Player p) {
            return p;
        }
        return e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Projectile shot
                && shot.getShooter() instanceof Player p ? p : null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageEvent e) {
        BossFight fight = fightOf(e.getEntity());
        // The /kill command still works, for an admin who needs it.
        if (fight == null || e.getCause() == EntityDamageEvent.DamageCause.KILL) {
            return;
        }
        Player p = attacker(e);
        if (p == null || !fight.isFighter(p)) {
            e.setCancelled(true);
            return;
        }
        if (fight.isTarget(e.getEntity())) {
            e.setCancelled(true);
            fight.puzzle.hit((org.bukkit.entity.Mob) e.getEntity(), p);
            return;
        }
        if (!fight.isBoss(e.getEntity())) {
            fight.puzzle.hitHelper((org.bukkit.entity.Mob) e.getEntity(), p);
            return;
        }
        if (fight.shielded()) {
            e.setCancelled(true);
            p.playSound(e.getEntity().getLocation(), Sound.ITEM_SHIELD_BLOCK, SoundCategory.HOSTILE, 1f, 0.6f);
            p.sendActionBar(Component.text("Shielded! " + fight.kind().keeperTitle, NamedTextColor.LIGHT_PURPLE));
            return;
        }
        if (fight.resting()) {
            e.setCancelled(true);
            return;
        }
        double whole = e.getFinalDamage();
        double share = fight.takes(p);
        if (share < 1) {
            p.playSound(e.getEntity().getLocation(), Sound.ITEM_SHIELD_BLOCK, SoundCategory.HOSTILE, 0.4f, 1.6f);
        }
        if (share <= 0) {
            e.setCancelled(true);
            return;
        }
        double full = whole * share;
        if (full > 0 && fight.finishes(fight.limitHit(full))) {
            e.setCancelled(true);
            fight.recordHit(p, fight.limitHit(full));
            fight.win();
            return;
        }
        if (full > 0) {
            e.setDamage(e.getDamage() * fight.limitHit(full) / whole);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHitDone(EntityDamageEvent e) {
        BossFight fight = fightOf(e.getEntity());
        Player p = fight == null ? null : attacker(e);
        if (p != null) {
            fight.recordHit(p, e.getFinalDamage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMobDeath(EntityDeathEvent e) {
        BossFight fight = fightOf(e.getEntity());
        if (fight == null) {
            return;
        }
        fallen.add(e.getEntity());
        e.getDrops().clear();
        e.setDroppedExp(0);
        if (fight.isBoss(e.getEntity()) && !e.isCancelled()) {
            fight.win();
        }
    }

    // ---- players -------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent e) {
        BossFight fight = plugin.coveringDeaths();
        Player p = e.getEntity();
        if (fight == null || !fight.inArena(p.getLocation())) {
            return;
        }
        if (plugin.getConfig().getBoolean("keep-items-on-death", true)) {
            e.setKeepInventory(true);
            e.getDrops().clear();
            e.setKeepLevel(true);
            e.setDroppedExp(0);
        }
        if (fight.isBoss(e.getDamageSource().getCausingEntity())) {
            e.deathMessage(Component.text(p.getName() + " was no match for " + fight.kind().title));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        BossFight fight = plugin.fight();
        if (fight != null) {
            fight.forget(e.getPlayer());
        }
    }
}
