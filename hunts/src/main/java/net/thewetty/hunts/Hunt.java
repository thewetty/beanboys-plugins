package net.thewetty.hunts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/** One running fight. Nothing here places or breaks a block. */
final class Hunt {
    static final int REACH = 32;
    private static final int LEAVE = 56;
    /** Monsters can't have more than 1024 health, so a bigger leader takes smaller hits instead. */
    private static final double MOST_HEALTH = 1000;

    record Danger(int level, double heavy, double leader, double monster, int crew, int shards) {
    }

    final Site site;
    final Place place;
    final Danger danger;
    final Location gate;
    final Set<UUID> crew = new HashSet<>();
    final Map<UUID, Integer> hits = new HashMap<>();
    final Set<LivingEntity> monsters = new HashSet<>();
    private final HuntsPlugin plugin;
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    private final Set<UUID> seesBar = new HashSet<>();
    private final Set<LivingEntity> guards = new HashSet<>();
    private final long begun = System.currentTimeMillis();
    Mob leader;
    private double leaderShare = 1;
    private int wave;
    private int waveSize;
    private int toSpawn;
    private int waveSeconds;
    private int pause = 5;
    private int falls;
    private int emptySeconds;
    private int windup = -1;
    private int untilHeavy = 160;
    private int guardCalls;
    private int sinceReached;
    /** Raw size of the heavy hit while it is being dealt, else 0. */
    double heavyNow;
    boolean over;

    Hunt(HuntsPlugin plugin, Site site, Place place, Danger danger, Location gate, List<Player> start) {
        this.plugin = plugin;
        this.site = site;
        this.place = place;
        this.danger = danger;
        this.gate = gate;
        start.forEach(p -> crew.add(p.getUniqueId()));
        this.falls = crew.size() + 1;
        tell(Component.text("The hunt begins: danger " + HuntsPlugin.roman(danger.level()) + ". ", NamedTextColor.GOLD)
                .append(Component.text("Stay together. Fall number " + falls + " ends it.", NamedTextColor.GRAY)));
    }

