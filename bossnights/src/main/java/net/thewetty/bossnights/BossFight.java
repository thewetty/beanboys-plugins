package net.thewetty.bossnights;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Display;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.inventory.ItemStack;
import net.thewetty.bossnights.Kind.Attack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** One boss night, from the countdown to the reward. */
final class BossFight {
    private static final int MAX_GUARDS = 8;
    private static final int SHIELD_LIMIT = 20 * 90;
    private static final Particle.DustOptions GREEN = new Particle.DustOptions(Color.fromRGB(140, 200, 60), 2.5f);
    private static final Particle.DustOptions PURPLE = new Particle.DustOptions(Color.fromRGB(150, 60, 220), 1.8f);

    private final long startedAt = System.currentTimeMillis();
    private final BossNightsPlugin plugin;
    private final FileConfiguration config;
    private final Location centre;
    private final World world;
    private final double radius;
    private final Component name;
    private final BossBar bar;
    private final Set<UUID> audience = new HashSet<>();
    private final Map<UUID, Double> damageBy = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final List<Mob> guards = new ArrayList<>();
    private final List<Mob> acolytes = new ArrayList<>();
    /** Running attack effects. Each gets its age in ticks and returns false when finished. */
    private final List<Effect> effects = new ArrayList<>();
    private final List<Mob> decoys = new ArrayList<>();
    private final Set<ItemDisplay> things = new HashSet<>();

    private final Kind kind;
    private Mob boss;
    private final Movement movement = new Movement();
    private int restTicks;
    /** True only while one of our own hits is being dealt. */
    private boolean striking;
    private BossLook look;
    private double damageFactor = 1;
    private int age;
    private int fightTicks;
    private int emptyTicks;
    private int nextAttack;
    private int busyUntil;
    private int shieldTicks;
    private int shieldsDone;
    private Attack last;
    private boolean over;
    private int endedAt;

    private static final class Effect {
        final IntPredicate step;
        int age;

        Effect(IntPredicate step) {
            this.step = step;
        }
    }

    BossFight(BossNightsPlugin plugin, Kind kind, Location centre) {
        this.kind = kind;
        this.plugin = plugin;
        this.config = plugin.getConfig();
        this.centre = centre.toBlockLocation().add(0.5, 0, 0.5);
        this.world = centre.getWorld();
        this.radius = Math.clamp(config.getDouble("arena-radius", 32), 16, 64);
        this.name = Component.text(kind.title, kind.colour, TextDecoration.BOLD);
        // Purple, because the day counter's pack makes green bars invisible.
        this.bar = BossBar.bossBar(name, 0f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
        Bukkit.broadcast(name.append(Component.text(" is rising at " + centre.getBlockX() + ", " + centre.getBlockY() + ", "
                + centre.getBlockZ() + " in " + where() + ". Gather your gear!", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
        rupert(kind.intro);
        world.playSound(this.centre, Sound.BLOCK_END_PORTAL_SPAWN, SoundCategory.HOSTILE, 1.5f, 0.6f);
    }

    private String where() {
        return switch (world.getEnvironment()) {
            case NETHER -> "the Nether";
            case THE_END -> "the End";
            default -> "the Overworld";
        };
    }

    // ---- who is in the fight -------------------------------------------

    boolean inArena(Location at) {
        if (at.getWorld() != world || Math.abs(at.getY() - centre.getY()) > 24) {
            return false;
        }
        double dx = at.getX() - centre.getX();
        double dz = at.getZ() - centre.getZ();
        return dx * dx + dz * dz <= radius * radius;
    }

    boolean isFighter(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && inArena(p.getLocation());
    }

    private List<Player> fighters() {
        return world.getPlayers().stream().filter(this::isFighter).collect(Collectors.toCollection(ArrayList::new));
    }

    boolean owns(Entity e) {
        return e == boss || isHelper(e);
    }

    boolean isBoss(Entity e) {
        return boss != null && e == boss;
    }

    boolean isHelper(Entity e) {
        return e instanceof Mob m && (guards.contains(m) || acolytes.contains(m));
    }

    boolean isOver() {
        return over;
    }

    /** From the boss rising until 30 seconds after the end. */
    boolean coversDeaths() {
        return boss != null && (!over || Bukkit.getCurrentTick() - endedAt < 600);
    }

    boolean shielded() {
        return shieldTicks > 0;
    }

    // ---- main loop -----------------------------------------------------

    void tick() {
        if (over) {
            return;
        }
        age++;
        if (age % 10 == 1) {
            updateAudience();
        }
        if (boss == null) {
            countdown();
            return;
        }
        if (restTicks > 0) {
            rest();
            return;
        }
        if (boss.isDead()) {
            // The death event normally ends the fight first.
            win();
            return;
        }
        if (!boss.isValid()) {
            giveUp("The boss faded away.");
            return;
        }
        fightTicks++;
        List<Player> fighters = fighters();
        emptyTicks = fighters.isEmpty() ? emptyTicks + 1 : 0;
        if (emptyTicks > 20 * config.getInt("empty-seconds", 45)) {
            giveUp(kind.giveUpLine);
            return;
        }
        if (fightTicks > 20 * 60 * config.getInt("time-limit-minutes", 20)) {
            giveUp(kind.giveUpLine);
            return;
        }
        look.tick(age);
        bar.progress((float) Math.clamp(boss.getHealth() / maxHealth(), 0, 1));
        keepInside();
        runEffects();
        guards.removeIf(g -> !g.isValid());
        if (age % 10 == 0) {
            retarget(fighters);
        }
        if (shielded()) {
            shieldTick(fighters);
        } else if (shieldsDone < 2 && boss.getHealth() <= maxHealth() * (2 - shieldsDone) / 3.0
                && (age >= busyUntil || kind != Kind.HOLLOW)) {
            // Long attacks would let a strong group skip the shield, so it cuts them short.
            busyUntil = age;
            raiseShield(fighters);
        } else if (age >= nextAttack && age >= busyUntil && !fighters.isEmpty()) {
            attack(fighters);
        }
        if (kind.speed == 0) {
            boss.setAware(!shielded() && age >= busyUntil);
        } else {
            movement.tick(!shielded() && age >= busyUntil);
        }
    }

    private void updateAudience() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean inside = inArena(p.getLocation());
            if (inside && audience.add(p.getUniqueId())) {
                p.showBossBar(bar);
                if (config.getBoolean("dusk-sky", true) && world.getEnvironment() == World.Environment.NORMAL) {
                    p.setPlayerTime(kind == Kind.HOLLOW ? 12600 : 12000, false);
                }
            } else if (!inside && audience.remove(p.getUniqueId())) {
                release(p);
            }
        }
    }

    private void release(Player p) {
        p.hideBossBar(bar);
        p.resetPlayerTime();
    }

    void forget(Player p) {
        if (audience.remove(p.getUniqueId())) {
            release(p);
        }
    }

    private void runEffects() {
        for (Effect e : List.copyOf(effects)) {
            if (over) {
                return;
            }
            if (!e.step.test(e.age++)) {
                effects.remove(e);
            }
        }
    }

    /** Runs one part of an attack every tick, starting with 0, until it returns false. */
    private void play(IntPredicate step) {
        effects.add(new Effect(step));
    }

    private void retarget(List<Player> fighters) {
        List<Mob> mobs = new ArrayList<>(guards);
        if (kind.speed == 0) {
            mobs.add(boss);
        }
        for (Mob m : mobs) {
            if (m.getTarget() instanceof Player p && isFighter(p)) {
                continue;
            }
            m.setTarget(fighters.stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(m.getLocation()))).orElse(null));
        }
    }

