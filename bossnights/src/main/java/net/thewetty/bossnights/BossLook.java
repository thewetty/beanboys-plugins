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
    /** The two loops of the wind-up key. */
    private final List<BlockDisplay> wings = new ArrayList<>();
    private boolean winding = true;
    /** Jasper, tucked in. Empty when he is up. */
    private final List<BlockDisplay> loaf = new ArrayList<>();
    private final List<BlockDisplay> chest = new ArrayList<>();
    private BlockDisplay shield;
    private final Kind kind;
    private double spin;
    private double keyTurn;
    private float facing;

    BossLook(LivingEntity boss, Kind kind) {
        this.boss = boss;
        this.kind = kind;
        if (kind == Kind.HOLLOW) {
            king();
        } else if (kind == Kind.SUCKALOT) {
            vacuum();
        } else if (kind == Kind.BEANIS) {
            bean();
        } else if (kind == Kind.JASPER) {
            bib();
        } else if (kind == Kind.MULLET) {
            mullet();
        } else if (kind == Kind.GIGA) {
            giga();
        } else if (kind == Kind.WEEPINGTON) {
            hat();
        } else if (kind == Kind.CONDUCTOR) {
            cap();
        } else if (kind == Kind.CLANK) {
            key();
        }
        orbit();
    }

    float facing() {
        return facing;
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

    /** A mournful peanut in an old open car. */
    private void bean() {
        Material paint = Material.CYAN_CONCRETE;
        // The car, five and a half blocks long.
        car(paint, -1.5f, 0.35f, -2.7f, 3f, 0.7f, 5.4f);
        car(paint, -1.42f, 1.05f, 1.05f, 2.84f, 0.55f, 1.6f);
        car(paint, -1.42f, 1.05f, -2.65f, 2.84f, 0.55f, 1.05f);
        car(Material.BLACK_CONCRETE, -1.3f, 1f, -1.6f, 2.6f, 0.12f, 2.65f);
        car(Material.BROWN_TERRACOTTA, -1.15f, 1.05f, -1.65f, 2.3f, 1.25f, 0.3f);
        car(Material.LIGHT_GRAY_CONCRETE, -1.6f, 0.4f, 2.65f, 3.2f, 0.28f, 0.2f);
        car(Material.LIGHT_GRAY_CONCRETE, -1.6f, 0.4f, -2.85f, 3.2f, 0.28f, 0.2f);
        car(Material.BLACK_CONCRETE, -0.7f, 0.8f, 2.68f, 1.4f, 0.45f, 0.06f);
        car(Material.WHITE_TERRACOTTA, -0.4f, 0.45f, 2.84f, 0.8f, 0.2f, 0.04f);
        car(Material.BLACK_CONCRETE, -1.35f, 1.6f, 0.95f, 2.7f, 0.2f, 0.4f);
        for (int side = -1; side <= 1; side += 2) {
            car(paint, side * 1.41f - 0.09f, 1.05f, -1.6f, 0.18f, 0.6f, 2.65f);
            car(Material.LIGHT_GRAY_CONCRETE, side * 1.515f - 0.02f, 0.85f, -2.6f, 0.04f, 0.1f, 5.2f);
            car(Material.LIGHT_GRAY_CONCRETE, side * 1.3f - 0.05f, 1.6f, 1.1f, 0.1f, 1.05f, 0.1f);
            car(Material.LIGHT_GRAY_CONCRETE, side * 1.7f - 0.17f, 1.65f, 0.75f, 0.34f, 0.3f, 0.12f);
            car(Material.REDSTONE_BLOCK, side * 1.15f - 0.2f, 0.75f, -2.75f, 0.4f, 0.25f, 0.06f);
            part(Material.SEA_LANTERN, base(), side * 1.12f - 0.25f, 0.78f, 2.66f, 0.5f, 0.5f, 0.1f).setBrightness(new Display.Brightness(15, 15));
            for (int end = -1; end <= 1; end += 2) {
                for (int i = 0; i < 2; i++) {
                    part(Material.BLACK_CONCRETE, base().translate(side * 1.52f, 0.5f, end * 1.75f).rotateX((float) (i * Math.PI / 4)), -0.17f, -0.42f, -0.42f, 0.34f + i * 0.01f, 0.84f, 0.84f);
                }
                car(Material.LIGHT_GRAY_CONCRETE, side * 1.7f - 0.02f, 0.3f, end * 1.75f - 0.2f, 0.04f, 0.4f, 0.4f);
            }
        }
        car(Material.LIGHT_GRAY_CONCRETE, -1.35f, 2.6f, 1.1f, 2.7f, 0.1f, 0.1f);
        car(Material.BLACK_CONCRETE, -0.4f, 2.42f, 1.0f, 0.8f, 0.24f, 0.1f);
        car(Material.LIGHT_BLUE_CONCRETE, -0.35f, 2.46f, 0.98f, 0.7f, 0.16f, 0.03f);
        // The steering wheel, tilted towards him.
        for (int i = 0; i < 8; i++) {
            part(Material.BLACK_CONCRETE, base().translate(0, 2.35f, 0.85f).rotateX(-0.45f).rotateZ((float) (i * Math.PI / 4)), -0.24f, 0.5f, -0.05f, 0.48f, 0.1f, 0.1f);
        }
        car(Material.BLACK_CONCRETE, -0.06f, 1.7f, 0.85f, 0.12f, 0.75f, 0.12f);
        // The driver: two round halves with a waist between them, like any peanut.
        float[] widths = {1.05f, 1.16f, 1.14f, 0.98f, 0.78f, 0.86f, 1.0f, 1.03f, 0.96f, 0.72f};
        float z = -0.35f;
        for (int n = 0; n < widths.length; n++) {
            float strip = widths[n] * 1.155f;
            for (int i = 0; i < 3; i++) {
                part(n == widths.length - 1 ? Material.BROWN_TERRACOTTA : Material.SMOOTH_SANDSTONE, base().translate(0, 0, z).rotateY((float) (i * Math.PI / 3)),
                        -strip / 2, 1.1f + n * 0.45f, -widths[n], strip, 0.46f + i * 0.004f, 2 * widths[n]);
            }
        }
        // The brown patch runs down one side of his forehead.
        part(Material.BROWN_TERRACOTTA, base(), -0.1f, 4.85f, z + 0.62f, 0.55f, 0.32f, 0.37f);
        // The pattern of the shell.
        for (float y : new float[] {1.95f, 2.45f, 4.72f}) {
            float r = y < 3 ? 1.18f : 1.05f;
            float strip = r * 1.155f;
            for (int i = 0; i < 3; i++) {
                part(Material.BIRCH_PLANKS, base().translate(0, 0, z).rotateY((float) (i * Math.PI / 3)), -strip / 2, y, -r, strip, 0.06f + i * 0.003f, 2 * r);
            }
        }
        for (int i = 0; i < 6; i++) {
            part(Material.BIRCH_PLANKS, base().translate(0, 0, z).rotateY((float) (i * Math.PI / 3 + 0.3)), -0.03f, 1.6f, 1.12f, 0.06f, 0.9f, 0.09f);
        }
        float face = z + 1.0f;
        for (int side = -1; side <= 1; side += 2) {
            part(Material.BIRCH_PLANKS, base(), side * 0.33f - 0.21f, 4.17f, face - 0.02f, 0.42f, 0.42f, 0.06f);
            part(Material.BLACK_CONCRETE, base(), side * 0.33f - 0.16f, 4.22f, face + 0.02f, 0.32f, 0.32f, 0.07f);
            part(Material.SMOOTH_QUARTZ, base(), side * 0.33f + 0.03f, 4.42f, face + 0.08f, 0.07f, 0.07f, 0.02f);
            // A mouth with both corners down.
            part(Material.BLACK_CONCRETE, base().translate(side * 0.2f, 3.8f, face - 0.12f).rotateZ(side * -0.6f), side < 0 ? -0.24f : 0f, -0.08f, 0f, 0.24f, 0.08f, 0.16f);
            // Stubby arms, reaching for the wheel.
            part(Material.SMOOTH_SANDSTONE, base().translate(side * 1.12f, 2.75f, z + 0.1f).rotateY(side * -0.55f).rotateX(0.35f), -0.17f, -0.17f, 0f, 0.34f, 0.34f, 1.15f);
        }
        part(Material.BLACK_CONCRETE, base(), -0.2f, 3.73f, face - 0.12f, 0.4f, 0.08f, 0.16f);
        part(Material.SMOOTH_SANDSTONE, base(), -0.06f, 4f, face, 0.12f, 0.24f, 0.12f);
    }

    private void car(Material block, float x, float y, float z, float w, float h, float d) {
        part(block, base(), x, y, z, w, h, d);
    }

    /** Grey all over, except for his white chest. */
    private void bib() {
        int before = crown.size();
        part(Material.WHITE_WOOL, base(), -0.7f, 1.35f, 2.55f, 1.4f, 1.5f, 0.75f);
        for (int i = 0; i < 4; i++) {
            part(Material.GRAY_WOOL, base(), -0.83f, 3.0f, -2.6f + i * 1.25f, 1.66f, 0.42f, 0.3f);
        }
        chest.addAll(crown.subList(before, crown.size()));
    }

    /** Jasper with his paws tucked in: a very round cat. The mob itself is out of sight meanwhile. */
    void loaf(boolean on) {
        if (on == !loaf.isEmpty()) {
            return;
        }
        boss.setInvisible(on);
        if (!on) {
            loaf.forEach(BlockDisplay::remove);
            crown.removeAll(loaf);
            loaf.clear();
            bib();
            return;
        }
        chest.forEach(BlockDisplay::remove);
        crown.removeAll(chest);
        chest.clear();
        int before = crown.size();
        Material fur = Material.LIGHT_GRAY_CONCRETE;
        Material dark = Material.GRAY_CONCRETE;
        float[] widths = {2.1f, 2.4f, 2.42f, 2.25f, 1.95f, 1.45f};
        for (int n = 0; n < widths.length; n++) {
            float strip = widths[n] * 0.828f * 1.05f;
            for (int i = 0; i < 4; i++) {
                part(fur, base().translate(0, 0, -0.5f).scale(1, 1, 1.12f).rotateY((float) (i * Math.PI / 4)), -strip / 2, n * 0.6f, -widths[n], strip, 0.61f + i * 0.004f, 2 * widths[n]);
            }
        }
        // White from the chin to the paws.
        part(Material.WHITE_WOOL, base(), -1.05f, 0.05f, 1.9f, 2.1f, 1.9f, 0.7f);
        part(fur, base(), -1.15f, 1.55f, 1.35f, 2.3f, 1.7f, 1.6f);
        part(Material.WHITE_WOOL, base(), -0.42f, 1.62f, 2.93f, 0.84f, 0.42f, 0.16f);
        part(Material.PINK_TERRACOTTA, base(), -0.15f, 2.0f, 2.95f, 0.3f, 0.2f, 0.17f);
        for (int side = -1; side <= 1; side += 2) {
            part(Material.BLACK_CONCRETE, base().translate(side * 0.62f, 2.33f, 2.93f).rotateZ(side * -0.18f), -0.28f, 0f, 0f, 0.56f, 0.09f, 0.05f);
            part(dark, base().translate(side * 0.3f, 2.75f, 2.93f).rotateZ(side * -0.12f), -0.06f, 0f, 0f, 0.12f, 0.46f, 0.04f);
            part(dark, base().translate(side * 0.82f, 1.95f, 2.93f).rotateZ(side * 0.25f), -0.25f, 0f, 0f, 0.5f, 0.08f, 0.04f);
            part(fur, base().translate(side * 0.78f, 3.15f, 1.95f).rotateZ(side * -0.2f), -0.34f, 0f, 0f, 0.68f, 0.42f, 0.35f);
            part(fur, base().translate(side * 0.84f, 3.5f, 1.97f).rotateZ(side * -0.2f), -0.18f, 0f, 0f, 0.36f, 0.36f, 0.3f);
            part(Material.PINK_TERRACOTTA, base().translate(side * 0.8f, 3.2f, 2.28f).rotateZ(side * -0.2f), -0.18f, 0f, 0f, 0.36f, 0.4f, 0.04f);
            // Paws, with stripes.
            part(fur, base(), side * 0.95f - 0.5f, 0f, 1.7f, 1f, 0.62f, 1.05f);
            for (int i = 0; i < 2; i++) {
                part(dark, base(), side * 0.95f - 0.51f, 0.01f, 1.95f + i * 0.35f, 1.02f, 0.63f, 0.12f);
            }
        }
        part(dark, base(), -0.06f, 2.7f, 2.93f, 0.12f, 0.56f, 0.04f);
        for (int i = 0; i < 3; i++) {
            part(dark, base(), -1.5f + i * 0.12f, 3.05f, -2.0f + i * 0.9f, 3f - i * 0.24f, 0.1f, 0.18f);
        }
        loaf.addAll(crown.subList(before, crown.size()));
    }

    // ---- the two whose whole body is blocks, and moves -----------------

    /** What the body is doing. The others ignore this. */
    enum Act { REST, RISE, DROP, STARE, DROOP, REACH, JUMP, CROUCH, SPIN, FREEZE, FLASH, ARMS }

    private enum Limb { ALL, HEAD, LEFT, RIGHT, LEG_A, LEG_B, NECK }

    private record Piece(BlockDisplay shown, Limb limb, Matrix4f at) {}

    private final List<Piece> pieces = new ArrayList<>();
    private Act act = Act.REST;
    private int since;
    private double walked;
    private Location was;
    private float neck = 1.6f;
    private float tilt;
    private float nod;
    private float reach;

    void act(Act next) {
        if (next != act) {
            act = next;
            since = 0;
        }
    }

    /** The neck lies down in front of him, this long. */
    void reach(float length) {
        reach = length;
        act(Act.REACH);
    }

    private void piece(Limb limb, Material block, Matrix4f at, float x, float y, float z, float w, float h, float d) {
        BlockDisplay b = ride(block.createBlockData());
        b.setInterpolationDuration(2);
        b.setBrightness(new Display.Brightness(15, 15));
        crown.add(b);
        pieces.add(new Piece(b, limb, at.translate(x, y, z).scale(w, h, d)));
    }

    private void piece(Limb limb, Material block, float x, float y, float z, float w, float h, float d) {
        piece(limb, block, new Matrix4f(), x, y, z, w, h, d);
    }

    private void pose() {
        since += 2;
        Location now = boss.getLocation();
        if (was != null) {
            walked += Math.min(1, Math.hypot(now.getX() - was.getX(), now.getZ() - was.getZ()));
        }
        was = now;
        if (kind == Kind.GIGA) {
            float length = switch (act) {
                case RISE -> 4.5f;
                case DROP -> 0.4f;
                case STARE -> 5.2f;
                case REACH -> reach;
                case DROOP -> 0.9f;
                default -> 1.6f;
            };
            float lean = act == Act.REACH ? 1.42f : act == Act.DROOP ? 0.55f : 0;
            float quick = act == Act.REACH || act == Act.DROP ? 0.34f : 0.12f;
            neck += (length - neck) * quick * 1.6f;
            tilt += (lean - tilt) * quick * 1.6f;
            nod += ((act == Act.STARE ? 0.35f : act == Act.DROOP ? 0.3f : 0) - nod) * 0.2f;
        }
        Matrix4f[] poses = new Matrix4f[Limb.values().length];
        for (Limb limb : Limb.values()) {
            poses[limb.ordinal()] = kind == Kind.GIGA ? stretch(limb) : dance(limb);
        }
        for (Piece p : pieces) {
            p.shown.setInterpolationDelay(0);
            p.shown.setTransformationMatrix(base().mul(poses[p.limb.ordinal()]).mul(p.at));
        }
    }

    private Matrix4f stretch(Limb limb) {
        if (limb == Limb.ALL) {
            return new Matrix4f();
        }
        float sway = act == Act.REST ? (float) Math.sin(walked * 0.9) * 0.05f : 0;
        Matrix4f m = new Matrix4f().translate(0, 0.35f, 0).rotateX(tilt).rotateZ(sway);
        return limb == Limb.NECK ? m.scale(1, neck, 1) : m.translate(0, neck, 0).rotateX(nod);
    }

    private Matrix4f dance(Limb limb) {
        float beat = (float) Math.sin(since * 0.3);
        float up = Math.abs((float) Math.sin(walked * 1.3)) * 0.12f + (act == Act.REST ? Math.abs(beat) * 0.05f : 0);
        float low = act == Act.CROUCH ? 0.75f : act == Act.DROOP ? 0.25f : 0;
        if (act == Act.JUMP) {
            up = 1.3f * Math.abs((float) Math.sin(since * Math.PI / 16));
        }
        Matrix4f m = new Matrix4f().rotateY(act == Act.SPIN ? since * 0.35f : 0).translate(0, up - low, 0);
        float step = (float) Math.sin(walked * 1.3) * 0.6f;
        return switch (limb) {
            case HEAD -> m.translate(0, 3.3f, 0).rotateX(act == Act.DROOP ? beat * 0.2f + 0.15f : act == Act.REST ? beat * 0.06f : 0).translate(0, -3.3f, 0);
            case LEG_A, LEG_B -> m.translate(limb == Limb.LEG_A ? -0.32f : 0.32f, 1.7f, 0).rotateX(limb == Limb.LEG_A ? step : -step).scale(1, 1 - low / 1.7f, 1);
            case LEFT -> {
                m.translate(0.64f, 3.15f, 0);
                yield switch (act) {
                    case FLASH -> m.rotateY(-0.5f).rotateX(-2.35f);
                    case FREEZE -> m.rotateZ(2.5f);
                    case ARMS -> m.rotateZ(1.5f);
                    case DROOP -> m.rotateY(-0.5f - 0.2f * beat).rotateX(-1.4f);
                    case JUMP, SPIN -> m.rotateZ(2.2f + beat * 0.4f);
                    default -> m.rotateZ(0.14f).rotateX(-step);
                };
            }
            case RIGHT -> {
                m.translate(-0.64f, 3.15f, 0);
                yield switch (act) {
                    case RISE, DROP -> m.rotateX(-2.7f + (act == Act.DROP ? Math.min(1.6f, since * 0.4f) : 0));
                    case ARMS -> m.rotateZ(-1.5f);
                    case DROOP -> m.rotateY(0.5f + 0.2f * beat).rotateX(-1.4f);
                    case JUMP, SPIN -> m.rotateZ(-2.2f - beat * 0.4f);
                    default -> m.rotateZ(-0.14f).rotateX(step);
                };
            }
            default -> m;
        };
    }

    /** Headband, sunglasses, windbreaker, fanny pack. Business in the front, party in the back. */
    private void mullet() {
        Material skin = Material.WHITE_TERRACOTTA;
        Material hair = Material.BROWN_WOOL;
        Material purple = Material.PURPLE_CONCRETE;
        Material teal = Material.CYAN_CONCRETE;
        Material pink = Material.PINK_CONCRETE;
        Material black = Material.BLACK_CONCRETE;
        // Windbreaker.
        piece(Limb.ALL, purple, -0.64f, 1.55f, -0.38f, 1.28f, 1.2f, 0.76f);
        piece(Limb.ALL, pink, -0.65f, 2.5f, -0.39f, 1.3f, 0.2f, 0.78f);
        piece(Limb.ALL, teal, -0.66f, 2.7f, -0.4f, 1.32f, 0.6f, 0.8f);
        piece(Limb.ALL, black, -0.34f, 1.6f, 0.36f, 0.68f, 1.68f, 0.06f);
        piece(Limb.ALL, pink, -0.31f, 1.6f, 0.37f, 0.62f, 1.69f, 0.06f);
        piece(Limb.ALL, Material.WHITE_CONCRETE, -0.24f, 1.6f, 0.38f, 0.48f, 1.7f, 0.07f);
        // The splash on the T-shirt.
        for (int i = 0; i < 3; i++) {
            piece(Limb.ALL, i == 1 ? purple : teal, new Matrix4f().translate(0, 2.32f + i * 0.13f, 0.44f).rotateZ(0.5f), -0.17f, -0.045f, 0, 0.34f, 0.09f, 0.03f);
        }
        for (int side = -1; side <= 1; side += 2) {
            piece(Limb.ALL, purple, new Matrix4f().translate(side * 0.3f, 3.25f, 0.2f).rotateY(side * 0.4f), -0.12f, 0, -0.45f, 0.24f, 0.26f, 0.62f);
            piece(Limb.ALL, Material.GOLD_BLOCK, new Matrix4f().translate(0, 2.82f, 0.46f).rotateZ(side * -0.45f), side < 0 ? -0.06f : 0f, 0, 0, 0.07f, 0.5f, 0.05f);
        }
        piece(Limb.ALL, Material.GOLD_BLOCK, -0.09f, 2.78f, 0.46f, 0.18f, 0.08f, 0.06f);
        // Fanny pack.
        piece(Limb.ALL, pink, -0.67f, 1.62f, -0.41f, 1.34f, 0.12f, 0.82f);
        piece(Limb.ALL, Material.MAGENTA_CONCRETE, -0.45f, 1.42f, 0.4f, 0.9f, 0.46f, 0.3f);
        piece(Limb.ALL, Material.LIME_CONCRETE, -0.4f, 1.76f, 0.69f, 0.8f, 0.06f, 0.03f);
        piece(Limb.ALL, black, -0.36f, 1.64f, 0.69f, 0.72f, 0.05f, 0.03f);
        // Head.
        piece(Limb.HEAD, skin, -0.22f, 3.2f, -0.2f, 0.44f, 0.4f, 0.4f);
        piece(Limb.HEAD, skin, -0.5f, 3.5f, -0.45f, 1f, 1.05f, 0.9f);
        piece(Limb.HEAD, skin, -0.1f, 3.84f, 0.44f, 0.2f, 0.26f, 0.16f);
        piece(Limb.HEAD, Material.BROWN_TERRACOTTA, -0.27f, 3.74f, 0.44f, 0.54f, 0.13f, 0.14f);
        piece(Limb.HEAD, Material.TERRACOTTA, -0.14f, 3.63f, 0.44f, 0.28f, 0.05f, 0.03f);
        piece(Limb.HEAD, black, -0.54f, 4.13f, 0.42f, 1.08f, 0.07f, 0.1f);
        for (int side = -1; side <= 1; side += 2) {
            piece(Limb.HEAD, black, new Matrix4f().translate(side * 0.27f, 4.06f, 0.45f).rotateZ(side * 0.12f), -0.24f, -0.12f, 0, 0.48f, 0.25f, 0.1f);
            piece(Limb.HEAD, Material.BLUE_CONCRETE, new Matrix4f().translate(side * 0.27f, 4.06f, 0.54f).rotateZ(side * 0.12f), -0.19f, -0.08f, 0, 0.38f, 0.17f, 0.03f);
            piece(Limb.HEAD, Material.LIGHT_BLUE_CONCRETE, new Matrix4f().translate(side * 0.27f, 4.06f, 0.56f).rotateZ(side * 0.12f), -0.14f, 0.02f, 0, 0.16f, 0.04f, 0.02f);
            piece(Limb.HEAD, black, side * 0.52f - 0.03f, 4.08f, -0.15f, 0.06f, 0.08f, 0.62f);
            piece(Limb.HEAD, skin, side * 0.54f - 0.05f, 3.88f, -0.08f, 0.1f, 0.26f, 0.2f);
            piece(Limb.HEAD, hair, side * 0.52f - 0.08f, 3.35f, -0.5f, 0.16f, 0.95f, 0.36f);
        }
        piece(Limb.HEAD, pink, -0.55f, 4.24f, -0.5f, 1.1f, 0.28f, 1f);
        for (int i = 0; i < 4; i++) {
            piece(Limb.HEAD, i % 2 == 0 ? teal : Material.YELLOW_CONCRETE, new Matrix4f().translate(-0.4f + i * 0.26f, 4.38f, 0.5f).rotateZ(0.6f), -0.1f, -0.03f, 0, 0.2f, 0.06f, 0.02f);
        }
        piece(Limb.HEAD, hair, -0.6f, 4.48f, -0.55f, 1.2f, 0.4f, 1.05f);
        for (int i = 0; i < 5; i++) {
            piece(Limb.HEAD, hair, new Matrix4f().translate(-0.44f + i * 0.22f, 4.8f, -0.05f).rotateY(i * 0.5f).rotateZ((i - 2) * -0.2f), -0.17f, 0, -0.4f, 0.34f, 0.22f + i % 2 * 0.08f, 0.8f);
        }
        // The party in the back.
        piece(Limb.HEAD, hair, -0.58f, 3.15f, -0.78f, 1.16f, 1.5f, 0.4f);
        for (int i = 0; i < 4; i++) {
            piece(Limb.HEAD, hair, new Matrix4f().translate(-0.42f + i * 0.28f, 3.2f, -0.62f).rotateX(0.35f).rotateY(i * 0.7f), -0.14f, -0.42f + i % 2 * 0.1f, -0.14f, 0.28f, 0.5f, 0.28f);
        }
        // Arms.
        for (Limb arm : new Limb[] {Limb.LEFT, Limb.RIGHT}) {
            float out = arm == Limb.LEFT ? 0 : -0.44f;
            piece(arm, black, out - 0.01f, -0.2f, -0.23f, 0.46f, 0.28f, 0.46f);
            piece(arm, pink, out - 0.005f, -0.38f, -0.225f, 0.45f, 0.18f, 0.45f);
            piece(arm, purple, out, -0.85f, -0.22f, 0.44f, 0.5f, 0.44f);
            piece(arm, teal, out - 0.01f, -1.05f, -0.23f, 0.46f, 0.22f, 0.46f);
            piece(arm, skin, out + 0.07f, -1.65f, -0.15f, 0.3f, 0.62f, 0.3f);
        }
        piece(Limb.LEFT, black, 0.05f, -1.45f, -0.17f, 0.34f, 0.12f, 0.34f);
        piece(Limb.LEFT, Material.LIGHT_GRAY_CONCRETE, 0.38f, -1.47f, -0.09f, 0.03f, 0.16f, 0.18f);
        // The boombox.
        piece(Limb.RIGHT, Material.GRAY_CONCRETE, -0.42f, -2.2f, -0.7f, 0.4f, 0.62f, 1.4f);
        piece(Limb.RIGHT, Material.LIGHT_GRAY_CONCRETE, -0.27f, -1.6f, -0.5f, 0.1f, 0.12f, 1f);
        for (int end = -1; end <= 1; end += 2) {
            for (int k = 0; k < 2; k++) {
                piece(Limb.RIGHT, k == 0 ? black : Material.LIGHT_GRAY_CONCRETE, new Matrix4f().translate(-0.43f - k * 0.02f, -1.92f, end * 0.44f).rotateX(0.785f), 0, -0.18f + k * 0.1f, -0.18f + k * 0.1f, 0.03f, 0.36f - k * 0.2f, 0.36f - k * 0.2f);
            }
        }
        piece(Limb.RIGHT, Material.LIME_CONCRETE, -0.44f, -1.78f, -0.14f, 0.03f, 0.08f, 0.28f);
        // Legs.
        for (Limb leg : new Limb[] {Limb.LEG_A, Limb.LEG_B}) {
            piece(leg, purple, -0.28f, -1.6f, -0.3f, 0.56f, 1.6f, 0.6f);
            piece(leg, teal, leg == Limb.LEG_A ? -0.3f : 0.27f, -1.6f, -0.1f, 0.03f, 1.6f, 0.2f);
            piece(leg, Material.WHITE_CONCRETE, -0.29f, -1.7f, -0.32f, 0.58f, 0.24f, 0.85f);
            piece(leg, pink, -0.295f, -1.56f, 0.1f, 0.59f, 0.05f, 0.2f);
        }
        pose();
    }

    /** A huge blue head on a neck that stretches. */
    private void giga() {
        Material skin = Material.LAPIS_BLOCK;
        Material hair = Material.BLUE_CONCRETE;
        Material dark = Material.BLACK_WOOL;
        piece(Limb.ALL, skin, -1.3f, 0f, -1.1f, 2.6f, 0.45f, 2.2f);
        piece(Limb.NECK, skin, -0.9f, 0f, -0.8f, 1.8f, 1.05f, 1.6f);
        piece(Limb.NECK, skin, new Matrix4f().rotateY(0.785f), -0.86f, 0f, -0.86f, 1.72f, 1.04f, 1.72f);
        // Chin, jaw, cheeks, forehead, and a flat-top wider than all of them.
        piece(Limb.HEAD, dark, -0.85f, 0f, -0.5f, 1.7f, 0.5f, 1.85f);
        piece(Limb.HEAD, dark, -1.15f, 0.4f, -1f, 2.3f, 0.55f, 2.3f);
        piece(Limb.HEAD, dark, -1.38f, 0.85f, -1.2f, 2.76f, 0.55f, 2.45f);
        piece(Limb.HEAD, skin, -1.4f, 1.35f, -1.3f, 2.8f, 2.3f, 2.6f);
        piece(Limb.HEAD, hair, -1.5f, 3.35f, -1.4f, 3f, 0.4f, 2.6f);
        piece(Limb.HEAD, hair, -1.62f, 3.6f, -1.5f, 3.24f, 0.95f, 3f);
        piece(Limb.HEAD, hair, -1.46f, 1.9f, -1.38f, 2.92f, 1.6f, 1.4f);
        // Mouth, half open.
        piece(Limb.HEAD, dark, -0.85f, 1.35f, 1.28f, 1.7f, 0.2f, 0.08f);
        piece(Limb.HEAD, Material.LIGHT_BLUE_CONCRETE, -0.62f, 0.66f, 1.22f, 1.24f, 0.22f, 0.16f);
        piece(Limb.HEAD, Material.LIGHT_BLUE_CONCRETE, -0.6f, 1.14f, 1.22f, 1.2f, 0.17f, 0.17f);
        piece(Limb.HEAD, Material.BLACK_CONCRETE, -0.58f, 0.86f, 1.22f, 1.16f, 0.3f, 0.1f);
        piece(Limb.HEAD, Material.SMOOTH_QUARTZ, -0.45f, 1.08f, 1.23f, 0.9f, 0.07f, 0.11f);
        // Nose.
        piece(Limb.HEAD, skin, -0.24f, 1.7f, 1.28f, 0.48f, 1.1f, 0.28f);
        piece(Limb.HEAD, skin, -0.4f, 1.6f, 1.28f, 0.8f, 0.36f, 0.42f);
        for (int side = -1; side <= 1; side += 2) {
            piece(Limb.HEAD, Material.BLACK_CONCRETE, side * 0.2f - 0.08f, 1.59f, 1.5f, 0.16f, 0.09f, 0.21f);
            // Tired eyes.
            piece(Limb.HEAD, hair, side * 0.76f - 0.42f, 2.28f, 1.27f, 0.84f, 0.62f, 0.05f);
            piece(Limb.HEAD, Material.SMOOTH_QUARTZ, side * 0.76f - 0.34f, 2.42f, 1.29f, 0.68f, 0.3f, 0.07f);
            piece(Limb.HEAD, Material.BROWN_CONCRETE, side * 0.76f - 0.15f, 2.42f, 1.34f, 0.3f, 0.3f, 0.05f);
            piece(Limb.HEAD, Material.BLACK_CONCRETE, side * 0.76f - 0.07f, 2.48f, 1.37f, 0.14f, 0.17f, 0.04f);
            piece(Limb.HEAD, skin, side * 0.76f - 0.4f, 2.66f, 1.3f, 0.8f, 0.14f, 0.16f);
            piece(Limb.HEAD, dark, new Matrix4f().translate(side * 0.78f, 3.02f, 1.29f).rotateZ(side * -0.22f), -0.42f, -0.08f, 0, 0.84f, 0.17f, 0.09f);
            // Ears.
            piece(Limb.HEAD, skin, side * 1.52f - 0.13f, 1.75f, -0.35f, 0.26f, 0.9f, 0.6f);
            // The beard climbs up to the hair.
            piece(Limb.HEAD, dark, side * 1.32f - 0.12f, 1.35f, -0.5f, 0.24f, 0.75f, 1.5f);
        }
        pose();
    }

    /** A small top hat, worn at an angle. */
    private void hat() {
        Matrix4f at = base().translate(0.6f, (float) kind.height - 0.05f, 0.4f).rotateZ(-0.18f);
        part(Material.BLACK_WOOL, new Matrix4f(at), -1.1f, 0f, -1.1f, 2.2f, 0.18f, 2.2f);
        part(Material.RED_WOOL, new Matrix4f(at), -0.74f, 0.18f, -0.74f, 1.48f, 0.3f, 1.48f);
        part(Material.BLACK_WOOL, new Matrix4f(at), -0.7f, 0.48f, -0.7f, 1.4f, 1.1f, 1.4f);
    }

    /** A railway cap with a gold badge. */
    private void cap() {
        float y = (float) kind.height - 0.22f;
        part(Material.BLUE_CONCRETE, base(), -0.6f, y, -0.6f, 1.2f, 0.5f, 1.2f);
        part(Material.BLUE_CONCRETE, base(), -0.68f, y + 0.5f, -0.68f, 1.36f, 0.2f, 1.36f);
        part(Material.BLACK_CONCRETE, base(), -0.55f, y - 0.02f, 0.55f, 1.1f, 0.1f, 0.45f);
        part(Material.GOLD_BLOCK, base(), -0.17f, y + 0.18f, 0.55f, 0.34f, 0.34f, 0.12f);
    }

    /** The big key on his back. It turns, until it doesn't. */
    private void key() {
        part(Material.GOLD_BLOCK, base(), -0.16f, 2.9f, -1.75f, 0.32f, 0.32f, 1.1f);
        for (int i = 0; i < 2; i++) {
            wings.add(ride(Material.GOLD_BLOCK.createBlockData()));
            crown.add(wings.get(i));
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
        float yaw = kind == Kind.HOLLOW ? boss.getYaw() : facing;
        crown.forEach(d -> d.setRotation(yaw, 0));
        if (!pieces.isEmpty() && tick % 2 == 0) {
            pose();
        }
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
        for (int i = 0; i < wings.size(); i++) {
            wings.get(i).setInterpolationDelay(0);
            wings.get(i).setTransformationMatrix(base().translate(0, 3.06f, -1.9f).rotateZ((float) keyTurn + (float) (i * Math.PI))
                    .translate(0.1f, -0.42f, -0.14f).scale(0.95f, 0.84f, 0.28f));
        }
        if (winding) {
            keyTurn += 0.25;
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

    /** The key stands still while he has run down. */
    void wind(boolean on) {
        winding = on;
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
