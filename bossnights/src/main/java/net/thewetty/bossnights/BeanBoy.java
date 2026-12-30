package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

/**
 * The bean from the server's logo, called in to help. Only a picture made of blocks, so nothing can hurt him or push him.
 * He hits a little, keeps the boss busy now and then and cheers everyone on, but he never lands the last blow.
 */
final class BeanBoy {
    private enum Limb { BODY, PICKAXE, THUMB, LEG_A, LEG_B }

    private record Part(Material block, Limb limb, Matrix4f at, float px, float py, float pz) {}

    private static final int SWING = 10;

    private final BossFight f;
    private final int life;
    private final List<Part> parts = model();
    private final List<BlockDisplay> displays = new ArrayList<>();
    private Location at;
    private float yaw;
    private int age;
    private int swungAt = -100;
    private int bonkedAt = -100;
    private double walked;

    BeanBoy(BossFight f, Location where) {
        this.f = f;
        this.life = 20 * Math.max(5, f.config.getInt("beanboy.seconds"));
        this.at = where.clone();
        this.yaw = 0;
        for (Part p : parts) {
            displays.add(at.getWorld().spawn(at, BlockDisplay.class, d -> {
                d.setPersistent(false);
                d.addScoreboardTag("bossnights_helper");
                d.setBlock(p.block.createBlockData());
                d.setBrightness(new Display.Brightness(14, 14));
                d.setTeleportDuration(2);
                d.setInterpolationDuration(2);
                d.setViewRange(2f);
                d.setTransformationMatrix(pose(p));
            }));
        }
        f.burst(at, 20);
        f.world.spawnParticle(Particle.HAPPY_VILLAGER, at.clone().add(0, 1.4, 0), 40, 0.8, 1, 0.8, 0, null, true);
        f.sound(at, Sound.ENTITY_PLAYER_LEVELUP, 1.3f);
        say(f.kind == Kind.BEANIS ? "Cheer up, cousin! It's only a scratch on the paintwork."
                : pick("Did somebody order extra beans?", "Thumbs up! Let's do this!", "Never fear, the bean is here!"));
    }

    static void say(String line) {
        Bukkit.broadcast(Component.text("The BeanBoy: ", NamedTextColor.GOLD).append(Component.text(line, NamedTextColor.WHITE)));
    }

