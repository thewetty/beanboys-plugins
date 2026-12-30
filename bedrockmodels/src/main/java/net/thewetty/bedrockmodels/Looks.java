package net.thewetty.bedrockmodels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What looks.txt says: which blocks make up which model, and how the ones with limbs move. A moving model is one
 * entity on Bedrock. Its limbs are read off one display each and sent as a handful of numbers.
 */
final class Looks {
    /** One limb: the display to look at, and what to take off its matrix to get the movement alone. */
    private record Limb(String name, String parent, int display, String numbers, Vector3f pivot, Matrix4f takeOff) {}

    private record Shield(String model, float width, float height) {}

    private final Map<String, String> byBlocks = new HashMap<>();
    private final Map<String, List<Limb>> limbs = new LinkedHashMap<>();
    private final Map<String, Float> seats = new HashMap<>();
    private final List<Shield> shields = new ArrayList<>();
    private final Set<String> worn = new HashSet<>();

    Looks(List<String> lines) {
        for (String line : lines) {
            String[] w = line.split(" ");
            switch (w[0]) {
                case "boss", "mini", "helper" -> byBlocks.put(w[0] + " " + w[2], w[1]);
                // How far above the ground the displays ride.
                case "seat" -> seats.put(w[1], Float.parseFloat(w[2]));
                case "worn" -> worn.add(w[1]);
                case "shield" -> shields.add(new Shield(w[1], Float.parseFloat(w[2]), Float.parseFloat(w[3])));
                case "limb" -> {
                    String[] n = w[6].split(",");
                    float[] m = new float[16];
                    for (int i = 0; i < 16; i++) {
                        m[i] = Float.parseFloat(n[i + 3]);
                    }
                    limbs.computeIfAbsent(w[1], k -> new ArrayList<>()).add(new Limb(w[2], w[3], Integer.parseInt(w[4]), w[5].equals("-") ? "" : w[5],
                            new Vector3f(Float.parseFloat(n[0]), Float.parseFloat(n[1]), Float.parseFloat(n[2])), new Matrix4f().set(m)));
                }
                default -> { }
            }
        }
    }

    boolean worn(String model) {
        return worn.contains(model);
    }

    /** The model these blocks make, or null. Kind is "boss", "mini" or "helper". */
    String find(String kind, List<BlockDisplay> parts) {
        Map<String, Integer> count = new TreeMap<>();
        parts.forEach(p -> count.merge(p.getBlock().getMaterial().getKey().getKey(), 1, Integer::sum));
        StringBuilder key = new StringBuilder(kind).append(' ');
        count.forEach((block, n) -> key.append(key.charAt(key.length() - 1) == ' ' ? "" : ",").append(block).append('=').append(n));
        return byBlocks.get(key.toString());
    }

    String shield(BlockDisplay d) {
        Vector3f s = d.getTransformation().getScale();
        for (Shield k : shields) {
            if (Math.abs(k.width - s.x()) < 0.005f && Math.abs(k.height - s.y()) < 0.005f) {
                return k.model;
            }
        }
        return null;
    }

    /** What each model with limbs is sent, one letter per number: x y z for moves, a b c for turns, s and f for sizes. */
    Map<String, String> numbers() {
        Map<String, String> all = new LinkedHashMap<>();
        limbs.forEach((model, list) -> {
            StringBuilder s = new StringBuilder();
            list.forEach(l -> s.append(l.numbers));
            all.put(model, s.toString());
        });
        return all;
    }

    /** The numbers for this moment, or null for a model without limbs. */
    float[] pose(String model, List<BlockDisplay> parts) {
        List<Limb> list = limbs.get(model);
        if (list == null) {
            return null;
        }
        float[] out = new float[list.stream().mapToInt(l -> l.numbers.length()).sum()];
        Map<String, Matrix4f> carried = new HashMap<>();
        int at = 0;
        for (Limb l : list) {
            Transformation t = parts.get(l.display).getTransformation();
            Matrix4f m = new Matrix4f().translate(0, seats.get(model), 0).translate(t.getTranslation()).rotate(t.getLeftRotation()).scale(t.getScale())
                    .rotate(t.getRightRotation()).mul(l.takeOff);
            Matrix4f parent = carried.get(l.parent);
            Matrix4f own = parent == null ? m : new Matrix4f(parent).invert().mul(m);
            Vector3f size = new Vector3f(own.getColumn(0, new Vector3f()).length(), own.getColumn(1, new Vector3f()).length(), own.getColumn(2, new Vector3f()).length());
            Vector3f moved = own.transformPosition(new Vector3f(l.pivot)).sub(l.pivot);
            Matrix3f r = new Matrix3f(own).scale(1 / size.x, 1 / size.y, 1 / size.z);
            for (char c : l.numbers.toCharArray()) {
                out[at++] = switch (c) {
                    case 'x' -> round(moved.x);
                    case 'y' -> round(moved.y);
                    case 'z' -> round(moved.z);
                    case 'a', 'b', 'c' -> Part.turn(turn(r, c, l.numbers.contains("abc")));
                    default -> round(size.y);
                };
            }
            // A stretch stays with the limb itself. A squash goes for everything that hangs on it.
            carried.put(l.name, l.numbers.contains("s") ? new Matrix4f(m).scaleAround(1, 1 / size.y, 1, l.pivot.x, l.pivot.y, l.pivot.z) : m);
        }
        return out;
    }

    /** JOML names its cells column first. */
    private static float turn(Matrix3f r, char axis, boolean all) {
        if (all) {
            return (float) switch (axis) {
                case 'a' -> Math.atan2(r.m12, r.m22);
                case 'b' -> Math.asin(Math.clamp(-r.m02, -1f, 1f));
                default -> Math.atan2(r.m01, r.m00);
            };
        }
        return (float) switch (axis) {
            case 'a' -> Math.atan2(r.m12, r.m22);
            case 'b' -> Math.atan2(r.m20, r.m22);
            default -> Math.atan2(r.m01, r.m00);
        };
    }

    private static float round(float v) {
        return Part.near(v);
    }
}
