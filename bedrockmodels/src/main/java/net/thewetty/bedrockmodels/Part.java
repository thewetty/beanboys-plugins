package net.thewetty.bedrockmodels;

import java.util.Map;
import org.bukkit.Color;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Any one block or item display, as numbers for the Bedrock models "block", "glass" and "item": where it is, how it is
 * turned (degrees about x, then y, then z), its size, its picture, whether it shines, and whether it faces the viewer.
 */
record Part(String model, int picture, boolean glow, boolean face, float x, float y, float z, float a, float b, float c, float w, float h, float d) {
    /** How far off a block may be from the middle, and how big. The Bedrock pack knows the same limits. */
    static final float FAR = 64;

    static Part of(Display display, Map<String, Integer> pictures) {
        String model;
        Integer picture;
        boolean face = false;
        if (display instanceof BlockDisplay block) {
            BlockData data = block.getBlock();
            if (data.getMaterial().isAir()) {
                return null;
            }
            String name = data.getMaterial().getKey().getKey();
            model = pictures.containsKey("glass " + name) ? "glass" : "block";
            picture = pictures.get(model + " " + name);
            if (picture == null) {
                picture = pictures.get("block " + nearest(data.getMapColor()));
            }
        } else if (display instanceof ItemDisplay item && !item.getItemStack().isEmpty() && !Finder.ownModel(item.getItemStack())) {
            model = "item";
            face = item.getBillboard() != Display.Billboard.FIXED;
            picture = pictures.get("item " + item.getItemStack().getType().getKey().getKey());
        } else {
            return null;
        }
        if (picture == null) {
            return null;
        }
        Transformation t = display.getTransformation();
        Matrix3f m = new Matrix3f().rotation(t.getLeftRotation()).scale(t.getScale()).rotate(t.getRightRotation());
        Vector3f size = new Vector3f(m.getColumn(0, new Vector3f()).length(), m.getColumn(1, new Vector3f()).length(), m.getColumn(2, new Vector3f()).length());
        if (size.x < 1e-4f || size.y < 1e-4f || size.z < 1e-4f) {
            size.max(new Vector3f(1e-4f));   // shrunk to nothing, or perfectly flat
        }
        // Turns out of the matrix, for Rz * Ry * Rx. JOML names its cells column first.
        float r20 = m.m02 / size.x, r21 = m.m12 / size.y, r22 = m.m22 / size.z, r10 = m.m01 / size.x, r00 = m.m00 / size.x;
        float b = (float) Math.asin(Math.clamp(-r20, -1f, 1f));
        boolean straight = Math.abs(r20) < 0.99999f;
        float a = straight ? (float) Math.atan2(r21, r22) : (float) Math.atan2(-m.m21 / size.z, m.m11 / size.y);
        float c = straight ? (float) Math.atan2(r10, r00) : 0;
        boolean glow = display.getBrightness() != null && display.getBrightness().getBlockLight() >= 12;
        Vector3f at = t.getTranslation();
        return new Part(model, picture, glow, face, near(at.x), near(at.y), near(at.z), turn(a), turn(b), turn(c), near(size.x), near(size.y), near(size.z));
    }

    /** Rounded, so tiny changes nobody can see are not sent. */
    private static float near(float v) {
        return Float.isFinite(v) ? Math.clamp(Math.round(v * 1000) / 1000f, -FAR, FAR) : 0;
    }

    private static float turn(float radians) {
        return Float.isFinite(radians) ? Math.clamp(Math.round(Math.toDegrees(radians) * 10) / 10f, -180f, 180f) : 0;
    }

    /** A block without a picture of its own becomes concrete of about the same colour. */
    private static String nearest(Color to) {
        String best = "gray_concrete";
        double least = Double.MAX_VALUE;
        for (org.bukkit.DyeColor dye : org.bukkit.DyeColor.values()) {
            Color c = dye.getColor();
            double far = Math.pow(c.getRed() - to.getRed(), 2) + Math.pow(c.getGreen() - to.getGreen(), 2) + Math.pow(c.getBlue() - to.getBlue(), 2);
            if (far < least) {
                least = far;
                best = dye.name().toLowerCase(java.util.Locale.ROOT) + "_concrete";
            }
        }
        return best;
    }
}
