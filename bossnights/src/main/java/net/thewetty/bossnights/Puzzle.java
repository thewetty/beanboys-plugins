package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

/**
 * The one thing players must learn about each boss. Ordinary hits barely scratch him. Solving his puzzle opens him up
 * for a few seconds, and that is when to strike.
 */
abstract class Puzzle {
    final BossFight f;

    Puzzle(BossFight f) {
        this.f = f;
    }

    static Puzzle of(BossFight f) {
        return switch (f.kind) {
            case SHADOW -> new Fetch(f);
            case JASPER -> new Glasses(f);
            case JIMMY -> new Crumbs(f);
            case SUCKALOT -> new Jam(f);
            case HOLLOW -> new Eclipse(f);
            case BEANIS -> new Crash(f);
            case MULLET -> new Dance(f);
            case GIGA -> new Stare(f);
            case HUSH -> new Listen(f);
            case WEEPINGTON -> new Rally(f);
            case CONDUCTOR -> new Platforms(f);
            case CLANK -> new WindUpKey(f);
        };
    }

    /** False when there is nothing to start, because it is always going on. */
    boolean starts() {
        return true;
    }

    abstract void start(List<Player> fighters);

    /** How much of a hit counts while he is not open. */
    double guarded(Player p) {
        return f.config.getDouble("guarded-damage", 0.35);
    }

    /** Someone hit one of the puzzle's own mobs. */
    void hit(Mob target, Player p) {}

    /** A helper of the boss was hit. */
    void hitHelper(Mob helper, Player p) {}

    /** Someone used an empty hand, or anything else, on the boss. */
    void pet(Player p) {}

    /** The boss himself was hit while closed. */
    void hitBoss(Player p) {}

    /** How many of the fighters have to get it right. One of four may miss. */
    static int most(int fighters) {
        return Math.max(1, fighters - fighters / 4);
    }

    /** Hit the ball and he fetches it. Throw it far enough and he settles down to chew. */
    static final class Fetch extends Puzzle {
        private Mob ball;
        private Location at;
        private Vector flight;
        private boolean chasing;
        private boolean fetching;
        private int fetchTicks;

        Fetch(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            at = f.spot(8, ThreadLocalRandom.current().nextDouble(2 * Math.PI));
            ball = f.target(Bodies.target(at, "Fetch!", false, 2));
            Mob mine = ball;
            flight = null;
            chasing = false;
            fetching = false;
            fetchTicks = 0;
            f.play(t -> {
                if (!mine.isValid()) {
                    return false;
                }
                if (chasing) {
                    return chase(mine);
                }
                if (flight != null) {
                    fly(mine);
                } else if (t % 5 == 0) {
                    f.ring(at, 1.6, Particle.WAX_ON, 14);
                }
                if (t > 340 && flight == null) {
                    f.burst(at, 10);
                    mine.remove();
                    return false;
                }
                return true;
            });
        }

        @Override
        void hit(Mob target, Player p) {
            if (target != ball || flight != null || chasing) {
                return;
            }
            Vector way = p.getLocation().getDirection().setY(0);
            way = way.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : way.normalize();
            flight = way.multiply(0.6).setY(0.62);
            f.sound(at, Sound.ENTITY_SNOWBALL_THROW, 0.8f);
        }

        private void fly(Mob mine) {
            double speed = flight.length();
            var wall = f.world.rayTraceBlocks(at, flight, speed, org.bukkit.FluidCollisionMode.NEVER, true);
            Location next = at.clone().add(flight);
            boolean out = next.clone().subtract(f.centre).toVector().setY(0).length() > f.radius - 6;
            if (wall == null && !out) {
                at = next;
                flight.setY(flight.getY() - 0.05);
                mine.teleport(at);
                f.world.spawnParticle(Particle.WAX_ON, at, 2, 0.1, 0.1, 0.1, 0, null, true);
                return;
            }
            if (flight.getY() > 0 || out) {
                // Off a wall or the edge: it drops from there.
                flight.setX(0).setZ(0).setY(Math.min(-0.2, flight.getY()));
                Location floor = Arena.ground(at);
                if (floor == null) {
                    floor = f.centre.clone();
                }
                at = floor;
            } else if (wall != null) {
                at.setY(wall.getHitPosition().getY() + 0.02);
            }
            mine.teleport(at);
            flight = null;
            if (at.distance(f.boss.getLocation()) < 10) {
                f.hint("Too close! He isn't impressed. Throw it farther!");
                return;
            }
            chasing = true;
            f.hint("Go on, boy! FETCH!");
        }

