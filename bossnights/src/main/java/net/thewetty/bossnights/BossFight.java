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
import org.bukkit.entity.BlockDisplay;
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
    static final int MAX_GUARDS = 8;
    static final int SHIELD_LIMIT = 20 * 90;
    static final Particle.DustOptions GREEN = new Particle.DustOptions(Color.fromRGB(140, 200, 60), 2.5f);
    static final Particle.DustOptions PURPLE = new Particle.DustOptions(Color.fromRGB(150, 60, 220), 1.8f);

    final long startedAt = System.currentTimeMillis();
    final BossNightsPlugin plugin;
    final FileConfiguration config;
    final Location centre;
    final World world;
    final double radius;
    final Component name;
    final BossBar bar;
    final Set<UUID> audience = new HashSet<>();
    /** From the moment the boss appears until he is beaten. */
    private Night night;
    final Map<UUID, Double> damageBy = new HashMap<>();
    final Map<UUID, String> names = new HashMap<>();
    private UUID lastHitter;
    final List<Mob> guards = new ArrayList<>();
    final List<Mob> acolytes = new ArrayList<>();
    /** Running attack effects. Each gets its age in ticks and returns false when finished. */
    final List<Effect> effects = new ArrayList<>();
    final List<Mob> decoys = new ArrayList<>();
    final Set<ItemDisplay> things = new HashSet<>();
    /** Pots, platforms and trains: blocks shown on the ground, never placed. */
    final Set<BlockDisplay> props = new HashSet<>();
    /** The puzzle's own mobs. Hitting them does something, but never hurts them. */
    final Set<Mob> targets = new HashSet<>();
    final Puzzle puzzle;
    int openUntil;
    private boolean open;
    private int sinceTrick = 1;
    private int tipAt;
    private BeanBoy helper;
    private int helped;

    final Kind kind;
    Mob boss;
    final Movement movement = new Movement();
    int restTicks;
    /** True only while one of our own hits is being dealt. */
    boolean striking;
    BossLook look;
    double damageFactor = 1;
    int age;
    int fightTicks;
    int emptyTicks;
    int nextAttack;
    int busyUntil;
    int shieldTicks;
    int shieldsDone;
    Attack last;
    boolean over;
    int endedAt;

    private static final class Effect {
        final IntPredicate step;
        int age;

        Effect(IntPredicate step) {
            this.step = step;
        }
    }

    BossFight(BossNightsPlugin plugin, Kind kind, Location centre) {
        this.kind = kind;
        this.puzzle = Puzzle.of(this);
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
        Bukkit.broadcast(Lore.invitation(kind));
        world.playSound(this.centre, Sound.BLOCK_END_PORTAL_SPAWN, SoundCategory.HOSTILE, 1.5f, 0.6f);
    }

    String where() {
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

    List<Player> fighters() {
        return world.getPlayers().stream().filter(this::isFighter).collect(Collectors.toCollection(ArrayList::new));
    }

    boolean owns(Entity e) {
        return e == boss || isHelper(e);
    }

    boolean isBoss(Entity e) {
        return boss != null && e == boss;
    }

    boolean isHelper(Entity e) {
        return e instanceof Mob m && (guards.contains(m) || acolytes.contains(m) || targets.contains(m));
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
        if (night != null) {
            night.tick();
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
        if (open && age >= openUntil) {
            close();
            hint("He's back on his feet!".replace("He", kind.he()));
        }
        bar.progress((float) Math.clamp(boss.getHealth() / maxHealth(), 0, 1));
        keepInside();
        runEffects();
        if (helper != null && !helper.tick()) {
            helper = null;
        }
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
            movement.tick(!shielded() && !open && age >= busyUntil);
        }
    }

    void updateAudience() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean inside = inArena(p.getLocation());
            if (inside && audience.add(p.getUniqueId())) {
                p.showBossBar(bar);
            } else if (!inside && audience.remove(p.getUniqueId())) {
                release(p);
            }
        }
    }

    void release(Player p) {
        p.hideBossBar(bar);
    }

    void forget(Player p) {
        if (night != null) {
            night.forget(p);
        }
        if (audience.remove(p.getUniqueId())) {
            release(p);
        }
    }

    void runEffects() {
        for (Effect e : List.copyOf(effects)) {
            if (over) {
                return;
            }
            if (!effects.contains(e)) {
                // Another one ended everything.
                continue;
            }
            if (!e.step.test(e.age++)) {
                effects.remove(e);
            }
        }
    }

    /** Runs one part of an attack every tick, starting with 0, until it returns false. */
    void play(IntPredicate step) {
        effects.add(new Effect(step));
    }

    void retarget(List<Player> fighters) {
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
    void keepInside() {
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

    void countdown() {
        int total = 20 * Math.clamp(config.getInt("countdown-seconds", 30), 3, 600);
        int left = total - age;
        bar.progress(Math.clamp((float) age / total, 0f, 1f));
        if (age % 20 == 1) {
            bar.name(name.append(Component.text(" will spawn here in " + Countdown.clock(Math.max(0, left) * 50L), NamedTextColor.WHITE)
                    .decoration(TextDecoration.BOLD, false)));
        }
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

    void spawnBoss() {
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
        bar.name(name);
        boss.setHealth(maxHealth());
        // Everyone's hits count, even at the same moment.
        boss.setMaximumNoDamageTicks(0);
        look = new BossLook(boss, kind);
        Player first = nearest(centre);
        movement.face(first == null ? new Vector(0, 0, 1) : flat(centre, first.getLocation()));
        // Nobody gets bitten the moment he appears.
        movement.nextSwing = age + 60;
        nextAttack = age + 80;
        busyUntil = age + 30;
        if (config.getBoolean("night-sky", true)) {
            night = new Night(centre, radius * 4);
        }
        world.strikeLightningEffect(centre);
        burst(centre, 120);
        sound(centre, kind == Kind.HOLLOW ? Sound.ENTITY_WITHER_SPAWN : kind.voice, kind.voicePitch);
        forAudience(p -> p.showTitle(Title.title(name, Component.text(kind.subtitle, NamedTextColor.GRAY), times(10, 50, 20))));
        Component offer = CallBeanBoy.offer(config);
        if (offer != null) {
            forAudience(p -> p.sendMessage(offer));
        }
    }

    static void set(LivingEntity e, Attribute a, double value) {
        var at = e.getAttribute(a);
        if (at != null) {
            at.setBaseValue(value);
        }
    }

    double maxHealth() {
        return boss.getAttribute(Attribute.MAX_HEALTH).getValue();
    }

    // ---- attacks -------------------------------------------------------

    void attack(List<Player> fighters) {
        List<Attack> choices = new ArrayList<>(kind.attacks);
        if (shieldsDone >= 1) {
            choices.addAll(kind.laterAttacks);
        }
        if (guards.size() >= MAX_GUARDS / 2) {
            choices.remove(Attack.GUARDS);
        }
        if (puzzle.starts() && ++sinceTrick >= 2) {
            sinceTrick = 0;
            trick(fighters);
            return;
        }
        choices.remove(last);
        last = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
        use(last, fighters);
        nextAttack = age + 130 - 25 * shieldsDone;
    }

    /** The boss's puzzle. Players get the rule in words every time, so nobody has to look it up. */
    void trick(List<Player> fighters) {
        nextAttack = age + 120;
        hint(Lore.tip(kind));
        if (kind.speed != 0 && kind.voice != null) {
            sound(boss.getLocation(), kind.voice, kind.voicePitch);
        }
        puzzle.start(fighters);
        nextAttack = Math.max(nextAttack, busyUntil + 40);
    }

    /** Solved: for a while he just stands there and everything hurts him more. */
    void open(int ticks, String message) {
        clearEffects();
        open = true;
        openUntil = age + ticks;
        busyUntil = openUntil;
        nextAttack = openUntil + 40;
        look.wind(false);
        look.act(BossLook.Act.DROOP);
        bar.color(BossBar.Color.YELLOW);
        bar.name(name.append(Component.text("  Strike now!", NamedTextColor.YELLOW)));
        title("NOW!", NamedTextColor.GOLD, message);
        sound(boss.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f);
        int until = openUntil;
        play(t -> {
            if (t % 6 == 0) {
                for (int i = 0; i < 5; i++) {
                    double a = t * 0.12 + i * 2 * Math.PI / 5;
                    world.spawnParticle(Particle.CRIT, boss.getLocation().add(Math.cos(a) * 1.4, kind.height + 0.4, Math.sin(a) * 1.4), 3, 0.05, 0.05, 0.05, 0, null, true);
                }
            }
            return age < until;
        });
    }

    void close() {
        look.wind(true);
        look.act(BossLook.Act.REST);
        open = false;
        openUntil = age;
        bar.color(BossBar.Color.PURPLE);
        bar.name(name);
    }

    boolean isOpen() {
        return open;
    }

    /** How much of this hit gets through. */
    double takes(Player p) {
        if (open) {
            return config.getDouble("open-damage", 1.5);
        }
        puzzle.hitBoss(p);
        if (open) {
            return 1;
        }
        double part = puzzle.guarded(p);
        if (part < 0.99 && age >= tipAt) {
            tipAt = age + 160;
            p.sendActionBar(Component.text("Barely a scratch. " + Lore.tip(kind), NamedTextColor.LIGHT_PURPLE));
        }
        return part;
    }

    boolean isTarget(Entity e) {
        return e instanceof Mob m && targets.contains(m);
    }

    Mob target(Mob mob) {
        targets.add(mob);
        return mob;
    }

    BlockDisplay prop(Location at, org.bukkit.block.data.BlockData block, org.joml.Matrix4f shape) {
        Location flat = at.clone();
        flat.setYaw(0);
        flat.setPitch(0);
        BlockDisplay d = world.spawn(flat, BlockDisplay.class, e -> {
            e.setPersistent(false);
            e.addScoreboardTag("bossnights_prop");
            e.setBlock(block);
            e.setBrightness(new Display.Brightness(14, 14));
            e.setTeleportDuration(1);
            e.setViewRange(2f);
            e.setTransformationMatrix(shape);
        });
        props.add(d);
        return d;
    }

    // ---- The BeanBoy ---------------------------------------------------

    /** Why he can't come to this player now, or null when he can. */
    String whyNoHelper(Player p) {
        if (boss == null || restTicks > 0 || over) {
            return "Wait until the boss is here.";
        }
        if (!isFighter(p)) {
            return "Join the fight first, then call him.";
        }
        if (helper != null) {
            return "He is already here!";
        }
        return helped >= Math.max(1, config.getInt("beanboy.per-fight")) ? "He has already helped in this fight." : null;
    }

    Location helperSpot(Player p) {
        double a = Math.toRadians(p.getYaw());
        for (Vector to : List.of(new Vector(Math.cos(a) * 1.8, 0, Math.sin(a) * 1.8), new Vector(-Math.cos(a) * 1.8, 0, -Math.sin(a) * 1.8), new Vector())) {
            Location floor = Arena.ground(p.getLocation().add(to));
            if (floor != null && inArena(floor) && Arena.fits(floor, 3, 0.5)) {
                return floor;
            }
        }
        return null;
    }

    void call(Location where, Player by) {
        helper = new BeanBoy(this, where);
        helped++;
        Bukkit.broadcast(Component.text(by.getName() + " called The BeanBoy!", NamedTextColor.GOLD));
    }

    /** His hits count, but the last blow belongs to the players. */
    void helped(double damage) {
        if (shielded() || !boss.isValid()) {
            return;
        }
        double least = maxHealth() * 0.05;
        if (boss.getHealth() > least) {
            boss.setHealth(Math.max(least, boss.getHealth() - damage * damageFactor));
            boss.playHurtAnimation(0);
        }
    }

    void clearProps() {
        props.forEach(Entity::remove);
        props.clear();
    }

    /** The flat direction from one place to another. */
    Vector flat(Location from, Location to) {
        Vector way = to.toVector().subtract(from.toVector()).setY(0);
        return way.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : way.normalize();
    }

    void title(String big, net.kyori.adventure.text.format.TextColor colour, String small) {
        forAudience(p -> p.showTitle(Title.title(Component.text(big, colour, TextDecoration.BOLD),
                Component.text(small, NamedTextColor.WHITE), times(3, 45, 10))));
    }

    void boom(Location at) {
        world.spawnParticle(Particle.EXPLOSION, at, 3, 0.6, 0.6, 0.6, 0, null, true);
        sound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.3f);
    }

    /** For tests: starts a named attack right now. */
    boolean force(String attack) {
        if (boss == null || fighters().isEmpty()) {
            return false;
        }
        if (attack.equalsIgnoreCase("trick")) {
            if (puzzle.starts()) {
                trick(fighters());
            }
            return puzzle.starts();
        }
        use(Attack.valueOf(attack.toUpperCase(Locale.ROOT)), fighters());
        nextAttack = age + 200;
        return true;
    }

    void use(Attack attack, List<Player> fighters) {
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
            case BEAM -> beam(fighters);
            case SPIN -> spin();
            case TRAIN -> trainLane(fighters);
            case FLASH -> flash();
            case NECK -> neck(fighters);
        }
    }

    /** A ring runs outwards along the ground. Jump over it. */
    void slam() {
        busyUntil = age + 60;
        Location at = boss.getLocation();
        sound(at, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.8f);
        look.act(BossLook.Act.RISE);
        Set<UUID> hit = new HashSet<>();
        play(t -> {
            if (t < 26) {
                if (t % 3 == 0) {
                    ring(at, 3.2, Particle.CRIT, 30);
                }
                return true;
            }
            if (t == 26) {
                look.act(BossLook.Act.DROP);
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
            if (r >= 15) {
                look.act(BossLook.Act.REST);
            }
            return r < 15;
        });
    }

    /** Works from blocks under the player rather than what their game claims. */
    static boolean inAir(Player p) {
        return !p.isInWater() && !p.isClimbing()
                && under(p).noneMatch(b -> b.getBoundingBox().getMaxY() > p.getY() - 0.12 && !b.isPassable());
    }

    static java.util.stream.Stream<org.bukkit.block.Block> under(Player p) {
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
    void orbs(List<Player> fighters) {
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
    void shadowStep(List<Player> fighters) {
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
    void soulRain(List<Player> fighters) {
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
    void zoomies(List<Player> fighters) {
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
            roll(step, 20, 34, from[0], way[0], hit);
            return true;
        });
    }

    /** One run down a marked line: a warning first, then he goes. */
    void roll(int step, int warn, int stop, Location from, Vector way, Set<UUID> hit) {
        movement.face(way);
        if (step < warn) {
            if (step % 4 == 0) {
                Vector side = new Vector(-way.getZ(), 0, way.getX()).multiply(kind.halfWidth);
                for (double d = 0; d < 20; d += 0.8) {
                    for (int s = -1; s <= 1; s += 2) {
                        Location at = from.clone().add(way.clone().multiply(d)).add(side.clone().multiply(s)).add(0, 0.2, 0);
                        world.spawnParticle(Particle.FLAME, at, 1, 0, 0, 0, 0, null, true);
                    }
                }
            }
            return;
        }
        if (step < stop) {
            boss.setVelocity(way.clone().multiply(1.35).setY(boss.isOnGround() ? 0 : -0.3));
            world.spawnParticle(Particle.CLOUD, boss.getLocation().add(0, 0.3, 0), 4, 0.8, 0.2, 0.8, 0.02, null, true);
            for (Player p : fighters()) {
                if (near(p, boss.getLocation(), kind.halfWidth + 0.7) && hit.add(p.getUniqueId())) {
                    hurt(p, "zoomies", 6);
                    p.setVelocity(way.clone().multiply(0.8).setY(0.5));
                }
            }
        } else {
            boss.setVelocity(new Vector(0, -0.1, 0));
        }
    }

    /** A straight blast along a marked line. Step aside. */
    void beam(List<Player> fighters) {
        busyUntil = age + 45;
        Player target = fighters.get(ThreadLocalRandom.current().nextInt(fighters.size()));
        Location from = boss.getLocation();
        if (kind.flies()) {
            from.setY(centre.getY());
        }
        Vector way = flat(from, target.getLocation());
        movement.face(way);
        play(t -> {
            for (double d = kind.halfWidth; d < 24 && t % 4 == 0 && t < 28; d += 0.8) {
                for (int s = -1; s <= 1; s += 2) {
                    world.spawnParticle(Particle.SCULK_SOUL, from.clone().add(way.clone().multiply(d))
                            .add(-way.getZ() * s * 1.3, 0.2, way.getX() * s * 1.3), 1, 0, 0, 0, 0, null, true);
                }
            }
            if (t < 30) {
                return true;
            }
            for (double d = kind.halfWidth; d < 24; d += 1.6) {
                world.spawnParticle(Particle.SONIC_BOOM, from.clone().add(way.clone().multiply(d)).add(0, 1.2, 0), 1, 0, 0, 0, 0, null, true);
            }
            sound(from, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f);
            for (Player p : fighters()) {
                Vector to = p.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(way);
                if (along > 0 && along < 24 && to.subtract(way.clone().multiply(along)).length() < 1.4) {
                    hurt(p, "beam", 6);
                }
            }
            return false;
        });
    }

    /** The light bounces off his sunglasses. Whoever looks at him sees stars. */
    void flash() {
        busyUntil = age + 60;
        look.act(BossLook.Act.FLASH);
        play(t -> {
            boss.setVelocity(new Vector(0, -0.08, 0));
            Location glasses = boss.getLocation().add(0, kind.height * 0.82, 0);
            if (t < 36) {
                if (t % 3 == 0) {
                    double r = 2.6 * (1 - t / 36.0);
                    for (int i = 0; i < 10; i++) {
                        double a = i * Math.PI / 5 + t * 0.1;
                        world.spawnParticle(Particle.END_ROD, glasses.clone().add(Math.cos(a) * r, Math.sin(a * 2) * r * 0.4, Math.sin(a) * r), 1, 0, 0, 0, 0, null, true);
                    }
                }
                if (t % 9 == 0) {
                    sound(glasses, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f + t / 40f);
                }
                return true;
            }
            world.spawnParticle(Particle.END_ROD, glasses, 160, 0.3, 0.3, 0.3, 0.5, null, true);
            sound(glasses, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f);
            for (Player p : fighters()) {
                Vector to = glasses.toVector().subtract(p.getEyeLocation().toVector()).normalize();
                if (p.getEyeLocation().getDirection().dot(to) > 0.45) {
                    hurt(p, "flash", 4);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0));
                }
            }
            look.act(BossLook.Act.REST);
            return false;
        });
    }

    /** Up goes the neck, and down comes the head on someone far away. */
    void neck(List<Player> fighters) {
        busyUntil = age + 80;
        Player target = fighters.get(ThreadLocalRandom.current().nextInt(fighters.size()));
        Location from = boss.getLocation();
        Vector way = flat(from, target.getLocation());
        double far = Math.clamp(target.getLocation().toVector().subtract(from.toVector()).setY(0).length(), 4.5, 13);
        Location spot = from.clone().add(way.clone().multiply(far));
        Location floor = Arena.ground(spot);
        Location mark = floor == null ? spot : floor;
        look.act(BossLook.Act.STARE);
        play(t -> {
            boss.setVelocity(new Vector(0, -0.08, 0));
            movement.face(way);
            if (t < 34) {
                if (t % 3 == 0) {
                    ring(mark, 3.2, Particle.FLAME, 36);
                }
                return true;
            }
            if (t == 34) {
                look.reach((float) far - 2.4f);
                sound(mark, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f);
            }
            if (t == 41) {
                boom(mark);
                sound(mark, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 0.6f);
                burst(mark, 30);
                for (Player p : fighters()) {
                    if (near(p, mark, 3.4)) {
                        hurt(p, "neck", 7);
                        p.setVelocity(flat(from, p.getLocation()).multiply(0.6).setY(0.6));
                    }
                }
            }
            if (t == 62) {
                look.act(BossLook.Act.REST);
            }
            return t < 66;
        });
    }

    /** Arms out, round and round. Keep away. */
    void spin() {
        busyUntil = age + 75;
        look.act(BossLook.Act.ARMS);
        double start = Math.toRadians(boss.getYaw());
        play(t -> {
            Location at = boss.getLocation();
            if (t < 22) {
                if (t % 3 == 0) {
                    ring(at, 5, Particle.CRIT, 36);
                }
                return true;
            }
            double a = start + (t - 22) * 0.6;
            movement.face(new Vector(-Math.sin(a), 0, Math.cos(a)));
            Player near = nearest(at);
            if (near != null && !near(near, at, 2)) {
                boss.setVelocity(flat(at, near.getLocation()).multiply(0.22).setY(-0.08));
            }
            if (t % 3 == 0) {
                ring(at, 4.6, Particle.SWEEP_ATTACK, 10);
            }
            if (t % 8 == 0) {
                sound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f);
                for (Player p : fighters()) {
                    if (near(p, at, 4.8)) {
                        hurt(p, "spin", 4);
                        p.setVelocity(flat(at, p.getLocation()).multiply(0.9).setY(0.45));
                    }
                }
            }
            if (t == 70) {
                look.act(BossLook.Act.REST);
            }
            return t < 70;
        });
    }

    /** The train comes through on a marked track. */
    void trainLane(List<Player> fighters) {
        busyUntil = age + 30;
        for (int i = 0; i < 1 + shieldsDone; i++) {
            Player target = fighters.get((i + ThreadLocalRandom.current().nextInt(fighters.size())) % fighters.size());
            Location floor = Arena.ground(target.getLocation());
            Location mid = floor == null ? centre.clone() : floor;
            double turn = ThreadLocalRandom.current().nextDouble(Math.PI);
            Vector way = new Vector(Math.cos(turn), 0, Math.sin(turn));
            int wait = i * 25;
            Set<UUID> hit = new HashSet<>();
            play(t -> {
                if (t < wait) {
                    return true;
                }
                if (t == wait) {
                    sound(mid, Sound.BLOCK_BELL_USE, 1.2f);
                }
                if (t < wait + 32) {
                    for (double d = -20; d < 20 && t % 4 == 0; d += 0.8) {
                        for (int s = -1; s <= 1; s += 2) {
                            world.spawnParticle(Particle.FLAME, mid.clone().add(way.getX() * d - way.getZ() * s * 1.6, 0.2,
                                    way.getZ() * d + way.getX() * s * 1.6), 1, 0, 0, 0, 0, null, true);
                        }
                    }
                    return true;
                }
                if (t == wait + 32) {
                    train(mid, way, 1);
                }
                double front = -20 + (t - wait - 32) * TRAIN_SPEED;
                for (Player p : fighters()) {
                    Vector to = p.getLocation().toVector().subtract(mid.toVector()).setY(0);
                    double along = to.dot(way);
                    double off = to.subtract(way.clone().multiply(along)).length();
                    if (off < 1.7 && along < front + 1 && along > front - 9 && Math.abs(p.getY() - mid.getY()) < 4 && hit.add(p.getUniqueId())) {
                        hurt(p, "train", 7);
                        p.setVelocity(way.clone().multiply(0.9).setY(0.5));
                    }
                }
                return front < 28;
            });
        }
    }

    static final double TRAIN_SPEED = 1.6;

    /** What the train looks like: an engine and two carriages, side by side as often as asked. */
    void train(Location mid, Vector way, int lanes) {
        sound(mid, Sound.ENTITY_MINECART_RIDING, 0.7f);
        sound(mid, Sound.ENTITY_WARDEN_ROAR, 1.8f);
        float yaw = (float) -Math.atan2(way.getX(), way.getZ());
        List<BlockDisplay> parts = new ArrayList<>();
        for (int lane = 0; lane < lanes; lane++) {
            double side = (lane - (lanes - 1) / 2.0) * 9;
            Location at = mid.clone().add(-way.getX() * 20 - way.getZ() * side, 0, -way.getZ() * 20 + way.getX() * side);
            for (int car = 0; car < 3; car++) {
                float z = -3.1f * car;
                org.joml.Matrix4f base = new org.joml.Matrix4f().rotateY(-yaw);
                parts.add(prop(at, (car == 0 ? org.bukkit.Material.BLACK_CONCRETE : org.bukkit.Material.RED_CONCRETE).createBlockData(),
                        new org.joml.Matrix4f(base).translate(-1.3f, 0.3f, z - 2.8f).scale(2.6f, 2.4f, 2.8f)));
                parts.add(prop(at, org.bukkit.Material.GOLD_BLOCK.createBlockData(),
                        new org.joml.Matrix4f(base).translate(-1.35f, 1.2f, z - 2.85f).scale(2.7f, 0.25f, 2.9f)));
            }
            parts.add(prop(at, org.bukkit.Material.SEA_LANTERN.createBlockData(), new org.joml.Matrix4f(base(yaw)).translate(-0.4f, 1.6f, -0.05f).scale(0.8f, 0.8f, 0.2f)));
            parts.add(prop(at, org.bukkit.Material.BLACK_CONCRETE.createBlockData(), new org.joml.Matrix4f(base(yaw)).translate(-0.35f, 2.7f, -1.2f).scale(0.7f, 1f, 0.7f)));
        }
        play(t -> {
            for (BlockDisplay d : parts) {
                d.teleport(d.getLocation().add(way.clone().multiply(TRAIN_SPEED)));
            }
            if (t * TRAIN_SPEED < 48) {
                return true;
            }
            parts.forEach(Entity::remove);
            props.removeAll(parts);
            return false;
        });
    }

    private static org.joml.Matrix4f base(float yaw) {
        return new org.joml.Matrix4f().rotateY(-yaw);
    }

    /** The usual suspect. */
    void gas() {
        busyUntil = age + 25;
        Location at = boss.getLocation();
        if (kind == Kind.SHADOW && ThreadLocalRandom.current().nextBoolean()) {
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
    void decoys(List<Player> fighters) {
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
    void suction() {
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
    void lasers() {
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

    Player nearest(Location at) {
        return fighters().stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(at))).orElse(null);
    }

    /** Walks the bosses whose own mob would never pick a fight, and swings their paws. */
    final class Movement {
        private int nextSwing;
        private int stuck;

        void tick(boolean free) {
            if (kind.flies()) {
                hover(free);
                return;
            }
            if (!free) {
                if (effects.isEmpty() || shielded() || open) {
                    boss.setVelocity(new Vector(0, Math.min(0, boss.getVelocity().getY()), 0));
                }
                return;
            }
            Player target = nearest(boss.getLocation());
            if (target == null) {
                return;
            }
            if (helper != null && helper.draws()) {
                Location bean = helper.at();
                if (boss.getLocation().distance(bean) > kind.halfWidth + 1.5) {
                    walk(boss, bean, kind.speed);
                } else {
                    face(flat(boss.getLocation(), bean));
                    if (age >= nextSwing) {
                        nextSwing = age + 25;
                        boss.swingMainHand();
                        helper.bonk();
                    }
                }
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

        private double circling;

        /** She drifts round above everyone, and only comes down for the shield or when she is knocked out of the air. */
        private void hover(boolean free) {
            Location at = boss.getLocation();
            boolean down = shielded() || open;
            if (!down) {
                circling += free ? 0.012 : 0.004;
            }
            double goalX = centre.getX() + Math.cos(circling) * 9;
            double goalZ = centre.getZ() + Math.sin(circling) * 9;
            Location floor = down ? Arena.ground(at) : null;
            double goalY = down ? (floor == null ? centre.getY() : floor.getY()) : centre.getY() + 6 + Math.sin(age * 0.05) * 0.6;
            Vector go = down ? new Vector(0, goalY - at.getY(), 0) : new Vector(goalX - at.getX(), goalY - at.getY(), goalZ - at.getZ());
            double most = down ? 0.7 : 0.28;
            boss.setVelocity(go.length() > most ? go.normalize().multiply(most) : go);
            Player to = nearest(at);
            if (to != null && !down) {
                face(flat(at, to.getLocation()));
            }
        }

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
            if (mob == boss && kind == Kind.CLANK && age >= busyUntil) {
                // Heavy and slow to turn, so that someone can get behind him.
                yaw = look.facing() + Math.clamp(Location.normalizeYaw(yaw - look.facing()), -3.2f, 3.2f);
            }
            if (mob == boss) {
                look.face(yaw);
            }
            mob.setRotation(yaw, 0);
            mob.setBodyYaw(yaw);
        }
    }

    ItemDisplay thrown(Location at) {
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
    boolean drop(ItemDisplay thing) {
        if (thing != null) {
            thing.remove();
            things.remove(thing);
        }
        return false;
    }

    void clearEffects() {
        effects.clear();
        things.forEach(Entity::remove);
        things.clear();
        decoys.forEach(Entity::remove);
        decoys.clear();
        if (look != null) {
            look.loaf(false);
            look.act(BossLook.Act.REST);
        }
        clearProps();
        targets.forEach(Entity::remove);
        targets.clear();
    }

    static boolean near(Player p, Location at, double r) {
        double dx = p.getX() - at.getX();
        double dz = p.getZ() - at.getZ();
        double dy = p.getY() - at.getY();
        return dx * dx + dz * dz <= r * r && dy > -2 && dy < 4;
    }

    void summonGuards(int count) {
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
    Location spot(double distance, double angle) {
        Location floor = Arena.ground(centre.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance));
        return floor != null && Arena.fits(floor, 3, 0.5) ? floor : centre.clone();
    }

    // ---- shield --------------------------------------------------------

    void raiseShield(List<Player> fighters) {
        shieldsDone++;
        shieldTicks = 1;
        close();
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
        if (kind == Kind.SUCKALOT || kind == Kind.HOLLOW) {
            summonGuards(1 + fighters.size() / 2);
        }
    }

    void shieldTick(List<Player> fighters) {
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
            hint((kind.flies() ? "Her" : "His") + " shield is down!");
        }
    }

    // ---- damage --------------------------------------------------------

    void hurt(Player p, String key, double fallback) {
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
    double forDifficulty(double amount) {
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
        lastHitter = p.getUniqueId();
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
        boolean special = config.getBoolean("reward.special-loot", true);
        boolean split = config.getBoolean("reward.split", true);
        Companions companions = plugin.companions();
        Spoils spoils = Spoils.split(damageBy, lastHitter, id -> Bukkit.getPlayer(id) != null, id -> companions.has(id, kind),
                Math.clamp(config.getDouble("reward.book-needs-share", 0.05), 0, 1), ThreadLocalRandom.current());
        for (UUID id : ranked.keySet()) {
            List<ItemStack> prizes = new ArrayList<>(List.of(Trophy.of(kind, date, names.get(id), heroes)));
            boolean book = special && (!split || id.equals(spoils.book()));
            boolean pet = !split || id.equals(spoils.pet());
            int potions = !special ? 0 : !split ? 2 : book || pet ? 0 : 1;
            if (book) {
                prizes.add(Loot.book(kind));
            }
            for (int i = 0; i < potions; i++) {
                prizes.add(Loot.potion(kind));
            }
            reward(Bukkit.getPlayer(id), at, prizes, book, potions);
            companions.beaten(id, kind);
            if (pet) {
                companions.unlock(id, kind);
            }
            pay(id);
        }
        if (split) {
            shareOut(spoils, special);
        }
        try {
            new BossBeatenEvent(kind.id(), ranked.keySet(), lastHitter).callEvent();
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Another plugin had trouble with the win over " + kind.title, ex);
        }
    }

    /** Tells everyone who won what, so that nobody has to wonder. */
    private void shareOut(Spoils spoils, boolean special) {
        String last = names.get(lastHitter);
        Component line = Component.text("Last hit: " + last + ".", NamedTextColor.WHITE);
        if (spoils.pet() != null) {
            line = line.append(Component.text(lastHitter.equals(spoils.pet()) ? " " + last + " wins " + Companions.name(kind) + "!"
                    : " " + last + " has " + Companions.name(kind) + " already, so " + names.get(spoils.pet()) + " wins one!", NamedTextColor.AQUA));
        }
        if (special) {
            line = line.append(Component.text(" The book goes to " + names.get(spoils.book()) + ".", NamedTextColor.LIGHT_PURPLE));
        }
        Bukkit.broadcast(line);
    }

    private void leaveHelper() {
        if (helper != null) {
            helper.remove();
            helper = null;
        }
    }

    /** The pet sits down, pleased with himself, before he goes. */
    void settleDown() {
        restTicks = 1;
        dawn();
        clearEffects();
        look.remove();
        leaveHelper();
        guards.forEach(Entity::remove);
        acolytes.forEach(Entity::remove);
        boss.setInvulnerable(true);
        boss.setVelocity(new Vector());
        Bodies.sit(boss);
        sound(boss.getLocation(), kind == Kind.SHADOW ? Sound.ENTITY_WOLF_PANT : Sound.ENTITY_CAT_PURR, 0.7f);
    }

    private void dawn() {
        if (night != null) {
            night.end();
            night = null;
        }
    }

    void rest() {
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
    void pay(UUID player) {
        int amount = config.getInt("reward.money." + kind.id());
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

    void reward(Player p, Location at, List<ItemStack> prizes, boolean book, int potions) {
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
        if (book) {
            p.sendMessage(Component.text("You won the book! Its enchantment is one level above the normal limit.", NamedTextColor.LIGHT_PURPLE));
        }
        if (potions > 0) {
            p.sendMessage(Component.text("You also got " + (potions == 1 ? "a potion" : potions + " potions") + ": " + Loot.potionName(kind) + ".", NamedTextColor.LIGHT_PURPLE));
        }
    }

    void dropFor(Player owner, Location at, ItemStack stack) {
        world.dropItem(at.clone().add(0, 0.5, 0), stack, (Item i) -> {
            i.setUnlimitedLifetime(true);
            i.setInvulnerable(true);
            i.setGlowing(true);
            if (owner != null) {
                i.setOwner(owner.getUniqueId());
            }
        });
    }

    void giveUp(String message) {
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
        dawn();
        leaveHelper();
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
                + (shielded() ? "up, " + acolytes.size() + " left to beat" : "down") + ", shields used " + shieldsDone
                + (open ? ", wide open" : "") + ", guards " + guards.size() + ", fighters inside " + fighters().size() + ".";
    }

    static void rupert(String line) {
        Bukkit.broadcast(Component.text("Rupert: ", NamedTextColor.AQUA).append(Component.text(line, NamedTextColor.WHITE)));
    }

    // ---- sights and sounds ---------------------------------------------

    void forAudience(java.util.function.Consumer<Player> action) {
        audience.stream().map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).forEach(action);
    }

    static Title.Times times(int in, int stay, int out) {
        return Title.Times.times(Duration.ofMillis(in * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(out * 50L));
    }

    void hint(String text) {
        forAudience(p -> p.sendActionBar(Component.text(text, NamedTextColor.LIGHT_PURPLE)));
    }

    void sound(Location at, Sound sound, float pitch) {
        world.playSound(at, sound, SoundCategory.HOSTILE, 2f, pitch);
    }

    void burst(Location at, int count) {
        world.spawnParticle(Particle.SOUL, at.clone().add(0, 1.5, 0), count, 1, 1.5, 1, 0.05, null, true);
        world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 1, 0), count / 2, 1, 1, 1, 0.03, null, true);
    }

    void dust(Location at, Particle.DustOptions colour) {
        world.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, colour, true);
    }

    void ring(Location at, double r, Particle particle, int points) {
        for (int i = 0; i < points; i++) {
            double a = i * 2 * Math.PI / points;
            world.spawnParticle(particle, at.clone().add(Math.cos(a) * r, 0.25, Math.sin(a) * r), 1, 0, 0, 0, 0, null, true);
        }
    }
}
