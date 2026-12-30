package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.joml.Matrix4f;

/**
 * The crown, floating shards and shield. They are ordinary blocks shown as
 * displays that ride the boss, so no resource pack is needed.
 */
final class BossLook {
    private static final int STEP = 4;
    private static final int SPIKES = 8;
    private static final int SHARDS = 5;

    private final LivingEntity boss;
    private final List<BlockDisplay> crown = new ArrayList<>();
    private final List<BlockDisplay> shards = new ArrayList<>();
    private final List<BlockDisplay> brushes = new ArrayList<>();
    private BlockDisplay shield;
    private final Kind kind;
    private double spin;
    private float facing;

    BossLook(LivingEntity boss, Kind kind) {
        this.boss = boss;
        this.kind = kind;
        if (kind == Kind.HOLLOW) {
            king();
        } else if (kind == Kind.SUCKALOT) {
            vacuum();
        }
        orbit();
    }

    private void king() {
        float r = 0.86f;
        // The band, then a ring of spikes with taller ones at the corners.
        for (int side = 0; side < 4; side++) {
            BlockDisplay band = ride(Material.GOLD_BLOCK.createBlockData());
            band.setTransformationMatrix(head().rotateY((float) (side * Math.PI / 2))
                    .translate(-r, 0f, r - 0.14f).scale(2 * r, 0.32f, 0.14f));
            crown.add(band);
        }
        for (int i = 0; i < SPIKES; i++) {
            boolean corner = i % 2 == 1;
            float out = corner ? r * 1.414f : r;
            BlockDisplay spike = ride((corner ? Material.GOLD_BLOCK : Material.AMETHYST_BLOCK).createBlockData());
            spike.setTransformationMatrix(head().rotateY((float) (i * Math.PI / 4)).translate(0, 0.25f, out - 0.12f)
                    .rotateY((float) (Math.PI / 4)).translate(-0.12f, 0, -0.12f).scale(0.24f, corner ? 0.95f : 0.6f, 0.24f));
            crown.add(spike);
        }
        for (int i = 0; i < SHARDS; i++) {
            shards.add(ride((i % 2 == 0 ? Material.CRYING_OBSIDIAN : Material.AMETHYST_BLOCK).createBlockData()));
        }
    }

    /** A chunky robot vacuum with mean little LED eyes, drawn facing +z. */
    private void vacuum() {
        float r = 2.4f;
        float strip = r * 0.828f;
        for (int i = 0; i < 4; i++) {
            float a = (float) (i * Math.PI / 4);
            // Four crossed slabs make an eight-sided body, each a hair taller so they don't flicker.
            part(Material.BLACK_CONCRETE, base().rotateY(a), -strip / 2, 0.15f, -r, strip, 1.9f + i * 0.004f, 2 * r);
            part(Material.LIGHT_GRAY_CONCRETE, base().rotateY(a), -strip * 0.42f, 2.05f, -r * 0.84f, strip * 0.84f, 0.2f + i * 0.004f, 1.68f * r);
        }
        part(Material.GRAY_CONCRETE, base(), -0.6f, 2.25f, -0.9f, 1.2f, 0.4f, 1.2f);
        part(Material.REDSTONE_BLOCK, base(), -0.25f, 2.25f, 0.9f, 0.5f, 0.12f, 0.5f);
        // The bumper and the mouth.
        part(Material.GRAY_CONCRETE, base(), -1.05f, 0.1f, r - 0.1f, 2.1f, 0.5f, 0.25f);
        for (int side = -1; side <= 1; side += 2) {
            BlockDisplay eye = part(Material.SEA_LANTERN, base().translate(side * 0.55f, 1.3f, r + 0.02f).rotateZ(side * 0.42f),
                    -0.36f, -0.14f, 0f, 0.72f, 0.28f, 0.08f);
            eye.setBlock(Material.REDSTONE_BLOCK.createBlockData());
            eye.setBrightness(new Display.Brightness(15, 15));
            BlockDisplay glint = part(Material.SHROOMLIGHT, base().translate(side * 0.5f, 1.27f, r + 0.05f), -0.09f, -0.09f, 0f, 0.18f, 0.18f, 0.08f);
            glint.setBrightness(new Display.Brightness(15, 15));
        }
        for (int i = 0; i < 2; i++) {
            brushes.add(ride(Material.WHITE_WOOL.createBlockData()));
            crown.add(brushes.get(i));
        }
    }