        private boolean chase(Mob mine) {
            if (f.age < f.busyUntil && !fetching) {
                return true;
            }
            fetching = true;
            f.busyUntil = f.age + 5;
            f.movement.walk(f.boss, at, 0.55);
            Vector to = at.toVector().subtract(f.boss.getLocation().toVector()).setY(0);
            if (to.length() > 2.6 && ++fetchTicks < 100) {
                return true;
            }
            mine.remove();
            f.sound(at, Sound.ENTITY_GENERIC_EAT, 0.6f);
            f.open(170, "He's chewing his ball. Get him!");
            return false;
        }
    }

    /** Each falling glass needs someone underneath. The opposite of dodging. */
    static final class Glasses extends Puzzle {
        private boolean loafNext;
        private boolean asleep;
        private int pats;
        private final Map<UUID, Integer> patted = new HashMap<>();

        Glasses(BossFight f) {
            super(f);
        }

        /** Paws tucked in, eyes shut: nothing hurts him now. Only kindness wakes him. */
        private void loaf() {
            asleep = true;
            pats = 0;
            patted.clear();
            f.busyUntil = f.age + 210;
            f.look.loaf(true);
            f.hint("He's a loaf! Nothing hurts him. Pet him awake (right-click)!");
            f.play(t -> {
                f.boss.setVelocity(new Vector(0, -0.08, 0));
                if (t % 20 == 0) {
                    f.sound(f.boss.getLocation(), Sound.ENTITY_CAT_PURR, 0.6f);
                    f.world.spawnParticle(Particle.NOTE, f.boss.getLocation().add(0, 4.6, 0), 1, 0.3, 0.2, 0.3, 0, null, true);
                }
                if (pats >= Math.clamp(3 + f.fighters().size(), 4, 10)) {
                    asleep = false;
                    f.open(170, "He's awake, and he rolls over. Get him!");
                    return false;
                }
                if (t < 200) {
                    return true;
                }
                asleep = false;
                f.look.loaf(false);
                double most = f.boss.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                f.boss.setHealth(Math.min(most, f.boss.getHealth() + most * 0.03));
                f.hint("What a lovely nap. He feels much better.");
                return false;
            });
        }

        @Override
        void pet(Player p) {
            Integer last = patted.get(p.getUniqueId());
            if (!asleep || last != null && f.age - last < 8) {
                return;
            }
            patted.put(p.getUniqueId(), f.age);
            pats++;
            f.world.spawnParticle(Particle.HEART, f.boss.getLocation().add(0, 3.8, 0), 3, 1, 0.4, 1, 0, null, true);
            f.sound(f.boss.getLocation(), Sound.ENTITY_CAT_PURREOW, 0.7f);
        }

        @Override
        double guarded(Player p) {
            return asleep ? 0 : super.guarded(p);
        }

        @Override
        void hitBoss(Player p) {
            if (asleep) {
                f.hint("He's a loaf! Nothing hurts him. Pet him awake (right-click)!");
            }
        }

