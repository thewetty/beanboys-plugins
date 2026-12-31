package net.thewetty.trophyhall;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;

/**
 * The trophy hall on the hill north of the spawn bridge: places it block by block from a design file and can put the land back.
 * The design is plugins/TrophyHall/hall.txt, read anew each time, so a new design needs no restart.
 * It goes on only if every spot still holds what was there when the hall was designed, or plain nature.
 */
final class Hall {
    static final String WORLD = "world";
    /** Trophy, the spot its stand is on, and which way it looks. */
    record Spot(String trophy, double x, double y, double z, float yaw) { }

    /** What the design file says: "! word values" lines, then "x y z before after" lines, then "! end count". */
    record Design(List<Step> steps, List<Spot> spots, double[] arrive, int land, List<String> sign) { }

    private static final Set<Material> NATURE = Set.of(Material.AIR, Material.CAVE_AIR, Material.WATER, Material.GRASS_BLOCK,
            Material.DIRT, Material.STONE, Material.SHORT_GRASS, Material.TALL_GRASS, Material.SEAGRASS,
            Material.TALL_SEAGRASS, Material.KELP, Material.KELP_PLANT, Material.VINE, Material.MOSS_CARPET,
            Material.MANGROVE_PROPAGULE, Material.SNOW, Material.LEAF_LITTER, Material.BUSH, Material.FERN, Material.BUBBLE_COLUMN);

    record Step(int x, int y, int z, String before, String after) { }

    private final File saved;
    private final File design;

    Hall(File folder) {
        saved = new File(folder, "land-before-hall.txt");
        design = new File(folder, "hall.txt");
    }

    /** Whether there is a design to build. */
    boolean designed() {
        return design.exists();
    }

    boolean built() {
        return saved.exists();
    }

    static World world() {
        return Bukkit.getWorld(WORLD);
    }