    /** Brings the boss back if he is lured away, falls in a hole or lands in water. */
    private void keepInside() {
        if (age % 10 != 0) {
            return;
        }
        Location at = boss.getLocation();
        double dx = at.getX() - centre.getX();
        double dz = at.getZ() - centre.getZ();
        double far = radius - 4;
        if (dx * dx + dz * dz > far * far || Math.abs(at.getY() - centre.getY()) > 12 || boss.isInWater() || boss.isInLava()) {
            burst(at, 40);
            look.teleport(centre);
            burst(centre, 40);
            sound(centre, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f);
        }
        for (Mob g : guards) {
            if (!inArena(g.getLocation())) {
                g.teleport(centre);
            }
        }
    }

    // ---- arrival -------------------------------------------------------

    private void countdown() {
        int total = 20 * Math.clamp(config.getInt("countdown-seconds", 30), 3, 600);
        int left = total - age;
        bar.progress(Math.clamp((float) age / total, 0f, 1f));
        if (age % 4 == 0) {
            double turn = age * 0.05;
            for (int i = 0; i < 5; i++) {
                double a = turn + i * 2 * Math.PI / 5;
                double b = turn + (i + 2) * 2 * Math.PI / 5;
                // A turning five-pointed star inside a ring.
                for (double t = 0; t < 1; t += 0.12) {
                    dust(centre.clone().add(5 * (Math.cos(a) * (1 - t) + Math.cos(b) * t), 0.2,
                            5 * (Math.sin(a) * (1 - t) + Math.sin(b) * t)), PURPLE);
                }
            }
            ring(centre, 5, Particle.SOUL_FIRE_FLAME, 24);
        }
        if (left > 0) {
            if (left % 20 == 0 && left <= 100) {
                Component number = Component.text(left / 20, NamedTextColor.LIGHT_PURPLE);
                forAudience(p -> p.showTitle(Title.title(number, Component.empty(), times(0, 15, 5))));
                sound(centre, Sound.BLOCK_BELL_RESONATE, 0.6f);
            }
            return;
        }
        spawnBoss();
    }

    private void spawnBoss() {
        if (world.getDifficulty() == Difficulty.PEACEFUL) {
            giveUp("The boss can't appear on Peaceful difficulty.");
            return;
        }
        int players = Math.max(1, fighters().size());
        double wanted = Math.max(20, config.getDouble("health.base", 300) + players * config.getDouble("health.per-player", 200));
        // The game caps health at 1024, so a bigger boss takes less from each hit instead.
        double health = Math.min(1024, wanted);
        damageFactor = health / wanted;
        boss = Bodies.spawn(kind, centre, name, health, forDifficulty(config.getDouble("damage.melee", 11)), config);
        if (!boss.isValid()) {
            boss = null;
            giveUp("Something stopped the boss from appearing here.");
            return;
        }
        boss.setHealth(maxHealth());
        // Everyone's hits count, even at the same moment.
        boss.setMaximumNoDamageTicks(0);
        look = new BossLook(boss, kind);
        // Nobody gets bitten the moment he appears.
        movement.nextSwing = age + 60;
        nextAttack = age + 80;
        busyUntil = age + 30;
        world.strikeLightningEffect(centre);
        burst(centre, 120);
        sound(centre, kind == Kind.HOLLOW ? Sound.ENTITY_WITHER_SPAWN : kind.voice, kind.voicePitch);
        forAudience(p -> p.showTitle(Title.title(name, Component.text(kind.subtitle, NamedTextColor.GRAY), times(10, 50, 20))));
    }

    private static void set(LivingEntity e, Attribute a, double value) {
        var at = e.getAttribute(a);
        if (at != null) {
            at.setBaseValue(value);
        }
    }