    List<Player> here(double reach) {
        List<Player> list = new ArrayList<>();
        for (UUID id : crew) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead() && fights(p) && near(p.getLocation(), reach)) {
                list.add(p);
            }
        }
        return list;
    }

    static boolean fights(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    boolean near(Location at, double reach) {
        return at.getWorld() == gate.getWorld() && at.distanceSquared(gate) <= reach * reach;
    }

    void tell(Component text) {
        for (UUID id : crew) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage(text);
            }
        }
    }

    // ---- every second ----------------------------------------------------

    void second() {
        // Friends who arrive a little late still count, until the leader is there.
        if (leader == null) {
            for (Player p : gate.getWorld().getPlayers()) {
                if (fights(p) && !p.isDead() && near(p.getLocation(), REACH) && crew.add(p.getUniqueId())) {
                    falls++;
                    p.sendMessage(Component.text("You joined the hunt.", NamedTextColor.GOLD));
                }
            }
        }
        List<Player> here = here(LEAVE);
        bars();
        emptySeconds = here.isEmpty() ? emptySeconds + 1 : 0;
        if (emptySeconds >= 45) {
            lose("Nobody was left, so the monsters went back into hiding.");
            return;
        }
        if (here.isEmpty()) {
            return;
        }
        monsters.removeIf(m -> !m.isValid());
        guards.removeIf(m -> !m.isValid());
        aim(here);
        if (leader != null) {
            if (!leader.isValid()) {
                // Lost with its chunk, not beaten: a win is counted when he dies.
                if (!leader.isDead()) {
                    lose("The leader got away.");
                }
                return;
            }
            leaderSecond(here);
            return;
        }
        if (pause > 0) {
            pause--;
            if (pause == 0) {
                nextWave(here);
            }
            return;
        }
        for (int i = 0; i < 3 && toSpawn > 0 && monsters.size() < 10 + 2 * here.size(); i++) {
            toSpawn--;
            spawn(place.monsters().get(ThreadLocalRandom.current().nextInt(place.monsters().size())), here, false);
        }
        waveSeconds++;
        if (waveSeconds % 20 == 0) {
            // Stragglers behind a wall or on another floor.
            for (LivingEntity m : List.copyOf(monsters)) {
                Player p = nearest(m.getLocation(), here);
                if (p != null && (m.getLocation().distanceSquared(p.getLocation()) > 18 * 18 || !m.hasLineOfSight(p))) {
                    m.teleport(spot(here, 2));
                }
            }
        }
        bar.progress(waveSize == 0 ? 0 : Math.clamp((float) (toSpawn + monsters.size()) / waveSize, 0, 1));
        if (toSpawn == 0 && monsters.isEmpty()) {
            pause = 6;
            if (wave >= plugin.getConfig().getInt("waves")) {
                pause = 0;
                bringLeader(here);
            } else {
                tell(Component.text("Wave " + wave + " is done. The next one is coming.", NamedTextColor.GRAY));
            }
        }
    }

    private void nextWave(List<Player> here) {
        wave++;
        waveSeconds = 0;
        waveSize = toSpawn = 3 + 2 * here.size() + danger.level() / 2 + wave;
        bar.name(Component.text("Wave " + wave + " of " + plugin.getConfig().getInt("waves"), NamedTextColor.LIGHT_PURPLE));
        for (Player p : here) {
            p.playSound(p, Sound.EVENT_RAID_HORN, 60, 1);
        }
    }

    private void bars() {
        for (UUID id : crew) {
            Player p = Bukkit.getPlayer(id);
            boolean see = p != null && near(p.getLocation(), LEAVE);
            if (see && seesBar.add(id)) {
                p.showBossBar(bar);
            } else if (!see && seesBar.remove(id) && p != null) {
                p.hideBossBar(bar);
            }
        }
    }

    private static Player nearest(Location from, List<Player> all) {
        Player best = null;
        for (Player p : all) {
            if (p.getWorld() == from.getWorld() && (best == null || p.getLocation().distanceSquared(from) < best.getLocation().distanceSquared(from))) {
                best = p;
            }
        }
        return best;
    }

    private void aim(List<Player> here) {
        List<LivingEntity> all = new ArrayList<>(monsters);
        all.addAll(guards);
        if (leader != null) {
            all.add(leader);
        }
        for (LivingEntity m : all) {
            if (m instanceof Mob mob && (!(mob.getTarget() instanceof Player t) || !here.contains(t))) {
                mob.setTarget(nearest(m.getLocation(), here));
            }
        }
    }

    // ---- the leader --------------------------------------------------------

    private void bringLeader(List<Player> here) {
        leader = (Mob) spawn(place.leader(), here, true);
        bar.color(BossBar.Color.RED);
        for (Player p : here) {
            p.showTitle(Title.title(Component.text(place.leaderName(), NamedTextColor.RED), Component.text("Get away or raise a shield when he lifts his weapon", NamedTextColor.GRAY)));
            p.playSound(p, Sound.ENTITY_WITHER_SPAWN, 0.6f, 0.8f);
        }
    }

    private void leaderSecond(List<Player> here) {
        double part = leader.getHealth() / leader.getAttribute(Attribute.MAX_HEALTH).getValue();
        // Guards at two thirds and at one third. While they stand he is hard to hurt.
        if (guardCalls < 2 && part < (guardCalls == 0 ? 0.66 : 0.33)) {
            guardCalls++;
            for (int i = 0; i < 1 + here.size(); i++) {
                guards.add(spawn(place.monsters().get(ThreadLocalRandom.current().nextInt(place.monsters().size())), here, false));
            }
            guards.forEach(g -> g.setGlowing(true));
            monsters.removeAll(guards);
            tell(Component.text(place.leaderName() + " calls his guards. Beat the glowing ones first!", NamedTextColor.YELLOW));
        }
        bar.color(guarded() ? BossBar.Color.WHITE : BossBar.Color.RED);
        bar.name(Component.text(place.leaderName() + (guarded() ? " (guarded)" : ""), guarded() ? NamedTextColor.WHITE : NamedTextColor.RED));
        bar.progress((float) Math.clamp(part, 0, 1));
        Player p = nearest(leader.getLocation(), here);
        boolean reach = p != null && leader.getLocation().distanceSquared(p.getLocation()) < 25 && leader.hasLineOfSight(p);
        sinceReached = reach ? 0 : sinceReached + 1;
        if (sinceReached >= 8 && windup < 0) {
            sinceReached = 0;
            Location to = spot(here, 3);
            leader.getWorld().spawnParticle(Particle.PORTAL, leader.getLocation().add(0, 1, 0), 60, 0.5, 1, 0.5);
            leader.teleport(to);
            leader.getWorld().playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1, 0.6f);
        }
    }

    boolean guarded() {
        guards.removeIf(g -> !g.isValid());
        return !guards.isEmpty();
    }

    /** Every tick, for the one attack that needs exact timing. */
    void tick() {
        if (leader == null || !leader.isValid()) {
            return;
        }
        if (windup < 0) {
            if (--untilHeavy > 0) {
                return;
            }
            if (here(LEAVE).stream().noneMatch(p -> p.getLocation().distanceSquared(leader.getLocation()) < 49)) {
                untilHeavy = 20;
                return;
            }
            windup = 30;
            leader.setAI(false);
            leader.getWorld().playSound(leader.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 2, 1.4f);
        }
        Location at = leader.getLocation();
        if (windup % 5 == 0) {
            for (int i = 0; i < 40; i++) {
                double a = Math.PI * 2 * i / 40;
                at.getWorld().spawnParticle(Particle.DUST, at.clone().add(Math.cos(a) * 5, 0.2, Math.sin(a) * 5), 1, new Particle.DustOptions(Color.RED, 1.5f));
            }
            for (Player p : here(LEAVE)) {
                p.sendActionBar(Component.text("Heavy hit! Get out of the red ring or raise your shield", NamedTextColor.RED));
            }
        }
        if (windup-- > 0) {
            return;
        }
        windup = -1;
        untilHeavy = 140 - 10 * Math.min(5, danger.level());
        leader.setAI(true);
        at.getWorld().spawnParticle(Particle.EXPLOSION, at, 6, 2, 0.3, 2);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.8f);
        heavyNow = danger.heavy();
        try {
            for (Player p : here(LEAVE)) {
                Vector away = p.getLocation().toVector().subtract(at.toVector());
                if (away.getX() * away.getX() + away.getZ() * away.getZ() <= 25 && Math.abs(away.getY()) < 5) {
                    p.setNoDamageTicks(0);
                    p.damage(1, DamageSource.builder(DamageType.MOB_ATTACK).withDirectEntity(leader).withCausingEntity(leader).build());
                }
            }
        } finally {
            heavyNow = 0;
        }
    }

    double rawHit(LivingEntity by) {
        return heavyNow > 0 ? heavyNow : danger.heavy() * plugin.getConfig().getDouble(by == leader ? "leader-hit-share" : "monster-hit-share");
    }

    /** What a player's hit does to one of ours. */
    double hurt(LivingEntity target, double damage) {
        if (target != leader) {
            return damage;
        }
        // No single hit ends the fight, whatever a mace or a crystal manages.
        return Math.min(damage * (guarded() ? 0.25 : 1) * leaderShare, leader.getAttribute(Attribute.MAX_HEALTH).getValue() / 10);
    }

    // ---- monsters ------------------------------------------------------------

    private LivingEntity spawn(EntityType type, List<Player> here, boolean lead) {
        Location at = spot(here, lead ? 3 : 2);
        double health = (lead ? danger.leader() : danger.monster()) * (lead ? 1 + plugin.getConfig().getDouble("crew-health") * (here.size() - 1) : 1);
        if (lead) {
            leaderShare = Math.min(1, MOST_HEALTH / health);
        }
        Mob mob = (Mob) at.getWorld().spawn(at, type.getEntityClass(), false, e -> {
            Mob m = (Mob) e;
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.addScoreboardTag(HuntsPlugin.TAG);
            m.addScoreboardTag("beanbank_fair_hunts");
            attribute(m, Attribute.MAX_HEALTH, Math.min(MOST_HEALTH, health));
            m.setHealth(Math.min(MOST_HEALTH, health));
            attribute(m, Attribute.ARMOR, 0);
            attribute(m, Attribute.FOLLOW_RANGE, 48);
            // On hard, zombies would call in ordinary ones.
            attribute(m, Attribute.SPAWN_REINFORCEMENTS, 0);
            if (lead) {
                attribute(m, Attribute.SCALE, 1.4);
                attribute(m, Attribute.KNOCKBACK_RESISTANCE, 1);
                attribute(m, Attribute.MOVEMENT_SPEED, 0.3);
                m.customName(Component.text(place.leaderName(), NamedTextColor.RED));
                m.setCustomNameVisible(true);
            }
            if (m instanceof Ageable a) {
                a.setAdult();
            }
            if (m instanceof Zombie z) {
                z.setCanBreakDoors(false);
            }
            if (m instanceof PiglinAbstract p) {
                p.setImmuneToZombification(true);
            }
            m.setCanPickupItems(false);
            arm(m, lead);
        });
        if (!lead) {
            monsters.add(mob);
        }
        mob.setTarget(nearest(at, here));
        at.getWorld().spawnParticle(Particle.POOF, at.clone().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0.02);
        return mob;
    }

    private static void attribute(LivingEntity m, Attribute a, double value) {
        AttributeInstance i = m.getAttribute(a);
        if (i != null) {
            i.setBaseValue(value);
        }
    }

    private static void arm(Mob m, boolean lead) {
        EntityEquipment q = m.getEquipment();
        Material hand = switch (m.getType().getKey().getKey()) {
            case "skeleton", "stray", "bogged", "parched" -> Material.BOW;
            case "wither_skeleton" -> lead ? Material.NETHERITE_AXE : Material.STONE_SWORD;
            case "vindicator" -> Material.IRON_AXE;
            case "piglin_brute" -> Material.GOLDEN_AXE;
            case "zombified_piglin", "piglin" -> Material.GOLDEN_SWORD;
            default -> lead ? Material.NETHERITE_AXE : null;
        };
        if (hand != null) {
            q.setItemInMainHand(new ItemStack(hand));
        }
        q.setItemInMainHandDropChance(0);
    }

    /** Room to stand near someone in the crew, in sight if possible. Never makes new land. */
    private Location spot(List<Player> here, int high) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location hidden = null;
        for (int i = 0; i < 50; i++) {
            Player p = here.get(r.nextInt(here.size()));
            double a = r.nextDouble(Math.PI * 2);
            double far = r.nextDouble(4, 13);
            Location at = p.getLocation().add(Math.cos(a) * far, 0, Math.sin(a) * far);
            World w = at.getWorld();
            if (!w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue;
            }
            for (int dy = 4; dy >= -5; dy--) {
                Block floor = w.getBlockAt(at.getBlockX(), at.getBlockY() + dy - 1, at.getBlockZ());
                if (!stands(floor, high)) {
                    continue;
                }
                Location spot = floor.getLocation().add(0.5, 1, 0.5);
                Location eye = p.getEyeLocation();
                Vector way = spot.toVector().add(new Vector(0, 1.2, 0)).subtract(eye.toVector());
                if (w.rayTraceBlocks(eye, way, way.length(), FluidCollisionMode.NEVER, true) == null) {
                    return spot;
                }
                hidden = hidden == null ? spot : hidden;
            }
        }
        return hidden != null ? hidden : here.get(r.nextInt(here.size())).getLocation();
    }

    private static boolean stands(Block floor, int high) {
        if (!floor.isSolid() || floor.getType() == Material.MAGMA_BLOCK || floor.getType() == Material.CACTUS) {
            return false;
        }
        for (int y = 1; y <= high; y++) {
            Block b = floor.getRelative(0, y, 0);
            if (!b.isPassable() || b.isLiquid() || b.getType() == Material.FIRE || b.getType() == Material.POWDER_SNOW) {
                return false;
            }
        }
        return true;
    }

    // ---- the end ----------------------------------------------------------------

    /** True while the crew can go on. */
    boolean fell(Player p) {
        falls--;
        if (falls <= 0) {
            Bukkit.getScheduler().runTask(plugin, () -> lose("The crew fell too many times. The place is still there: try again when you are ready."));
            return false;
        }
        tell(Component.text(p.getName() + " fell. " + (falls == 1 ? "The next fall ends the hunt." : "The crew can still take " + (falls - 1) + (falls == 2 ? " more fall." : " more falls.")), NamedTextColor.RED));
        return true;
    }

    void lose(String why) {
        if (!over) {
            clean();
            tell(Component.text(why, NamedTextColor.RED));
        }
    }

    void win() {
        if (over) {
            return;
        }
        clean();
        int seconds = (int) ((System.currentTimeMillis() - begun) / 1000);
        plugin.won(this, seconds);
    }

    void clean() {
        over = true;
        monsters.forEach(LivingEntity::remove);
        guards.forEach(LivingEntity::remove);
        if (leader != null && !leader.isDead()) {
            leader.remove();
        }
        for (UUID id : seesBar) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.hideBossBar(bar);
            }
        }
        seesBar.clear();
        plugin.hunts.remove(this);
    }

    boolean ours(LivingEntity e) {
        return e == leader || monsters.contains(e) || guards.contains(e);
    }

    void left(Player p) {
        seesBar.remove(p.getUniqueId());
    }

    String status() {
        return "danger " + danger.level() + " in " + place.id() + ", " + (leader != null ? "leader " + Math.round(leader.getHealth()) + " health" + (guarded() ? ", guarded" : "")
                : "wave " + wave + ", " + (toSpawn + monsters.size()) + " monsters") + ", crew " + crew.size() + ", falls left " + (falls - 1);
    }
}