    private static String pick(String... lines) {
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    Location at() {
        return at.clone();
    }

    /** Now and then the boss goes for him instead of a player. */
    boolean draws() {
        return age > 40 && age % 240 < 90;
    }

    void bonk() {
        bonkedAt = age;
        f.sound(at, Sound.ENTITY_SLIME_SQUISH, 1.4f);
    }

    /** False when it is time to go. */
    boolean tick() {
        age++;
        if (age >= life) {
            say(f.kind == Kind.BEANIS ? "He'll smile one day. I believe in him!" : pick("My break is over. Great work, team!", "Thumbs up, everyone! Finish it!"));
            remove();
            return false;
        }
        if (age % 40 == 1) {
            for (Player p : f.fighters()) {
                if (p.getLocation().distance(at) < 12) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 60, 0, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true));
                }
            }
        }
        act();
        if (age % 2 == 0) {
            show();
        }
        return true;
    }

    private void act() {
        Mob keeper = f.acolytes.stream().filter(Entity::isValid)
                .min(java.util.Comparator.comparingDouble(a -> a.getLocation().distanceSquared(at))).orElse(null);
        Mob ball = f.kind.flies() ? f.targets.stream().filter(m -> m.isValid() && m.getLocation().distance(at) < 3.2).findFirst().orElse(null) : null;
        if (ball != null && age - swungAt > SWING) {
            swungAt = age;
            f.puzzle.hit(ball, null);
        }
        Entity to = f.shielded() ? keeper : f.boss;
        if (to == null) {
            return;
        }
        Vector way = to.getLocation().toVector().subtract(at.toVector()).setY(0);
        double d = way.length();
        double reach = to == f.boss ? f.kind.halfWidth + 1.2 : 1.6;
        if (way.lengthSquared() > 0.01) {
            float want = (float) Math.toDegrees(Math.atan2(-way.getX(), way.getZ()));
            yaw += Location.normalizeYaw(want - yaw) * 0.3f;
        }
        if (d < reach - 0.6) {
            // Too close, or even inside the boss: step back.
            Location back = at.clone().add(d < 0.1 ? new Vector(0.3, 0, 0) : way.clone().multiply(-0.3 / d));
            Location floor = Arena.ground(back);
            if (floor != null && Math.abs(floor.getY() - at.getY()) < 1.6 && f.inArena(floor)) {
                at = floor;
                walked += 0.3;
            }
        }
        if (d > reach) {
            Location next = at.clone().add(way.normalize().multiply(Math.min(0.26, d - reach)));
            next.setY(at.getY());
            Location floor = Arena.ground(next);
            if (floor != null && Math.abs(floor.getY() - at.getY()) < 4 && f.inArena(floor)) {
                floor.setY(at.getY() + Math.clamp(floor.getY() - at.getY(), -0.4, 0.4));
                at = floor;
                walked += 0.26;
            }
            if (d > reach + 0.6) {
                return;
            }
        }
        if (age - swungAt < 24 || Math.abs(to.getLocation().getY() - at.getY()) > 3) {
            return;
        }
        swungAt = age;
        f.sound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1.2f);
        if (to == f.boss) {
            f.helped(f.config.getDouble("beanboy.damage"));
        } else if (keeper.getHealth() > 6) {
            keeper.setHealth(keeper.getHealth() - 6);
            keeper.playHurtAnimation(0);
        } else {
            f.burst(keeper.getLocation(), 15);
            keeper.remove();
        }
    }

    private void show() {
        Location shown = at.clone();
        shown.setYaw(yaw);
        shown.setPitch(0);
        for (int i = 0; i < parts.size(); i++) {
            BlockDisplay d = displays.get(i);
            d.teleport(shown);
            d.setInterpolationDelay(0);
            d.setTransformationMatrix(pose(parts.get(i)));
        }
    }

    private Matrix4f pose(Part p) {
        Matrix4f m = new Matrix4f();
        int bonk = age - bonkedAt;
        if (bonk < 12) {
            // Squashed for a moment, then back up. Beans are bouncy.
            float flat = 1 - 0.45f * (float) Math.sin(Math.PI * bonk / 12);
            m.scale(2 - flat, flat, 2 - flat);
        }
        m.translate(0, Math.abs((float) Math.sin(walked * 1.6)) * 0.08f, 0).translate(p.px, p.py, p.pz);
        float leg = (float) Math.sin(walked * 1.6) * 0.55f;
        switch (p.limb) {
            case LEG_A -> m.rotateX(leg);
            case LEG_B -> m.rotateX(-leg);
            case PICKAXE -> {
                int s = age - swungAt;
                m.rotateX(s < SWING ? -1.9f + 2.3f * s / SWING : (float) Math.sin(age * 0.08) * 0.08f);
            }
            case THUMB -> m.rotateZ((float) Math.sin(age * 0.12) * 0.12f);
            default -> { }
        }
        return m.mul(p.at);
    }

    void remove() {
        f.world.spawnParticle(Particle.HAPPY_VILLAGER, at.clone().add(0, 1.4, 0), 30, 0.6, 1, 0.6, 0, null, true);
        displays.forEach(Entity::remove);
        displays.clear();
    }

    // ---- the look, from the logo, 2.8 blocks tall and facing +z --------------

    private static List<Part> model() {
        List<Part> m = new ArrayList<>();
        float[] widths = {0.4f, 0.54f, 0.58f, 0.55f, 0.52f, 0.54f, 0.53f, 0.48f, 0.34f};
        float each = 0.235f;
        for (int n = 0; n < widths.length; n++) {
            float u = (n + 0.5f) / widths.length * 2 - 1;
            float strip = widths[n] * 1.155f;
            for (int i = 0; i < 3; i++) {
                m.add(new Part(Material.RED_TERRACOTTA, Limb.BODY, new Matrix4f().translate(0, 0, 0.14f * u * u - 0.05f).rotateY((float) (i * Math.PI / 3))
                        .translate(-strip / 2, 0.62f + n * each, -widths[n]).scale(strip, each + 0.01f + i * 0.003f, 2 * widths[n]), 0, 0, 0));
            }
        }
        float z = 0.5f;
        for (int side = -1; side <= 1; side += 2) {
            box(m, Material.BLACK_CONCRETE, side * 0.2f - 0.1f, 1.98f, z, 0.2f, 0.25f, 0.05f);
            box(m, Material.SMOOTH_QUARTZ, side * 0.2f, 2.11f, z + 0.045f, 0.08f, 0.08f, 0.02f);
            m.add(new Part(Material.BLACK_TERRACOTTA, Limb.BODY, new Matrix4f().translate(side * 0.2f, 2.32f, z).rotateZ(side * -0.2f)
                    .translate(-0.12f, 0, 0).scale(0.24f, 0.05f, 0.05f), 0, 0, 0));
            // The corners of a big grin.
            box(m, Material.BLACK_CONCRETE, side * 0.24f - 0.05f, 1.82f, z, 0.1f, 0.09f, 0.05f);
            Limb leg = side < 0 ? Limb.LEG_A : Limb.LEG_B;
            m.add(new Part(Material.BLACK_TERRACOTTA, leg, new Matrix4f().translate(-0.07f, -0.66f, -0.07f).scale(0.14f, 0.7f, 0.14f), side * 0.25f, 0.68f, 0));
            m.add(new Part(Material.BLACK_TERRACOTTA, leg, new Matrix4f().translate(-0.13f, -0.68f, -0.1f).scale(0.26f, 0.14f, 0.42f), side * 0.25f, 0.68f, 0));
        }
        box(m, Material.BLACK_CONCRETE, -0.22f, 1.7f, z + 0.005f, 0.44f, 0.16f, 0.05f);
        box(m, Material.RED_CONCRETE, -0.13f, 1.69f, z + 0.03f, 0.26f, 0.07f, 0.04f);
        box(m, Material.TERRACOTTA, 0.16f, 2.42f, 0.36f, 0.16f, 0.12f, 0.14f);
        // His left arm: out to the side, up at the elbow, and a thumb.
        float ax = 0.54f;
        float ay = 1.72f;
        limb(m, Limb.THUMB, new Matrix4f().rotateZ(-0.5f).translate(0, -0.07f, -0.07f).scale(0.45f, 0.14f, 0.14f), ax, ay);
        limb(m, Limb.THUMB, new Matrix4f().translate(0.36f, -0.22f, -0.07f).scale(0.14f, 0.42f, 0.14f), ax, ay);
        limb(m, Limb.THUMB, new Matrix4f().translate(0.28f, 0.16f, -0.12f).scale(0.32f, 0.28f, 0.26f), ax, ay);
        limb(m, Limb.THUMB, new Matrix4f().translate(0.3f, 0.42f, -0.06f).scale(0.12f, 0.24f, 0.12f), ax, ay);
        // His right arm, with the diamond pickaxe over the shoulder.
        limb(m, Limb.PICKAXE, new Matrix4f().rotateX(0.9f).translate(-0.14f, -0.5f, -0.07f).scale(0.14f, 0.55f, 0.14f), -ax, ay);
        limb(m, Limb.PICKAXE, new Matrix4f().translate(-0.22f, -0.46f, 0.28f).scale(0.28f, 0.26f, 0.28f), -ax, ay);
        Matrix4f tool = new Matrix4f().translate(-0.08f, -0.33f, 0.42f).rotateX(0.35f);
        limb(m, Limb.PICKAXE, new Matrix4f(tool).translate(-0.06f, -0.45f, -0.06f).scale(0.12f, 1.9f, 0.12f), -ax, ay, Material.OAK_PLANKS);
        limb(m, Limb.PICKAXE, new Matrix4f(tool).translate(-0.08f, 1.32f, -0.42f).scale(0.16f, 0.2f, 0.84f), -ax, ay, Material.DIAMOND_BLOCK);
        for (int end = -1; end <= 1; end += 2) {
            limb(m, Limb.PICKAXE, new Matrix4f(tool).translate(0, 1.42f, end * 0.4f).rotateX(end * 0.65f).translate(-0.078f, -0.1f, end < 0 ? -0.45f : 0)
                    .scale(0.156f, 0.18f, 0.45f), -ax, ay, Material.DIAMOND_BLOCK);
        }
        return m;
    }

    private static void limb(List<Part> m, Limb limb, Matrix4f at, float px, float py) {
        limb(m, limb, at, px, py, Material.BLACK_TERRACOTTA);
    }

    private static void limb(List<Part> m, Limb limb, Matrix4f at, float px, float py, Material block) {
        m.add(new Part(block, limb, at, px, py, 0));
    }

    private static void box(List<Part> m, Material block, float x, float y, float z, float w, float h, float d) {
        m.add(new Part(block, Limb.BODY, new Matrix4f().translate(x, y, z).scale(w, h, d), 0, 0, 0));
    }
}