    private double maxHealth() {
        return boss.getAttribute(Attribute.MAX_HEALTH).getValue();
    }

    // ---- attacks -------------------------------------------------------

    private void attack(List<Player> fighters) {
        List<Attack> choices = new ArrayList<>(kind.attacks);
        if (shieldsDone >= 1) {
            choices.addAll(kind.laterAttacks);
        }
        if (guards.size() >= MAX_GUARDS / 2) {
            choices.remove(Attack.GUARDS);
        }
        choices.remove(last);
        last = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
        use(last, fighters);
        nextAttack = age + 130 - 25 * shieldsDone;
    }

    /** For tests: starts a named attack right now. */
    boolean force(String attack) {
        if (boss == null || fighters().isEmpty()) {
            return false;
        }
        use(Attack.valueOf(attack.toUpperCase(Locale.ROOT)), fighters());
        nextAttack = age + 200;
        return true;
    }

    private void use(Attack attack, List<Player> fighters) {
        if (kind.hints.containsKey(attack)) {
            hint(kind.hints.get(attack));
        }
        if (kind != Kind.HOLLOW) {
            sound(boss.getLocation(), kind.voice, kind.voicePitch);
            Player near = nearest(boss.getLocation());
            if (near != null) {
                movement.face(near.getLocation().toVector().subtract(boss.getLocation().toVector()));
            }
        }
        switch (attack) {
            case SLAM -> slam();
            case ORBS -> orbs(fighters);
            case STEP -> shadowStep(fighters);
            case GUARDS -> summonGuards(2 + fighters.size() / 2);
            case RAIN -> soulRain(fighters);
            case ZOOMIES -> zoomies(fighters);
            case GAS -> gas();
            case DECOYS -> decoys(fighters);
            case SUCTION -> suction();
            case LASERS -> lasers();
        }
    }