    private Matrix4f base() {
        return new Matrix4f().translate(0, -(float) kind.seat, 0);
    }

    private BlockDisplay part(Material block, Matrix4f at, float x, float y, float z, float w, float h, float d) {
        BlockDisplay b = ride(block.createBlockData());
        b.setTransformationMatrix(at.translate(x, y, z).scale(w, h, d));
        crown.add(b);
        return b;
    }

    /** From the riding point at the top of the hitbox to the top of the helmet. */
    private Matrix4f head() {
        return new Matrix4f().translate(0, HEAD_TOP - (float) kind.seat, 0);
    }

    private static final float HEAD_TOP = 5.85f;

    private BlockDisplay ride(BlockData block) {
        BlockDisplay d = boss.getWorld().spawn(boss.getLocation(), BlockDisplay.class, e -> {
            e.setPersistent(false);
            e.setBlock(block);
            e.setBrightness(new Display.Brightness(13, 13));
            e.setInterpolationDuration(STEP);
            e.setTeleportDuration(1);
            e.setViewRange(2f);
        });
        boss.addPassenger(d);
        return d;
    }

    void tick(int tick) {
        // The vacuum hides a magma cube, which keeps turning itself its own way.
        float yaw = kind == Kind.SUCKALOT ? facing : boss.getYaw();
        crown.forEach(d -> d.setRotation(yaw, 0));
        if (tick % STEP == 0) {
            orbit();
        }
    }

    private void orbit() {
        spin += 0.2;
        float down = -(float) kind.seat;
        for (int i = 0; i < shards.size(); i++) {
            double a = spin + i * 2 * Math.PI / SHARDS;
            float y = down + 3.6f + (float) Math.sin(spin * 1.3 + i * 2) * 0.8f;
            shards.get(i).setInterpolationDelay(0);
            shards.get(i).setTransformationMatrix(new Matrix4f()
                    .translate((float) Math.cos(a) * 2.6f, y, (float) Math.sin(a) * 2.6f)
                    .rotateY((float) -a).rotateZ(0.5f).rotateX((float) spin)
                    .scale(0.3f, 0.95f, 0.3f).translate(-0.5f, -0.5f, -0.5f));
        }
        for (int i = 0; i < brushes.size(); i++) {
            brushes.get(i).setInterpolationDelay(0);
            brushes.get(i).setTransformationMatrix(base().translate(i == 0 ? 1.7f : -1.7f, 0.05f, 1.7f)
                    .rotateY((float) (i == 0 ? spin * 5 : -spin * 5)).translate(-0.9f, 0, -0.06f).scale(1.8f, 0.08f, 0.12f));
        }
        if (shield != null) {
            shield.setInterpolationDelay(0);
            shield.setTransformationMatrix(new Matrix4f().translate(0, down + (float) kind.height * 0.55f, 0)
                    .rotateY((float) spin * 0.5f).scale(shieldWidth(), (float) kind.height * 1.25f, shieldWidth()).translate(-0.5f, -0.5f, -0.5f));
        }
    }

    private float shieldWidth() {
        return kind == Kind.HOLLOW ? 4.4f : (float) Math.max(5.6, kind.halfWidth * 3.4);
    }

    void shield(boolean on) {
        if (on && shield == null) {
            shield = ride(Material.PURPLE_STAINED_GLASS.createBlockData());
            orbit();
        } else if (!on && shield != null) {
            shield.remove();
            shield = null;
        }
    }

    /** Riders come off for a teleport and go straight back on. */
    void face(float yaw) {
        facing = yaw;
    }

    void teleport(Location to) {
        List<BlockDisplay> all = all();
        all.forEach(boss::removePassenger);
        boss.teleport(to);
        all.forEach(d -> {
            d.teleport(to);
            boss.addPassenger(d);
        });
    }

    private List<BlockDisplay> all() {
        List<BlockDisplay> all = new ArrayList<>(crown);
        all.addAll(shards);
        if (shield != null) {
            all.add(shield);
        }
        return all;
    }

    void remove() {
        all().forEach(BlockDisplay::remove);
    }
}