    /** Reads and checks the whole design. Throws when a line is wrong or the file was cut short. */
    Design read() throws IOException {
        List<Step> steps = new ArrayList<>();
        List<Spot> spots = new ArrayList<>();
        double[] arrive = null;
        int land = 0;
        int end = -1;
        List<String> sign = List.of();
        for (String line : Files.readAllLines(design.toPath())) {
            String[] p = line.split(" ");
            try {
                if (!p[0].equals("!")) {
                    steps.add(new Step(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3], p[4]));
                    Bukkit.createBlockData(p[4]);
                    continue;
                }
                switch (p[1]) {
                    case "stand" -> spots.add(new Spot(p[2], Double.parseDouble(p[3]), Double.parseDouble(p[4]),
                            Double.parseDouble(p[5]), Float.parseFloat(p[6])));
                    case "arrive" -> arrive = Arrays.stream(p).skip(2).mapToDouble(Double::parseDouble).toArray();
                    case "land" -> land = Integer.parseInt(p[2]);
                    case "sign" -> sign = List.of(p).subList(2, p.length);
                    case "end" -> end = Integer.parseInt(p[2]);
                    default -> throw new IllegalArgumentException("unknown word");
                }
            } catch (RuntimeException e) {
                throw new IOException("the design has a wrong line: " + line, e);
            }
        }
        if (end != steps.size() || end == 0 || arrive == null || arrive.length != 5 || land < 1) {
            throw new IOException("the design is not complete, nothing was changed");
        }
        return new Design(steps, spots, arrive, land, sign);
    }

    /** Null when the hall can go up, otherwise the reason why not. */
    private static String refusal(World w, List<Step> steps) {
        List<String> odd = new ArrayList<>();
        for (Step s : steps) {
            Material now = w.getBlockAt(s.x, s.y, s.z).getType();
            if (now != Bukkit.createBlockData(s.before).getMaterial() && !NATURE.contains(now)
                    && !Tag.LEAVES.isTagged(now) && !Tag.FLOWERS.isTagged(now)) {
                odd.add(now.getKey().getKey() + " at " + s.x + " " + s.y + " " + s.z);
            }
        }
        if (!odd.isEmpty()) {
            return "Nothing was changed: " + odd.size() + " blocks there are new since the hall was designed, such as "
                    + String.join(", ", odd.subList(0, Math.min(3, odd.size()))) + ".";
        }
        for (Player p : w.getPlayers()) {
            Location at = p.getLocation();
            for (Step s : steps) {
                if (Math.abs(at.getBlockX() - s.x) <= 1 && Math.abs(at.getBlockZ() - s.z) <= 1
                        && Math.abs(at.getBlockY() - s.y) <= 2) {
                    return "Nothing was changed: " + p.getName() + " is standing where the hall or its trail goes. "
                            + "Everyone has to step aside, about 40 blocks is plenty.";
                }
            }
        }
        return null;
    }

    /** Returns null when done, otherwise the reason why nothing was changed. */
    String build(Design plan) throws IOException {
        World w = world();
        if (w == null) {
            return "The world '" + WORLD + "' was not found.";
        }
        if (built()) {
            return "The hall is already there.";
        }
        List<Step> steps = plan.steps();
        String no = refusal(w, steps);
        if (no != null) {
            return no;
        }
        // The land as it is right now goes to the disk first, with the grass that will fade under the floor.
        Map<String, String> before = new LinkedHashMap<>();
        for (Step s : steps) {
            Block under = w.getBlockAt(s.x, s.y - 1, s.z);
            if (under.getType() == Material.GRASS_BLOCK) {
                before.putIfAbsent(s.x + " " + (s.y - 1) + " " + s.z, under.getBlockData().getAsString());
            }
            before.put(s.x + " " + s.y + " " + s.z, w.getBlockAt(s.x, s.y, s.z).getBlockData().getAsString());
        }
        List<String> lines = before.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList();
        Files.createDirectories(saved.getParentFile().toPath());
        File next = new File(saved.getPath() + ".new");
        Files.write(next.toPath(), lines);
        Files.move(next.toPath(), saved.toPath(), StandardCopyOption.REPLACE_EXISTING);
        for (Step s : steps) {
            w.getBlockAt(s.x, s.y, s.z).setBlockData(Bukkit.createBlockData(s.after), false);
            if (w.getBlockAt(s.x, s.y, s.z).getState() instanceof Sign sign) {
                for (Side side : Side.values()) {
                    for (int i = 0; i < Math.min(2, plan.sign().size()); i++) {
                        sign.getSide(side).line(i + 1, Component.text(plan.sign().get(i)));
                    }
                    sign.getSide(side).setColor(DyeColor.WHITE);
                    sign.getSide(side).setGlowingText(true);
                }
                sign.setWaxed(true);
                sign.update(true, false);
            }
        }
        return null;
    }

    /** Every block position the hall took, as "x y z". */
    Set<String> taken() throws IOException {
        Set<String> all = new HashSet<>();
        for (String line : Files.readAllLines(saved.toPath())) {
            String[] p = line.split(" ", 4);
            all.add(p[0] + " " + p[1] + " " + p[2]);
        }
        return all;
    }

    /** Puts every block back as it was. Returns how many. */
    int undo() throws IOException {
        World w = world();
        List<String> lines = Files.readAllLines(saved.toPath());
        List<Map.Entry<Block, BlockData>> back = new ArrayList<>();
        for (String line : lines) { // read everything before changing anything
            String[] p = line.split(" ", 4);
            back.add(Map.entry(w.getBlockAt(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])),
                    Bukkit.createBlockData(p[3])));
        }
        back.forEach(e -> e.getKey().setBlockData(e.getValue(), false));
        Files.move(saved.toPath(), new File(saved.getParentFile(), "land-before-hall-used.txt").toPath(),
                StandardCopyOption.REPLACE_EXISTING);
        return back.size();
    }
}