    /** A ring runs outwards along the ground. Jump over it. */
    private void slam() {
        busyUntil = age + 60;
        Location at = boss.getLocation();
        sound(at, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.8f);
        Set<UUID> hit = new HashSet<>();
        play(t -> {
            if (t < 26) {
                if (t % 3 == 0) {
                    ring(at, 3.2, Particle.CRIT, 30);
                }
                return true;
            }
            if (t == 26) {
                boss.swingMainHand();
                sound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f);
                sound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 0.6f);
            }
            double r = 2.5 + (t - 26) * 0.5;
            ring(at, r, Particle.SOUL_FIRE_FLAME, (int) (r * 7));
            for (Player p : fighters()) {
                double dx = p.getX() - at.getX();
                double dz = p.getZ() - at.getZ();
                double feet = Math.abs(p.getY() - at.getY());
                if (feet < 4 && Math.abs(Math.sqrt(dx * dx + dz * dz) - r) < 0.7 && !inAir(p) && hit.add(p.getUniqueId())) {
                    hurt(p, "slam", 5);
                    p.setVelocity(p.getVelocity().setY(0.55));
                }
            }
            return r < 15;
        });
    }

    /** Works from blocks under the player rather than what their game claims. */
    private static boolean inAir(Player p) {
        return !p.isInWater() && !p.isClimbing()
                && under(p).noneMatch(b -> b.getBoundingBox().getMaxY() > p.getY() - 0.12 && !b.isPassable());
    }

    private static java.util.stream.Stream<org.bukkit.block.Block> under(Player p) {
        var box = p.getBoundingBox();
        List<org.bukkit.block.Block> under = new ArrayList<>();
        for (double x : new double[] {box.getMinX(), box.getMaxX()}) {
            for (double z : new double[] {box.getMinZ(), box.getMaxZ()}) {
                under.add(new Location(p.getWorld(), x, p.getY() - 0.12, z).getBlock());
            }
        }
        return under.stream();
    }

    /** Slow homing souls. Dodge them or put a wall in the way. */
    private void orbs(List<Player> fighters) {
        busyUntil = age + 30;
        sound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_ATTACK, 0.7f);
        int count = Math.min(12, Math.max(3 + shieldsDone, fighters.size() + shieldsDone));
        for (int i = 0; i < count; i++) {
            Player target = fighters.get(i % fighters.size());
            double a = i * 2 * Math.PI / count;
            Location at = boss.getLocation().add(Math.cos(a) * 2.5, kind.height * 0.72, Math.sin(a) * 2.5);
            ItemDisplay thing = thrown(at);
            Vector velocity = new Vector(Math.cos(a) * 0.3, 0.2, Math.sin(a) * 0.3);
            int wait = 12 + i * 5;
            play(t -> {
                if (thing != null) {
                    thing.teleport(at);
                    world.spawnParticle(kind.trail, at, 1, 0.1, 0.1, 0.1, 0, null, true);
                } else {
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 3, 0.12, 0.12, 0.12, 0.005, null, true);
                    dust(at, PURPLE);
                }
                if (t < wait) {
                    return true;
                }
                if (t == wait) {
                    sound(at, Sound.ENTITY_BLAZE_SHOOT, 0.6f);
                }
                if (isFighter(target) && t < wait + 45) {
                    Vector to = target.getLocation().add(0, 1, 0).toVector().subtract(at.toVector());
                    if (to.lengthSquared() > 0.01) {
                        velocity.multiply(0.86).add(to.normalize().multiply(0.075));
                    }
                }
                double speed = velocity.length();
                if (t > wait + 90 || speed < 0.01) {
                    return drop(thing);
                }
                if (world.rayTraceBlocks(at, velocity, speed) != null) {
                    world.spawnParticle(Particle.SOUL, at, 8, 0.2, 0.2, 0.2, 0.02, null, true);
                    return drop(thing);
                }
                at.add(velocity);
                for (Player p : fighters()) {
                    if (p.getBoundingBox().expand(0.35).contains(at.toVector())) {
                        hurt(p, "orb", 4);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
                        world.spawnParticle(Particle.SOUL, at, 12, 0.3, 0.3, 0.3, 0.04, null, true);
                        return drop(thing);
                    }
                }
                return true;
            });
        }
    }

    /** Sinks into the ground and comes up under the player who is farthest away. */
    private void shadowStep(List<Player> fighters) {
        Player target = fighters.stream()
                .max(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(boss.getLocation()))).orElseThrow();
        busyUntil = age + 60;
        Location[] mark = {null};
        sound(boss.getLocation(), Sound.ENTITY_ENDERMAN_STARE, 0.5f);
        play(t -> {
            Location at = boss.getLocation();
            // The circle follows for a moment, then stays put for a full second.
            if (t <= 18) {
                Location floor = isFighter(target) ? Arena.ground(target.getLocation()) : null;
                if (floor != null && inArena(floor) && Arena.fits(floor, Arena.BOSS_HEADROOM, kind.halfWidth)) {
                    mark[0] = floor;
                }
                world.spawnParticle(Particle.LARGE_SMOKE, at, 12, 0.8, 1.5, 0.8, 0.02, null, true);
            }
            if (mark[0] == null) {
                return t < 18;
            }
            if (t % 3 == 0) {
                ring(mark[0], 3.5, Particle.FLAME, 40);
            }
            if (t < 40) {
                return true;
            }
            burst(at, 60);
            Location to = mark[0].clone();
            to.setYaw(at.getYaw());
            look.teleport(to);
            burst(to, 80);
            sound(to, Sound.ENTITY_GENERIC_EXPLODE, 0.9f);
            for (Player p : fighters()) {
                if (near(p, to, 3.7)) {
                    hurt(p, "shadow-step", 7);
                    Vector away = p.getLocation().toVector().subtract(to.toVector()).setY(0);
                    p.setVelocity((away.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : away.normalize()).multiply(0.7).setY(0.5));
                }
            }
            return false;
        });
    }

    /** Pillars of soul fire fall on marked circles. Only particles, so nothing burns. */
    private void soulRain(List<Player> fighters) {
        sound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.8f);
        for (int wave = 0; wave < 3; wave++) {
            int wait = wave * 16;
            for (Player target : fighters) {
                Location[] mark = {null};
                ItemDisplay[] falling = {null};
                play(t -> {
                    if (t < wait) {
                        return true;
                    }
                    if (t == wait) {
                        mark[0] = isFighter(target) ? Arena.ground(target.getLocation()) : null;
                    }
                    if (mark[0] == null) {
                        return false;
                    }
                    if (t % 4 == 0) {
                        ring(mark[0], 2, Particle.FLAME, 24);
                    }
                    if (kind.thrown != null) {
                        Location high = mark[0].clone().add(0, 9 - 9 * Math.pow((t - wait) / 26.0, 2), 0);
                        if (falling[0] == null) {
                            falling[0] = thrown(high);
                        }
                        falling[0].teleport(high);
                    }
                    if (t < wait + 26) {
                        return true;
                    }
                    for (double y = 0; y < 8 && kind == Kind.HOLLOW; y += 0.4) {
                        world.spawnParticle(Particle.SOUL_FIRE_FLAME, mark[0].clone().add(0, y, 0), 3, 0.5, 0.1, 0.5, 0.01, null, true);
                    }
                    if (kind == Kind.HOLLOW) {
                        sound(mark[0], Sound.ITEM_TRIDENT_THUNDER, 1.6f);
                    } else {
                        drop(falling[0]);
                        world.spawnParticle(kind.trail, mark[0].clone().add(0, 0.4, 0), 50, 0.9, 0.3, 0.9, 0.1, null, true);
                        sound(mark[0], Sound.BLOCK_GLASS_BREAK, 0.8f);
                    }
                    for (Player p : fighters()) {
                        if (near(p, mark[0], 2.2)) {
                            hurt(p, "soul-rain", 5);
                        }
                    }
                    return false;
                });
            }
        }
    }

    /** Marks a line, then runs down it. Twice more once he is worked up. */
    private void zoomies(List<Player> fighters) {
        int runs = 1 + shieldsDone;
        int each = 40;
        busyUntil = age + runs * each + 10;
        Location[] from = {null};
        Vector[] way = {null};
        Set<UUID> hit = new HashSet<>();
        play(t -> {
            int step = t % each;
            if (step == 0) {
                List<Player> now = fighters();
                if (t / each >= runs || now.isEmpty()) {
                    return false;
                }
                hit.clear();
                Player target = now.get(ThreadLocalRandom.current().nextInt(now.size()));
                from[0] = boss.getLocation();
                way[0] = target.getLocation().toVector().subtract(from[0].toVector()).setY(0);
                way[0] = way[0].lengthSquared() < 0.01 ? new Vector(1, 0, 0) : way[0].normalize();
                sound(from[0], kind.voice, kind.voicePitch + 0.3f);
            }
            movement.face(way[0]);
            if (step < 20) {
                if (step % 4 == 0) {
                    Vector side = new Vector(-way[0].getZ(), 0, way[0].getX()).multiply(kind.halfWidth);
                    for (double d = 0; d < 20; d += 0.8) {
                        for (int s = -1; s <= 1; s += 2) {
                            Location at = from[0].clone().add(way[0].clone().multiply(d)).add(side.clone().multiply(s)).add(0, 0.2, 0);
                            world.spawnParticle(Particle.FLAME, at, 1, 0, 0, 0, 0, null, true);
                        }
                    }
                }
                return true;
            }
            if (step < 34) {
                boss.setVelocity(way[0].clone().multiply(1.35).setY(boss.isOnGround() ? 0 : -0.3));
                world.spawnParticle(Particle.CLOUD, boss.getLocation().add(0, 0.3, 0), 4, 0.8, 0.2, 0.8, 0.02, null, true);
                for (Player p : fighters()) {
                    if (near(p, boss.getLocation(), kind.halfWidth + 0.7) && hit.add(p.getUniqueId())) {
                        hurt(p, "zoomies", 6);
                        p.setVelocity(way[0].clone().multiply(0.8).setY(0.5));
                    }
                }
            } else {
                boss.setVelocity(new Vector(0, -0.1, 0));
            }
            return true;
        });
    }

    /** The usual suspect. */
    private void gas() {
        busyUntil = age + 25;
        Location at = boss.getLocation();
        if (ThreadLocalRandom.current().nextBoolean()) {
            rupert("My sensors detect a biological incident. The usual suspect.");
        }
        sound(at, Sound.ENTITY_PUFFER_FISH_BLOW_UP, 0.5f);
        play(t -> {
            double r = Math.min(7, 2 + t * 0.12);
            if (t % 4 == 0) {
                world.spawnParticle(Particle.SNEEZE, at.clone().add(0, 1, 0), 40, r * 0.5, 0.6, r * 0.5, 0.01, null, true);
                world.spawnParticle(Particle.DUST, at.clone().add(0, 1, 0), 40, r * 0.5, 0.6, r * 0.5, 0, GREEN, true);
            }
            if (t >= 30 && t % 20 == 10) {
                for (Player p : fighters()) {
                    if (near(p, at, r)) {
                        hurt(p, "gas", 2);
                    }
                }
            }
            return t < 160;
        });
    }

    /** A crowd of copies. They vanish when hit, or when they bop someone. */
    private void decoys(List<Player> fighters) {
        busyUntil = age + 15;
        int count = Math.min(6, 3 + shieldsDone);
        double start = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
        List<Mob> copies = new ArrayList<>();
        Location was = boss.getLocation();
        burst(was, 60);
        for (int i = 0; i <= count; i++) {
            Location at = spot(9, start + i * 2 * Math.PI / (count + 1));
            burst(at, 25);
            if (i == 0) {
                look.teleport(at);
            } else {
                Mob copy = Bodies.decoy(kind, at, name);
                copies.add(copy);
                guards.add(copy);
                decoys.add(copy);
            }
        }
        sound(was, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f);
        play(t -> {
            for (Mob copy : copies) {
                if (!copy.isValid()) {
                    continue;
                }
                Player target = nearest(copy.getLocation());
                if (target == null || t > 180) {
                    burst(copy.getLocation(), 10);
                    copy.remove();
                    continue;
                }
                movement.walk(copy, target.getLocation(), 0.2);
                if (t > 15 && near(target, copy.getLocation(), 2.0)) {
                    hurt(target, "decoy", 3);
                    burst(copy.getLocation(), 15);
                    copy.remove();
                }
            }
            return copies.stream().anyMatch(Entity::isValid);
        });
    }

    /** Pulls everyone towards him. Sprinting away beats it. */
    private void suction() {
        int length = 80;
        busyUntil = age + length + 10;
        play(t -> {
            Location at = boss.getLocation();
            if (t % 10 == 0) {
                sound(at, Sound.ENTITY_BREEZE_INHALE, 0.6f);
            }
            for (int i = 0; i < 10; i++) {
                double a = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
                double r = 4 + ThreadLocalRandom.current().nextDouble(10);
                // With a count of 0 the offsets are a direction, so the dust flies inwards.
                world.spawnParticle(Particle.CLOUD, at.clone().add(Math.cos(a) * r, 0.6, Math.sin(a) * r), 0,
                        -Math.cos(a), 0, -Math.sin(a), r * 0.07, null, true);
            }
            if (t < 15) {
                return true;
            }
            for (Player p : fighters()) {
                Vector to = at.toVector().subtract(p.getLocation().toVector()).setY(0);
                double d = to.length();
                if (d > 16 || d < 0.1) {
                    continue;
                }
                if (d < kind.halfWidth + 0.6) {
                    if (t % 10 == 0) {
                        hurt(p, "suction", 5);
                        p.setVelocity(to.normalize().multiply(-1.1).setY(0.5));
                    }
                } else if (t % 2 == 0) {
                    p.setVelocity(p.getVelocity().add(to.multiply(0.085 / d)));
                }
            }
            return t < length;
        });
    }

    /** Two low beams sweep round from his eyes. Jump over them. */
    private void lasers() {
        int length = 130;
        busyUntil = age + length;
        double start = Math.toRadians(boss.getYaw() + 90);
        Location at = boss.getLocation();
        play(t -> {
            double turn = start + Math.max(0, t - 25) * 0.045;
            movement.face(new Vector(Math.cos(turn), 0, Math.sin(turn)));
            for (int beam = 0; beam < 2; beam++) {
                double a = turn + beam * Math.PI;
                for (double d = kind.halfWidth; d < 15 && t % 2 == 0; d += 0.7) {
                    world.spawnParticle(Particle.FLAME, at.clone().add(Math.cos(a) * d, 0.35, Math.sin(a) * d), 1, 0, 0, 0, 0, null, true);
                }
                if (t < 25) {
                    continue;
                }
                for (Player p : fighters()) {
                    double dx = p.getX() - at.getX();
                    double dz = p.getZ() - at.getZ();
                    double along = dx * Math.cos(a) + dz * Math.sin(a);
                    double off = Math.abs(dz * Math.cos(a) - dx * Math.sin(a));
                    if (along > 1 && along < 15 && off < 0.45 && Math.abs(p.getY() - at.getY()) < 0.75) {
                        hurt(p, "laser", 4);
                    }
                }
            }
            return t < length;
        });
    }

    private Player nearest(Location at) {
        return fighters().stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(at))).orElse(null);
    }

    /** Walks the bosses whose own mob would never pick a fight, and swings their paws. */
    private final class Movement {
        private int nextSwing;
        private int stuck;

        void tick(boolean free) {
            if (!free) {
                if (effects.isEmpty() || shielded()) {
                    boss.setVelocity(new Vector(0, Math.min(0, boss.getVelocity().getY()), 0));
                }
                return;
            }
            Player target = nearest(boss.getLocation());
            if (target == null) {
                return;
            }
            Location was = boss.getLocation();
            double reach = kind.halfWidth + 1.4;
            if (near(target, was, reach)) {
                stuck = 0;
                face(target.getLocation().toVector().subtract(was.toVector()));
                if (age >= nextSwing) {
                    nextSwing = age + 25;
                    boss.swingMainHand();
                    sound(was, kind.voice, kind.voicePitch + 0.2f);
                    striking = true;
                    target.damage(forDifficulty(config.getDouble("damage.melee", 11)),
                            DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(boss).withDirectEntity(boss).build());
                    striking = false;
                }
                return;
            }
            walk(boss, target.getLocation(), kind.speed);
            double vx = boss.getX() - lastX;
            double vz = boss.getZ() - lastZ;
            stuck = vx * vx + vz * vz < 0.0009 ? stuck + 1 : 0;
            lastX = boss.getX();
            lastZ = boss.getZ();
            if (stuck > 40) {
                // Something is in the way, so jump past it.
                stuck = 0;
                shadowStep(fighters());
            }
        }

        private double lastX;
        private double lastZ;

        void face(Vector way) {
            turn(boss, way);
        }

        void walk(Mob mob, Location to, double speed) {
            Vector way = to.toVector().subtract(mob.getLocation().toVector()).setY(0);
            if (way.lengthSquared() < 0.01) {
                return;
            }
            turn(mob, way);
            mob.setVelocity(way.normalize().multiply(speed).setY(mob.isOnGround() ? -0.08 : Math.max(-0.6, mob.getVelocity().getY())));
        }

        private void turn(Mob mob, Vector way) {
            float yaw = (float) Math.toDegrees(Math.atan2(-way.getX(), way.getZ()));
            if (mob == boss) {
                look.face(yaw);
            }
            mob.setRotation(yaw, 0);
            mob.setBodyYaw(yaw);
        }
    }

    private ItemDisplay thrown(Location at) {
        if (kind.thrown == null) {
            return null;
        }
        ItemDisplay d = world.spawn(at, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setItemStack(new ItemStack(kind.thrown));
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTeleportDuration(1);
            e.setTransformationMatrix(new org.joml.Matrix4f().scale(1.3f));
        });
        things.add(d);
        return d;
    }

    /** Removes a thrown thing. Always false, so an effect can end with it. */
    private boolean drop(ItemDisplay thing) {
        if (thing != null) {
            thing.remove();
            things.remove(thing);
        }
        return false;
    }

    private void clearEffects() {
        effects.clear();
        things.forEach(Entity::remove);
        things.clear();
        decoys.forEach(Entity::remove);
        decoys.clear();
    }

    private static boolean near(Player p, Location at, double r) {
        double dx = p.getX() - at.getX();
        double dz = p.getZ() - at.getZ();
        double dy = p.getY() - at.getY();
        return dx * dx + dz * dz <= r * r && dy > -2 && dy < 4;
    }

    private void summonGuards(int count) {
        sound(boss.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.6f);
        for (int i = 0; i < count && guards.size() < MAX_GUARDS; i++) {
            Location at = spot(6 + ThreadLocalRandom.current().nextDouble(4), ThreadLocalRandom.current().nextDouble(2 * Math.PI));
            burst(at, 15);
            if (kind == Kind.SUCKALOT) {
                guards.add(Bodies.dustBunny(at, forDifficulty(4)));
                continue;
            }
            guards.add(world.spawn(at, WitherSkeleton.class, g -> {
                g.setPersistent(false);
                g.setRemoveWhenFarAway(false);
                g.setCanPickupItems(false);
                g.customName(Component.text("Hollow Guard", NamedTextColor.GRAY));
                set(g, Attribute.SCALE, 0.8);
                set(g, Attribute.MAX_HEALTH, 24);
                g.setHealth(24);
                set(g, Attribute.ATTACK_DAMAGE, forDifficulty(4));
                set(g, Attribute.FOLLOW_RANGE, 64);
                Gear.dressGuard(g);
            }));
        }
    }

    /** Safe ground around the middle of the arena, or the middle itself. */
    private Location spot(double distance, double angle) {
        Location floor = Arena.ground(centre.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance));
        return floor != null && Arena.fits(floor, 3, 0.5) ? floor : centre.clone();
    }

    // ---- shield --------------------------------------------------------

    private void raiseShield(List<Player> fighters) {
        shieldsDone++;
        shieldTicks = 1;
        clearEffects();
        look.teleport(centre);
        look.shield(true);
        sound(centre, Sound.BLOCK_BEACON_ACTIVATE, 0.6f);
        int count = Math.min(6, 2 + shieldsDone + fighters.size() / 3);
        double start = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
        for (int i = 0; i < count; i++) {
            Location at = spot(11, start + i * 2 * Math.PI / count);
            at.setDirection(centre.toVector().subtract(at.toVector()).setY(0.001));
            burst(at, 20);
            acolytes.add(Bodies.keeper(kind, at));
        }
        forAudience(p -> p.showTitle(Title.title(Component.empty(),
                Component.text(kind.keeperTitle, NamedTextColor.LIGHT_PURPLE), times(5, 60, 15))));
        rupert(kind.shieldLine);
        if (kind.attacks.contains(Attack.GUARDS) || kind.laterAttacks.contains(Attack.GUARDS)) {
            summonGuards(1 + fighters.size() / 2);
        }
    }

    private void shieldTick(List<Player> fighters) {
        shieldTicks++;
        acolytes.removeIf(a -> !a.isValid());
        if (shieldTicks % 8 == 0) {
            Location chest = boss.getLocation().add(0, kind.height * 0.55, 0);
            for (Mob a : acolytes) {
                Vector from = a.getLocation().add(0, a.getHeight() * 0.8, 0).toVector();
                Vector way = chest.toVector().subtract(from);
                for (double t = 0; t < 1; t += 0.07) {
                    world.spawnParticle(Particle.END_ROD, from.clone().add(way.clone().multiply(t)).toLocation(world), 1, 0, 0, 0, 0, null, true);
                }
            }
        }
        if (shieldTicks % 120 == 0 && !fighters.isEmpty()) {
            hint("Keep moving!");
            soulRain(fighters);
        }
        // If an acolyte can't be reached, the shield still runs out.
        if (acolytes.isEmpty() || shieldTicks > SHIELD_LIMIT) {
            shieldTicks = 0;
            acolytes.forEach(Entity::remove);
            acolytes.clear();
            look.shield(false);
            nextAttack = age + 100;
            busyUntil = age + 60;
            sound(boss.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.6f);
            sound(boss.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.5f);
            burst(boss.getLocation(), 60);
            hint("His shield is down. Strike now!");
        }
    }

    // ---- damage --------------------------------------------------------

    private void hurt(Player p, String key, double fallback) {
        double amount = config.getDouble("damage." + key, fallback);
        if (amount <= 0) {
            return;
        }
        // This type ignores armour, so nobody is one-shot or untouchable because of their gear.
        striking = true;
        p.damage(forDifficulty(amount), DamageSource.builder(DamageType.SONIC_BOOM)
                .withCausingEntity(boss).withDirectEntity(boss).build());
        striking = false;
    }

    /** Undoes the game's Easy and Hard adjustment, so the config numbers mean what they say. */
    private double forDifficulty(double amount) {
        return switch (world.getDifficulty()) {
            case HARD -> amount / 1.5;
            case EASY -> amount <= 2 ? amount : (amount - 1) * 2;
            default -> amount;
        };
    }

    /** The most of one hit that may count, so a single huge blow can't end the night. */
    double limitHit(double damage) {
        return Math.min(damage * damageFactor, maxHealth() * 0.08);
    }

    boolean striking() {
        return striking;
    }

    /** Pets are never killed. The last hit tires them out instead. */
    boolean finishes(double damage) {
        return kind.pet() && damage >= boss.getHealth();
    }

    boolean resting() {
        return restTicks > 0;
    }

    Kind kind() {
        return kind;
    }

    boolean touchIsHarmless(Entity e) {
        return e == boss || acolytes.contains(e);
    }

    boolean walksItself() {
        return kind.speed == 0;
    }

    void recordHit(Player p, double damage) {
        damageBy.merge(p.getUniqueId(), damage, Double::sum);
        names.put(p.getUniqueId(), p.getName());
    }

    // ---- endings -------------------------------------------------------

    void win() {
        if (over || restTicks > 0) {
            return;
        }
        Location at = boss.getLocation();
        // Fighters who helped but just died or stepped out still get their reward.
        Map<UUID, Double> ranked = damageBy.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
        List<String> heroes = ranked.keySet().stream().map(names::get).toList();
        burst(at, 200);
        if (!kind.pet()) {
            world.strikeLightningEffect(at);
        }
        sound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        if (!kind.pet()) {
            sound(at, Sound.ENTITY_WITHER_DEATH, 0.7f);
        }
        forAudience(p -> p.showTitle(Title.title(Component.text("VICTORY", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text(kind.pet() ? kind.title + " is all tired out" : kind.title + " has fallen", NamedTextColor.GRAY), times(10, 70, 30))));
        rupert(kind.winLine);
        if (kind.pet() && !boss.isDead()) {
            settleDown();
        } else {
            end();
        }
        if (heroes.isEmpty()) {
            return;
        }
        double total = ranked.values().stream().mapToDouble(Double::doubleValue).sum();
        Component line = name.append(Component.text(kind.pet() ? " was tired out by " : " was defeated by ", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false));
        String list = ranked.entrySet().stream()
                .map(e -> names.get(e.getKey()) + " (" + Math.round(100 * e.getValue() / total) + "%)").collect(Collectors.joining(", "));
        Bukkit.broadcast(line.append(Component.text(list + "!", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, false)));
        String date = LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.US));
        for (UUID id : ranked.keySet()) {
            List<ItemStack> prizes = new ArrayList<>(List.of(Trophy.of(kind, date, names.get(id), heroes)));
            if (config.getBoolean("reward.special-loot", true)) {
                prizes.addAll(Loot.roll(kind));
            }
            reward(Bukkit.getPlayer(id), at, prizes);
            plugin.companions().unlock(id, kind);
            pay(id);
        }
    }

    /** The pet sits down, pleased with himself, before he goes. */
    private void settleDown() {
        restTicks = 1;
        clearEffects();
        look.remove();
        guards.forEach(Entity::remove);
        acolytes.forEach(Entity::remove);
        boss.setInvulnerable(true);
        boss.setVelocity(new Vector());
        Bodies.sit(boss);
        sound(boss.getLocation(), kind == Kind.SHADOW ? Sound.ENTITY_WOLF_PANT : Sound.ENTITY_CAT_PURR, 0.7f);
    }

    private void rest() {
        restTicks++;
        if (!boss.isValid() || restTicks > 180) {
            burst(boss.getLocation(), 20);
            end();
        } else if (restTicks % 8 == 0) {
            Bodies.sit(boss);
            world.spawnParticle(Particle.HEART, boss.getLocation().add(0, kind.height * 0.9, 0), 3, 1.2, 0.6, 1.2, 0, null, true);
        }
    }

    /** The bank tells the player itself. Paying twice for one fight is impossible, because of the id. */
    private void pay(UUID player) {
        int amount = config.getInt("reward.money." + kind.id(), 0);
        if (amount <= 0 || !Bukkit.getPluginManager().isPluginEnabled("BeanBank")) {
            return;
        }
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    "bank payout " + player + " " + amount + " boss-" + kind.id() + "-" + startedAt + " Beat " + kind.title);
        } catch (RuntimeException ex) {
            // Trouble at the bank must not cost anyone their other prizes.
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not pay the reward for " + kind.title, ex);
        }
    }

    private void reward(Player p, Location at, List<ItemStack> prizes) {
        if (p == null) {
            // Logged out at the last moment: leave it where the boss fell.
            prizes.forEach(prize -> dropFor(null, at, prize));
            return;
        }
        p.giveExp(Math.max(0, config.getInt("reward.experience", 500)));
        if (p.isDead()) {
            prizes.forEach(prize -> dropFor(p, at, prize));
            return;
        }
        p.getInventory().addItem(prizes.toArray(ItemStack[]::new)).values().forEach(left -> dropFor(p, p.getLocation(), left));
        p.sendMessage(Component.text("You received a trophy: " + Trophy.name(kind) + ".", NamedTextColor.GOLD));
        if (prizes.size() > 1) {
            p.sendMessage(Component.text("Special loot: an enchantment book one level above the normal limit, and 2 potions of "
                    + Loot.potionName(kind) + ".", NamedTextColor.LIGHT_PURPLE));
        }
    }

    private void dropFor(Player owner, Location at, ItemStack stack) {
        world.dropItem(at.clone().add(0, 0.5, 0), stack, (Item i) -> {
            i.setUnlimitedLifetime(true);
            i.setInvulnerable(true);
            i.setGlowing(true);
            if (owner != null) {
                i.setOwner(owner.getUniqueId());
            }
        });
    }

    private void giveUp(String message) {
        rupert(message);
        end();
    }

    /** Removes everything the fight created. Safe to call twice. */
    void end() {
        if (over) {
            return;
        }
        over = true;
        endedAt = Bukkit.getCurrentTick();
        clearEffects();
        if (look != null) {
            look.remove();
        }
        if (boss != null && !boss.isDead()) {
            boss.remove();
        }
        guards.forEach(Entity::remove);
        acolytes.forEach(Entity::remove);
        for (UUID id : audience) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                release(p);
                p.removePotionEffect(PotionEffectType.WITHER);
            }
        }
        audience.clear();
    }

    /** Where to show him on a map: his own place once he is there, the middle of the arena before. */
    java.util.Map<String, Object> onMap(String id) {
        return BossNightsPlugin.mapEntry(id, kind, boss == null ? centre : boss.getLocation(), boss == null ? "countdown" : "fighting",
                startedAt + 1000L * Math.clamp(config.getInt("countdown-seconds", 30), 3, 600));
    }

    String describe() {
        if (boss == null) {
            return "The boss is about to rise. Players inside the arena: " + fighters().size() + ".";
        }
        return kind.title + ". Boss health " + Math.round(boss.getHealth()) + " of " + Math.round(maxHealth()) + ", shield "
                + (shielded() ? "up, " + acolytes.size() + " " + kind.keeper.toLowerCase(java.util.Locale.ROOT) + "s" : "down") + ", shields used " + shieldsDone
                + ", guards " + guards.size() + ", fighters inside " + fighters().size() + ".";
    }

    private static void rupert(String line) {
        Bukkit.broadcast(Component.text("Rupert: ", NamedTextColor.AQUA).append(Component.text(line, NamedTextColor.WHITE)));
    }

    // ---- sights and sounds ---------------------------------------------

    private void forAudience(java.util.function.Consumer<Player> action) {
        audience.stream().map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).forEach(action);
    }

    private static Title.Times times(int in, int stay, int out) {
        return Title.Times.times(Duration.ofMillis(in * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(out * 50L));
    }

    private void hint(String text) {
        forAudience(p -> p.sendActionBar(Component.text(text, NamedTextColor.LIGHT_PURPLE)));
    }

    private void sound(Location at, Sound sound, float pitch) {
        world.playSound(at, sound, SoundCategory.HOSTILE, 2f, pitch);
    }

    private void burst(Location at, int count) {
        world.spawnParticle(Particle.SOUL, at.clone().add(0, 1.5, 0), count, 1, 1.5, 1, 0.05, null, true);
        world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 1, 0), count / 2, 1, 1, 1, 0.03, null, true);
    }

    private void dust(Location at, Particle.DustOptions colour) {
        world.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, colour, true);
    }

    private void ring(Location at, double r, Particle particle, int points) {
        for (int i = 0; i < points; i++) {
            double a = i * 2 * Math.PI / points;
            world.spawnParticle(particle, at.clone().add(Math.cos(a) * r, 0.25, Math.sin(a) * r), 1, 0, 0, 0, 0, null, true);
        }
    }
}