        @Override
        void start(List<Player> fighters) {
            // Whatever was going on before, for example a shield, has ended his nap.
            asleep = false;
            loafNext = !loafNext;
            if (!loafNext) {
                loaf();
                return;
            }
            int count = Math.clamp(fighters.size(), 1, 6);
            int needed = most(count);
            double turn = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            List<Location> marks = new ArrayList<>();
            List<ItemDisplay> glasses = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Location at = f.spot(6 + i % 2 * 3, turn + i * 2 * Math.PI / count);
                marks.add(at);
                glasses.add(f.thrown(at.clone().add(0, 14, 0)));
            }
            f.busyUntil = f.age + 95;
            f.play(t -> {
                for (int i = 0; i < count; i++) {
                    if (t % 3 == 0) {
                        f.ring(marks.get(i), 1.8, Particle.HAPPY_VILLAGER, 16);
                    }
                    glasses.get(i).teleport(marks.get(i).clone().add(0, 1.2 + 12.8 * (1 - t / 85.0), 0));
                }
                if (t < 85) {
                    return true;
                }
                int caught = 0;
                for (int i = 0; i < count; i++) {
                    Location mark = marks.get(i);
                    if (f.fighters().stream().anyMatch(p -> BossFight.near(p, mark, 2))) {
                        caught++;
                        f.sound(mark, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.4f);
                    } else {
                        f.world.spawnParticle(Particle.SPLASH, mark.clone().add(0, 0.4, 0), 80, 1.2, 0.3, 1.2, 0.1, null, true);
                        f.sound(mark, Sound.BLOCK_GLASS_BREAK, 0.8f);
                    }
                    f.drop(glasses.get(i));
                }
                if (caught >= needed) {
                    f.open(160, "You caught them! He is deeply offended. Get him!");
                } else {
                    f.hint("Smash! Someone must stand under every glass.");
                    f.fighters().forEach(p -> f.hurt(p, "glass", 4));
                }
                return false;
            });
        }
    }

    /** A crowd of copies. Only the real one drops crumbs. */
    static final class Crumbs extends Puzzle {
        private boolean searching;

        Crumbs(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            searching = true;
            f.decoys(fighters);
            f.busyUntil = f.age + 190;
            f.play(t -> {
                if (f.boss.isDead() || t > 185) {
                    searching = false;
                    return false;
                }
                Player to = f.nearest(f.boss.getLocation());
                if (to != null && !BossFight.near(to, f.boss.getLocation(), 2.2)) {
                    f.movement.walk(f.boss, to.getLocation(), 0.2);
                } else {
                    f.boss.setVelocity(new Vector(0, -0.08, 0));
                }
                if (t % 6 == 0) {
                    f.world.spawnParticle(Particle.ITEM, f.boss.getLocation().add(0, 0.5, 0), 6, 0.5, 0.2, 0.5, 0.02,
                            new org.bukkit.inventory.ItemStack(Material.COOKIE), true);
                }
                return true;
            });
        }

        @Override
        void hitBoss(Player p) {
            if (searching) {
                searching = false;
                f.open(170, "Caught with the cookies! Get him!");
            }
        }

        @Override
        void hitHelper(Mob helper, Player p) {
            if (searching && f.decoys.contains(helper)) {
                f.hint("Wrong Jimmy! The real one drops crumbs.");
                f.hurt(p, "fake", 2);
            }
        }
    }

    /** Dust bunnies follow the players. Leave them alive, lead them into his mouth, and he chokes. */
    static final class Jam extends Puzzle {
        Jam(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            int wanted = Math.clamp(2 + fighters.size() / 2, 3, 5);
            f.summonGuards(Math.max(0, wanted - f.guards.size()));
            int needed = Math.max(2, wanted - 2);
            int[] eaten = {0};
            f.play(t -> {
                if (t < 60) {
                    return true;
                }
                if (t == 60) {
                    f.hint("He's sucking! Lead the bunnies past his mouth, and don't get caught!");
                    f.suction();
                }
                Location at = f.boss.getLocation();
                for (Mob bunny : List.copyOf(f.guards)) {
                    Vector to = at.toVector().subtract(bunny.getLocation().toVector()).setY(0);
                    double d = to.length();
                    if (d < f.kind.halfWidth + 0.8) {
                        f.burst(bunny.getLocation(), 8);
                        f.sound(at, Sound.ENTITY_GENERIC_EAT, 0.5f);
                        bunny.remove();
                        eaten[0]++;
                    } else if (d < 9) {
                        bunny.setVelocity(to.multiply(0.42 / d).setY(0.08));
                    }
                }
                if (eaten[0] >= needed) {
                    f.open(180, "He's jammed with dust! Get him!");
                    return false;
                }
                return t < 140;
            });
        }
    }

    /** The dark falls on everyone who isn't standing in the light. */
    static final class Eclipse extends Puzzle {
        Eclipse(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            Location light = f.spot(9, ThreadLocalRandom.current().nextDouble(2 * Math.PI));
            f.sound(light, Sound.BLOCK_BEACON_POWER_SELECT, 1.2f);
            f.prop(light, Material.SEA_LANTERN.createBlockData(), new Matrix4f().translate(-1.6f, 0.01f, -1.6f).scale(3.2f, 0.1f, 3.2f));
            f.busyUntil = f.age + 85;
            f.play(t -> {
                if (t % 3 == 0) {
                    f.ring(light, 3.2, Particle.END_ROD, 26);
                    for (double y = 0; y < 9; y += 0.6) {
                        f.world.spawnParticle(Particle.END_ROD, light.clone().add(0, y, 0), 1, 0.1, 0, 0.1, 0, null, true);
                    }
                    f.world.spawnParticle(Particle.LARGE_SMOKE, f.centre.clone().add(0, 3, 0), 40, 10, 2, 10, 0, null, true);
                }
                if (t < 75) {
                    return true;
                }
                List<Player> now = f.fighters();
                long safe = now.stream().filter(p -> BossFight.near(p, light, 3.5)).count();
                f.sound(f.centre, Sound.ENTITY_WITHER_SHOOT, 0.5f);
                for (Player p : now) {
                    if (!BossFight.near(p, light, 3.5)) {
                        f.hurt(p, "eclipse", 7);
                        f.world.spawnParticle(Particle.LARGE_SMOKE, p.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0.02, null, true);
                    }
                }
                if (!now.isEmpty() && safe >= most(now.size())) {
                    f.world.strikeLightningEffect(f.boss.getLocation());
                    f.open(170, "The light burns him! Strike now!");
                } else {
                    f.clearProps();
                }
                return false;
            });
        }
    }

    /** Nobody can stop his car on foot. Stand so that a haystack is between you and him when he drives at you. */
    static final class Crash extends Puzzle {
        Crash(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            List<Location> stacks = new ArrayList<>();
            double turn = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            for (int i = 0; i < 3; i++) {
                Location at = f.spot(9, turn + i * 2 * Math.PI / 3);
                stacks.add(at);
                float twist = i * 0.7f;
                f.prop(at, Material.HAY_BLOCK.createBlockData(), new Matrix4f().rotateY(twist).translate(-1.35f, 0, -0.7f).scale(1.35f, 1.3f, 1.4f));
                f.prop(at, Material.HAY_BLOCK.createBlockData(), new Matrix4f().rotateY(twist).translate(0.02f, 0, -0.7f).scale(1.35f, 1.3f, 1.4f));
                f.prop(at, Material.HAY_BLOCK.createBlockData(), new Matrix4f().rotateY(twist + 0.15f).translate(-0.68f, 1.3f, -0.68f).scale(1.35f, 1.3f, 1.36f));
            }
            int each = 50;
            int runs = 4;
            f.busyUntil = f.age + 25 + each * runs;
            Location[] from = {null};
            Vector[] way = {null};
            Set<UUID> hit = new HashSet<>();
            f.play(t -> {
                if (t % 6 == 0) {
                    for (Location stack : stacks) {
                        f.ring(stack, 2.6, Particle.HAPPY_VILLAGER, 16);
                    }
                }
                for (Location stack : stacks) {
                    Vector gap = f.boss.getLocation().toVector().subtract(stack.toVector()).setY(0);
                    if (t > 25 && gap.length() < 2.8) {
                        f.boss.setVelocity(new Vector());
                        f.look.teleport(stack);
                        f.world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, stack.clone().add(0, 3, 0), 40, 1.4, 1.5, 1.4, 0.02, null, true);
                        f.world.spawnParticle(Particle.BLOCK, stack.clone().add(0, 1.5, 0), 160, 1.8, 1.2, 1.8, 0, Material.HAY_BLOCK.createBlockData(), true);
                        f.boom(stack);
                        f.sound(stack, Sound.BLOCK_LAVA_EXTINGUISH, 0.7f);
                        f.open(200, "CRASH! He's stuck in the hay. Get him!");
                        return false;
                    }
                }
                if (t < 25) {
                    return true;
                }
                int step = (t - 25) % each;
                if (step == 0) {
                    List<Player> now = f.fighters();
                    if ((t - 25) / each >= runs || now.isEmpty()) {
                        f.clearProps();
                        f.hint("He's still driving! Get a haystack between you and him.");
                        return false;
                    }
                    hit.clear();
                    from[0] = f.boss.getLocation();
                    Player to = now.get(ThreadLocalRandom.current().nextInt(now.size()));
                    way[0] = f.flat(from[0], to.getLocation());
                    f.sound(from[0], f.kind.voice, f.kind.voicePitch + 0.2f);
                }
                f.roll(step, 24, 38, from[0], way[0], hit);
                return true;
            });
        }
    }

    /** He calls the moves, and everyone does them. */
    static final class Dance extends Puzzle {
        private enum Step {
            JUMP("Jump!", NamedTextColor.AQUA, BossLook.Act.JUMP),
            CROUCH("Sneak, get low!", NamedTextColor.LIGHT_PURPLE, BossLook.Act.CROUCH),
            SPIN("Turn all the way round!", NamedTextColor.YELLOW, BossLook.Act.SPIN),
            FREEZE("Don't move your feet!", NamedTextColor.WHITE, BossLook.Act.FREEZE);

            final String how;
            final TextColor colour;
            final BossLook.Act act;

            Step(String how, TextColor colour, BossLook.Act act) {
                this.how = how;
                this.colour = colour;
                this.act = act;
            }
        }

        /** What one player has done since the last call. */
        private static final class Dancer {
            Location was;
            boolean jumped;
            boolean moved;
            int low;
            double turned;
            int right;

            void again() {
                jumped = false;
                moved = false;
                low = 0;
                turned = 0;
            }

            boolean did(Step step) {
                return switch (step) {
                    case JUMP -> jumped;
                    case CROUCH -> low >= 4;
                    case SPIN -> turned >= 270;
                    case FREEZE -> !moved;
                };
            }
        }

        Dance(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            List<Step> steps = new ArrayList<>(List.of(Step.values()));
            java.util.Collections.shuffle(steps);
            int rounds = 3;
            // Faster every time he gets up from a shield.
            int each = 52 - 6 * f.shieldsDone;
            Map<UUID, Dancer> floor = new HashMap<>();
            f.busyUntil = f.age + 20 + rounds * each;
            f.play(t -> {
                f.boss.setVelocity(new Vector(0, -0.08, 0));
                if (t < 20) {
                    return true;
                }
                int in = (t - 20) % each;
                int round = (t - 20) / each;
                Step step = steps.get(Math.min(round, rounds - 1));
                if (in == 0) {
                    floor.values().forEach(Dancer::again);
                    f.look.act(step.act);
                    f.title(step.name() + "!", step.colour, step.how);
                }
                if (in % 6 == 0) {
                    f.sound(f.boss.getLocation(), in % 12 == 0 ? Sound.BLOCK_NOTE_BLOCK_BASEDRUM : Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f + (in % 24) / 24f);
                    f.world.spawnParticle(Particle.NOTE, f.boss.getLocation().add(0, 5.6, 0), 3, 1.2, 0.3, 1.2, 1, null, true);
                }
                for (Player p : f.fighters()) {
                    Dancer d = floor.computeIfAbsent(p.getUniqueId(), id -> new Dancer());
                    Location now = p.getLocation();
                    if (d.was != null && d.was.getWorld() == now.getWorld()) {
                        double dx = now.getX() - d.was.getX();
                        double dz = now.getZ() - d.was.getZ();
                        d.turned += Math.abs(Location.normalizeYaw(now.getYaw() - d.was.getYaw()));
                        d.jumped |= now.getY() - d.was.getY() > 0.2 && BossFight.inAir(p);
                        // A moment to stop first.
                        d.moved |= in > 24 && (dx * dx + dz * dz > 0.0025 || Math.abs(now.getY() - d.was.getY()) > 0.1);
                    }
                    d.low += p.isSneaking() ? 1 : 0;
                    d.was = now;
                    if (in == each - 1) {
                        boolean good = d.did(step);
                        d.right += good ? 1 : 0;
                        p.playSound(p.getLocation(), good ? Sound.BLOCK_NOTE_BLOCK_PLING : Sound.BLOCK_NOTE_BLOCK_BASS, org.bukkit.SoundCategory.HOSTILE, 1f, good ? 1.6f : 0.6f);
                    }
                }
                if (round < rounds - 1 || in < each - 1) {
                    return true;
                }
                List<Player> now = f.fighters();
                List<Player> stiff = now.stream().filter(p -> !floor.containsKey(p.getUniqueId()) || floor.get(p.getUniqueId()).right < 2).toList();
                if (!now.isEmpty() && now.size() - stiff.size() >= most(now.size())) {
                    f.open(170, "What moves! He's clapping for you. Get him!");
                } else {
                    f.look.act(BossLook.Act.REST);
                    f.hint("Two left feet! Do the moves he calls.");
                    stiff.forEach(p -> f.hurt(p, "dance", 4));
                }
                return false;
            });
        }
    }

    /** Get a rock between you and him before the stare lands. */
    static final class Stare extends Puzzle {
        Stare(BossFight f) {
            super(f);
        }

        private boolean hidden(Player p, List<Location> rocks) {
            Location eyes = f.boss.getLocation();
            for (Location rock : rocks) {
                Vector way = rock.toVector().subtract(eyes.toVector()).setY(0);
                double far = way.length();
                if (far < 0.1) {
                    continue;
                }
                way.multiply(1 / far);
                Vector to = p.getLocation().toVector().subtract(eyes.toVector()).setY(0);
                double along = to.dot(way);
                if (along > far && along < far + 7 && to.subtract(way.multiply(along)).length() < 1.9) {
                    return true;
                }
            }
            // A real wall is just as good.
            eyes.add(0, 6, 0);
            Vector to = p.getEyeLocation().toVector().subtract(eyes.toVector());
            return f.world.rayTraceBlocks(eyes, to, to.length(), org.bukkit.FluidCollisionMode.NEVER, true) != null;
        }

        @Override
        void start(List<Player> fighters) {
            List<Location> rocks = new ArrayList<>();
            double turn = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            f.look.teleport(f.centre);
            for (int i = 0; i < 3; i++) {
                Location at = f.spot(8, turn + i * 2 * Math.PI / 3);
                rocks.add(at);
                for (int k = 0; k < 2; k++) {
                    f.prop(at, Material.MOSSY_COBBLESTONE.createBlockData(), new Matrix4f().rotateY(i + k * 0.8f).translate(-1.35f, -0.1f, -1.35f).scale(2.7f, 3.1f + k * 0.3f, 2.7f));
                }
            }
            int stares = f.shieldsDone > 0 ? 2 : 1;
            int each = 110;
            Location other = f.spot(4, turn + Math.PI / 3);
            f.busyUntil = f.age + stares * each;
            f.play(t -> {
                int in = t % each;
                if (t >= each && in < 40) {
                    f.movement.walk(f.boss, other, 0.2);
                    if (in == 0) {
                        f.look.act(BossLook.Act.REST);
                        f.hint("He's going round! Go round your rock!");
                    }
                    return true;
                }
                f.boss.setVelocity(new Vector(0, -0.08, 0));
                if (in == 0 || t >= each && in == 40) {
                    f.look.act(BossLook.Act.STARE);
                    f.sound(f.boss.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.5f);
                }
                Location eyes = f.boss.getLocation().add(0, 8.5, 0);
                if (in < 90) {
                    if (t % 5 == 0) {
                        for (Player p : f.fighters()) {
                            f.movement.face(f.flat(f.boss.getLocation(), p.getLocation()));
                            if (!hidden(p, rocks)) {
                                // A thin blue line: he can see you.
                                Vector to = p.getLocation().add(0, 1, 0).toVector().subtract(eyes.toVector());
                                for (double d = 0.15; d < 1; d += 0.05) {
                                    f.dust(eyes.clone().add(to.clone().multiply(d)), BLUE);
                                }
                            }
                        }
                    }
                    return true;
                }
                List<Player> now = f.fighters();
                List<Player> seen = now.stream().filter(p -> !hidden(p, rocks)).toList();
                f.sound(eyes, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.6f);
                for (Player p : seen) {
                    f.hurt(p, "stare", 6);
                    p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 60, 1));
                }
                if (now.isEmpty() || now.size() - seen.size() < most(now.size())) {
                    f.look.act(BossLook.Act.REST);
                    f.hint("He saw you! Hide behind a rock when he stares.");
                    f.clearProps();
                    return false;
                }
                if (t < (stares - 1) * each) {
                    return true;
                }
                f.open(180, "He can't see anyone. Down comes the head. Get him!");
                return false;
            });
        }

        private static final Particle.DustOptions BLUE = new Particle.DustOptions(Color.fromRGB(40, 90, 255), 1.4f);
    }

    /** He is blind. While he listens, sneak or stand still. */
    static final class Listen extends Puzzle {
        private boolean listening;
        private int noises;
        private final Map<UUID, Integer> heardAt = new HashMap<>();

        Listen(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            noises = 0;
            heardAt.clear();
            f.busyUntil = f.age + 125;
            Map<UUID, Location> was = new HashMap<>();
            f.sound(f.boss.getLocation(), Sound.ENTITY_WARDEN_LISTENING, 0.7f);
            f.play(t -> {
                f.boss.setVelocity(new Vector(0, -0.08, 0));
                if (t < 40) {
                    return true;
                }
                if (t == 40) {
                    listening = true;
                    f.hint("Shhh... don't make a sound!");
                    f.sound(f.boss.getLocation(), Sound.ENTITY_WARDEN_LISTENING_ANGRY, 0.6f);
                }
                if (t % 10 == 0) {
                    f.ring(f.boss.getLocation(), 2 + (t - 40) * 0.2, Particle.SCULK_SOUL, 40);
                    f.sound(f.boss.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 0.8f);
                }
                for (Player p : f.fighters()) {
                    Location before = was.put(p.getUniqueId(), p.getLocation());
                    if (before == null || before.getWorld() != p.getWorld()) {
                        continue;
                    }
                    double dx = p.getX() - before.getX();
                    double dz = p.getZ() - before.getZ();
                    boolean walks = dx * dx + dz * dz > 0.0036 && !p.isSneaking();
                    if (walks || p.isSprinting() || p.getY() - before.getY() > 0.15 && !p.isSneaking()) {
                        heard(p);
                    }
                }
                if (t < 115) {
                    return true;
                }
                listening = false;
                int count = f.fighters().size();
                if (count > 0 && heardAt.size() <= count - most(count)) {
                    f.open(170, "He's lost you. Now! Hit him!");
                } else {
                    f.hint("He heard that. Sneak or stand still when he listens.");
                }
                return false;
            });
        }

        @Override
        void hitBoss(Player p) {
            if (listening) {
                heard(p);
            }
        }

        private void heard(Player p) {
            Integer last = heardAt.get(p.getUniqueId());
            if (last != null && f.age - last < 25) {
                return;
            }
            heardAt.put(p.getUniqueId(), f.age);
            Location from = f.boss.getLocation().add(0, f.kind.height * 0.6, 0);
            Vector way = p.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
            for (double d = 0; d < 1; d += 1.5 / Math.max(1.5, way.length())) {
                f.world.spawnParticle(Particle.SONIC_BOOM, from.clone().add(way.clone().multiply(d)), 1, 0, 0, 0, 0, null, true);
            }
            f.sound(from, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f);
            f.hurt(p, "noise", 6);
        }
    }

    /** Her fireballs drift in slowly. Hit them and they go back. */
    static final class Rally extends Puzzle {
        private final Map<Mob, Boolean> returned = new HashMap<>();

        Rally(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            returned.clear();
            int count = Math.clamp(3 + fighters.size() / 2, 3, 7);
            int needed = Math.max(2, count / 2);
            int[] back = {0};
            f.busyUntil = f.age + 40;
            for (int i = 0; i < count; i++) {
                int wait = 15 + i * 22;
                Player target = fighters.get(i % fighters.size());
                Mob[] ball = {null};
                Location[] at = {null};
                f.play(t -> {
                    if (t < wait) {
                        return true;
                    }
                    if (t == wait) {
                        at[0] = f.boss.getLocation().add(f.flat(f.boss.getLocation(), target.getLocation()).multiply(3.4)).add(0, 1, 0);
                        ball[0] = f.target(Bodies.target(at[0], "Hit it back!", true, 2));
                        returned.put(ball[0], false);
                        f.sound(at[0], Sound.ENTITY_GHAST_SHOOT, 0.9f);
                    }
                    if (!ball[0].isValid()) {
                        return false;
                    }
                    boolean home = returned.getOrDefault(ball[0], false);
                    Player now = f.isFighter(target) ? target : f.nearest(at[0]);
                    if (now == null || t > wait + 200) {
                        ball[0].remove();
                        return false;
                    }
                    Vector goal = home ? f.boss.getLocation().add(0, 2.4, 0).toVector() : now.getLocation().add(0, 0.7, 0).toVector();
                    Vector way = goal.subtract(at[0].toVector());
                    if (home && way.length() < 2.8) {
                        ball[0].remove();
                        f.boom(at[0]);
                        f.sound(at[0], Sound.ENTITY_GHAST_HURT, 0.8f);
                        if (++back[0] == needed) {
                            f.open(200, "Down she comes! Hit her!");
                        }
                        return false;
                    }
                    if (!home && way.length() < 1) {
                        ball[0].remove();
                        f.boom(at[0]);
                        for (Player p : f.fighters()) {
                            if (BossFight.near(p, at[0], 2.5)) {
                                f.hurt(p, "fireball", 5);
                            }
                        }
                        return false;
                    }
                    // Slows down close to the player, so that there is time to swing.
                    double speed = home ? 0.95 : way.length() < 4.5 ? 0.16 : 0.42;
                    at[0].add(way.normalize().multiply(speed));
                    ball[0].teleport(at[0]);
                    f.world.spawnParticle(home ? Particle.SOUL_FIRE_FLAME : Particle.FLAME, at[0].clone().add(0, 0.5, 0), 3, 0.2, 0.2, 0.2, 0.01, null, true);
                    return true;
                });
            }
        }

        @Override
        void hit(Mob target, Player p) {
            if (Boolean.FALSE.equals(returned.get(target))) {
                returned.put(target, true);
                f.sound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.2f);
            }
        }
    }

    /** Be on the platform he calls when the train comes through. */
    static final class Platforms extends Puzzle {
        private enum Stop {
            RED(Material.RED_WOOL, NamedTextColor.RED, Color.RED),
            YELLOW(Material.YELLOW_WOOL, NamedTextColor.YELLOW, Color.YELLOW),
            BLUE(Material.LIGHT_BLUE_WOOL, NamedTextColor.AQUA, Color.AQUA);

            final Material wool;
            final TextColor text;
            final Color dust;

            Stop(Material wool, TextColor text, Color dust) {
                this.wool = wool;
                this.text = text;
                this.dust = dust;
            }
        }

        Platforms(BossFight f) {
            super(f);
        }

        @Override
        void start(List<Player> fighters) {
            Stop called = Stop.values()[ThreadLocalRandom.current().nextInt(3)];
            // Once he is cross, he sometimes calls the one that is closed.
            boolean closed = f.shieldsDone > 0 && ThreadLocalRandom.current().nextBoolean();
            double turn = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            Map<Stop, Location> stops = new HashMap<>();
            for (Stop s : Stop.values()) {
                Location at = f.spot(9, turn + s.ordinal() * 2 * Math.PI / 3);
                stops.put(s, at);
                f.prop(at, s.wool.createBlockData(), new Matrix4f().translate(-2.2f, 0.01f, -2.2f).scale(4.4f, 0.14f, 4.4f));
            }
            f.title(closed ? "Not " + called + "!" : called.name(), called.text,
                    closed ? "That platform is closed. Use another one!" : "Get to the " + called.name().toLowerCase(java.util.Locale.ROOT) + " platform!");
            f.sound(f.centre, Sound.BLOCK_BELL_USE, 0.8f);
            f.busyUntil = f.age + 150;
            f.play(t -> {
                if (t % 4 == 0) {
                    stops.forEach((s, at) -> {
                        for (int i = 0; i < 24; i++) {
                            double a = i * Math.PI / 12;
                            f.dust(at.clone().add(Math.cos(a) * 3, 0.3, Math.sin(a) * 3), new Particle.DustOptions(s.dust, 1.6f));
                        }
                    });
                }
                if (t < 95) {
                    if (t % 20 == 0) {
                        f.sound(f.centre, Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f + t / 100f);
                    }
                    return true;
                }
                if (t == 95) {
                    f.train(f.centre, new Vector(Math.cos(turn + 0.5), 0, Math.sin(turn + 0.5)), 3);
                    return true;
                }
                if (t < 110) {
                    return true;
                }
                List<Player> now = f.fighters();
                int right = 0;
                for (Player p : now) {
                    boolean good = stops.entrySet().stream()
                            .anyMatch(e -> e.getKey() == called != closed && BossFight.near(p, e.getValue(), 3.2));
                    if (good) {
                        right++;
                    } else {
                        f.hurt(p, "wrong-platform", 7);
                    }
                }
                if (right >= most(now.size()) && !now.isEmpty()) {
                    f.open(170, "Tickets in order. He's stamping them. Get him!");
                } else {
                    f.hint("Wrong platform! Listen for the colour he calls.");
                    f.clearProps();
                }
                return false;
            });
        }
    }

    /** Nothing gets through from the front. Enough hits on the key and he runs down. */
    static final class WindUpKey extends Puzzle {
        private int turns;

        WindUpKey(BossFight f) {
            super(f);
        }

        @Override
        boolean starts() {
            return false;
        }

        @Override
        void start(List<Player> fighters) {}

        private boolean behind(Player p) {
            double yaw = Math.toRadians(f.look.facing());
            Vector to = p.getLocation().toVector().subtract(f.boss.getLocation().toVector()).setY(0);
            return to.lengthSquared() > 0.01 && to.normalize().dot(new Vector(-Math.sin(yaw), 0, Math.cos(yaw))) < -0.25;
        }

        @Override
        double guarded(Player p) {
            return behind(p) ? 1 : f.config.getDouble("guarded-damage", 0.35) / 4;
        }

        @Override
        void hitBoss(Player p) {
            if (!behind(p)) {
                f.hint("CLANK! Solid iron. Get behind him and hit the key!");
                return;
            }
            f.sound(f.boss.getLocation(), Sound.BLOCK_COPPER_BULB_TURN_ON, 0.6f + turns * 0.1f);
            if (++turns >= Math.clamp(4 + 2L * f.fighters().size(), 6, 16)) {
                turns = 0;
                f.open(160, "He has run down! Hit him from anywhere!");
            }
        }
    }
}
