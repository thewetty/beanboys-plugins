package net.thewetty.bossnights;

import java.io.File;
import java.io.IOException;
import java.util.logging.Level;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

/**
 * Tiny versions of the bosses that follow the players who beat them. They are only pictures made of block displays:
 * no mob, so they can't be hit, block a click, scare a creeper, press a plate or upset a farm.
 */
final class Companions implements Listener, TabExecutor {
    private static final int STEP = 2;

    private enum Moves { STILL, LEG_A, LEG_B, TAIL, BRUSH, SHARD }

    private record Part(Material block, Moves moves, Matrix4f at, float px, float py, float pz) {}

    private final Plugin plugin;
    private final NamespacedKey wonKey;
    private final NamespacedKey shownKey;
    private final NamespacedKey beatenKey;
    private final Map<UUID, Companion> out = new HashMap<>();
    /** Won by someone who had just logged out. Handed over when they join again, even after a restart. */
    private final YamlConfiguration waiting;
    private final File waitingFile;
    private int ticks;

    Companions(Plugin plugin) {
        this.plugin = plugin;
        this.wonKey = new NamespacedKey(plugin, "companions");
        this.shownKey = new NamespacedKey(plugin, "companion");
        this.beatenKey = new NamespacedKey(plugin, "beaten");
        this.waitingFile = new File(plugin.getDataFolder(), "waiting.yml");
        this.waiting = YamlConfiguration.loadConfiguration(waitingFile);
    }

    static String name(Kind kind) {
        return switch (kind) {
            case SHADOW -> "Mini Shadow";
            case JASPER -> "Mini Jasper";
            case JIMMY -> "Mini Jimmy";
            case SUCKALOT -> "Mini Suckalot";
            case HOLLOW -> "Hollow Shards";
            case BEANIS -> "Mini Bean";
            case MULLET -> "Mini Mullet";
            case GIGA -> "Micro Blue";
            case HUSH -> "Mini Hush";
            case WEEPINGTON -> "Mini Weepington";
            case CONDUCTOR -> "Mini Conductor";
            case CLANK -> "Mini Clank";
        };
    }

    // ---- winning and choosing ---------------------------------------------

    /** Unlocks it for good. The first one a player wins comes out straight away. */
    void unlock(UUID id, Kind kind) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            later(id, "companions", kind);
            return;
        }
        Set<Kind> won = won(p);
        if (!won.add(kind)) {
            return;
        }
        write(p, wonKey, won);
        if (won.size() == 1) {
            show(p, kind);
        }
        p.sendMessage(Component.text("New companion: " + name(kind) + "! ", NamedTextColor.AQUA)
                .append(Component.text("Use /bosspet " + kind.id() + " to bring it out, or /bosspet off.", NamedTextColor.GRAY)));
    }

    /** Whether he owns this one, or will when he joins again. */
    boolean has(UUID id, Kind kind) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? won(p).contains(kind) : waiting.getStringList(id + ".companions").contains(kind.id());
    }

    /** Remembers that he helped to beat this boss, whatever he won. Other plugins read this list. */
    void beaten(UUID id, Kind kind) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            later(id, "beaten", kind);
            return;
        }
        Set<Kind> all = beaten(p);
        all.add(kind);
        write(p, beatenKey, all);
    }

    /** Before version 1.3.0 everyone who helped got the companion, so those count. */
    private Set<Kind> beaten(Player p) {
        String list = p.getPersistentDataContainer().get(beatenKey, PersistentDataType.STRING);
        return list == null ? won(p) : read(list);
    }

    private static void write(Player p, NamespacedKey key, Set<Kind> kinds) {
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, kinds.stream().map(Kind::id).collect(Collectors.joining(",")));
    }

    private void later(UUID id, String what, Kind kind) {
        List<String> list = new ArrayList<>(waiting.getStringList(id + "." + what));
        if (!list.contains(kind.id())) {
            list.add(kind.id());
        }
        waiting.set(id + "." + what, list);
        saveWaiting();
    }

    private void saveWaiting() {
        try {
            waiting.save(waitingFile);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not save waiting.yml", ex);
        }
    }

    private Set<Kind> won(Player p) {
        return read(p.getPersistentDataContainer().getOrDefault(wonKey, PersistentDataType.STRING, ""));
    }

    private static Set<Kind> read(String list) {
        return Arrays.stream(list.split(",")).map(Kind::of).filter(k -> k != null).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Kind shown(Player p) {
        String id = p.getPersistentDataContainer().get(shownKey, PersistentDataType.STRING);
        return id == null ? null : Kind.of(id);
    }

    private void show(Player p, Kind kind) {
        if (kind == null) {
            p.getPersistentDataContainer().remove(shownKey);
        } else {
            p.getPersistentDataContainer().set(shownKey, PersistentDataType.STRING, kind.id());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Only players can have a companion."));
            return true;
        }
        Set<Kind> won = won(p);
        Kind kind = args.length == 0 ? null : Kind.of(args[0]);
        if (args.length > 0 && args[0].equalsIgnoreCase("off")) {
            show(p, null);
            p.sendMessage(Component.text("Your companion is having a rest.", NamedTextColor.GRAY));
        } else if (kind != null && won.contains(kind)) {
            show(p, kind);
            p.sendMessage(Component.text(name(kind) + " is with you now.", NamedTextColor.AQUA));
        } else if (kind != null) {
            p.sendMessage(Component.text("Land the last hit on " + kind.title + " to win " + name(kind) + ".", NamedTextColor.GRAY));
        } else if (won.isEmpty()) {
            p.sendMessage(Component.text("You don't have any yet. Land the last hit on a boss to win one.", NamedTextColor.GRAY));
        } else {
            p.sendMessage(Component.text("Yours: " + won.stream().map(Kind::id).collect(Collectors.joining(", "))
                    + ". Use /bosspet <name> or /bosspet off.", NamedTextColor.AQUA));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !(sender instanceof Player p)) {
            return List.of();
        }
        List<String> options = new ArrayList<>(won(p).stream().map(Kind::id).toList());
        options.add("off");
        return options.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        // Written before anything waiting is handed over, so that both lists start out right.
        write(p, beatenKey, beaten(p));
        if (waiting.contains(id.toString())) {
            for (String k : waiting.getStringList(id + ".beaten")) {
                if (Kind.of(k) != null) {
                    beaten(id, Kind.of(k));
                }
            }
            for (String k : waiting.getStringList(id + ".companions")) {
                if (Kind.of(k) != null) {
                    unlock(id, Kind.of(k));
                }
            }
            waiting.set(id.toString(), null);
            saveWaiting();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        remove(e.getPlayer().getUniqueId());
    }

    // ---- following --------------------------------------------------------

    void tick() {
        if (++ticks % STEP != 0) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            Kind kind = plugin.getConfig().getBoolean("companions", true) && canShow(p) ? shown(p) : null;
            Companion c = out.get(p.getUniqueId());
            if (c != null && (c.kind != kind || !c.usable(p))) {
                remove(p.getUniqueId());
                c = null;
            }
            if (kind == null) {
                continue;
            }
            if (c == null) {
                c = new Companion(p, kind);
                out.put(p.getUniqueId(), c);
            }
            c.follow(p);
        }
    }

    private static boolean canShow(Player p) {
        return !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.isGliding() && !p.isInsideVehicle()
                && !p.hasPotionEffect(PotionEffectType.INVISIBILITY) && !p.hasMetadata("vanished");
    }

    private void remove(UUID id) {
        Companion c = out.remove(id);
        if (c != null) {
            c.displays.forEach(Entity::remove);
        }
    }

    void removeAll() {
        List.copyOf(out.keySet()).forEach(this::remove);
    }

    private final class Companion {
        final Kind kind;
        final List<Part> parts;
        final List<BlockDisplay> displays = new ArrayList<>();
        private Location at;
        private float yaw;
        private double walked;
        private int age;

        Companion(Player p, Kind kind) {
            this.kind = kind;
            this.parts = model(kind);
            this.at = kind == Kind.HOLLOW ? p.getLocation() : floor(p, beside(p));
            this.yaw = p.getYaw();
            at.setPitch(0);
            at.setYaw(yaw);
            for (Part part : parts) {
                displays.add(p.getWorld().spawn(at, BlockDisplay.class, d -> {
                    d.setPersistent(false);
                    d.addScoreboardTag("bossnights_companion");
                    d.setBlock(part.block.createBlockData());
                    d.setTeleportDuration(STEP + 1);
                    d.setInterpolationDuration(STEP);
                    d.setTransformationMatrix(pose(part, 0, 0));
                }));
            }
        }

        boolean usable(Player p) {
            return at.getWorld() == p.getWorld() && displays.stream().allMatch(Entity::isValid);
        }

        void follow(Player p) {
            age++;
            double moved = 0;
            if (kind == Kind.HOLLOW) {
                at = p.getLocation();
                yaw = 0;
            } else {
                Location goal = beside(p);
                double dx = goal.getX() - at.getX();
                double dz = goal.getZ() - at.getZ();
                double far = Math.sqrt(dx * dx + dz * dz);
                if (far > 10 || Math.abs(goal.getY() - at.getY()) > 6) {
                    at = floor(p, goal);
                } else if (far > 0.5) {
                    double share = Math.min(1, Math.max(0.12, (far - 0.4) * 0.22));
                    moved = far * share;
                    Location next = at.clone().add(dx * share, 0, dz * share);
                    next.setY(p.getY());
                    next = floor(p, next);
                    next.setY(at.getY() + (next.getY() - at.getY()) * 0.6);
                    at = next;
                    yaw = turn(yaw, (float) Math.toDegrees(Math.atan2(-dx, dz)));
                }
            }
            at.setYaw(yaw);
            at.setPitch(0);
            walked += moved;
            for (int i = 0; i < parts.size(); i++) {
                BlockDisplay d = displays.get(i);
                d.teleport(at);
                if (parts.get(i).moves != Moves.STILL) {
                    d.setInterpolationDelay(0);
                    d.setTransformationMatrix(pose(parts.get(i), age, moved));
                }
            }
            if (kind == Kind.SHADOW && ThreadLocalRandom.current().nextInt(300) == 0) {
                // The usual suspect.
                at.getWorld().spawnParticle(Particle.SNEEZE, at.clone().add(0, 0.3, 0), 8, 0.15, 0.1, 0.15, 0.01);
            }
        }

        private Matrix4f pose(Part part, int age, double moved) {
            float swing = moved > 0.02 ? (float) Math.sin(walked * 7) * 0.6f : 0;
            Matrix4f m = new Matrix4f().translate(part.px, part.py, part.pz);
            switch (part.moves) {
                case LEG_A -> m.rotateX(swing);
                case LEG_B -> m.rotateX(-swing);
                case TAIL -> m.rotateY((float) Math.sin(age * 0.35) * 0.45f);
                case BRUSH -> m.rotateY(age * 0.5f);
                case SHARD -> {
                    double turn = age * 0.08 + part.px * 2 * Math.PI;
                    m = new Matrix4f().translate((float) Math.cos(turn) * 0.95f, part.py + (float) Math.sin(age * 0.1 + part.px * 9) * 0.12f,
                            (float) Math.sin(turn) * 0.95f).rotateY((float) -turn).rotateZ(0.6f);
                }
                default -> { }
            }
            return m.mul(part.at);
        }
    }

    private static float turn(float from, float to) {
        float by = Location.normalizeYaw(to - from);
        return from + by * 0.45f;
    }

    /** A step behind the player, to the left, out of the way of what they are doing. */
    private static Location beside(Player p) {
        double a = Math.toRadians(p.getYaw());
        return p.getLocation().add(Math.sin(a) * 1.1 + Math.cos(a) * 1.0, 0, -Math.cos(a) * 1.1 + Math.sin(a) * 1.0);
    }

    private static Location floor(Player p, Location at) {
        RayTraceResult hit = at.getWorld().rayTraceBlocks(at.clone().add(0, 1.3, 0), new Vector(0, -1, 0), 4.5, FluidCollisionMode.ALWAYS, true);
        Location floor = at.clone();
        floor.setY(hit == null ? p.getY() : hit.getHitPosition().getY());
        return floor;
    }

    // ---- the models, about half a block tall, looking towards +z ----------

    private List<Part> model(Kind kind) {
        List<Part> m = new ArrayList<>();
        switch (kind) {
            case SHADOW -> {
                Material coat = coat();
                animal(m, coat, coat, 0.24f, 0.2f, 0.46f, 0.17f);
                box(m, coat, -0.12f, 0.31f, 0.17f, 0.24f, 0.22f, 0.2f);
                box(m, Material.WHITE_WOOL, -0.06f, 0.32f, 0.37f, 0.12f, 0.1f, 0.12f);
                box(m, Material.BLACK_CONCRETE, -0.025f, 0.395f, 0.485f, 0.05f, 0.035f, 0.02f);
                box(m, Material.LIME_WOOL, -0.05f, 0.27f, 0.44f, 0.1f, 0.1f, 0.1f);
                face(m, 0.37f, 0.44f, 0.05f);
                ears(m, coat, 0.53f, 0.2f, 0.075f);
            }
            case JASPER -> {
                // Grey, stripy and round, with a white chest.
                animal(m, Material.LIGHT_GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, 0.36f, 0.28f, 0.46f, 0.1f);
                box(m, Material.LIGHT_GRAY_CONCRETE, -0.15f, 0.36f, -0.18f, 0.3f, 0.05f, 0.34f);
                box(m, Material.WHITE_WOOL, -0.12f, 0.12f, 0.2f, 0.24f, 0.2f, 0.045f);
                box(m, Material.LIGHT_GRAY_CONCRETE, -0.13f, 0.27f, 0.16f, 0.26f, 0.2f, 0.2f);
                box(m, Material.WHITE_WOOL, -0.05f, 0.275f, 0.35f, 0.1f, 0.05f, 0.03f);
                box(m, Material.PINK_TERRACOTTA, -0.02f, 0.32f, 0.355f, 0.04f, 0.025f, 0.03f);
                for (int i = -1; i <= 1; i++) {
                    box(m, Material.GRAY_CONCRETE, i * 0.04f - 0.008f, 0.42f, 0.352f, 0.016f, 0.052f, 0.012f);
                    box(m, Material.GRAY_CONCRETE, -0.182f, 0.2f, i * 0.12f - 0.02f, 0.364f, 0.182f, 0.035f);
                }
                face(m, 0.36f, 0.375f, 0.065f);
                ears(m, Material.LIGHT_GRAY_CONCRETE, 0.47f, 0.22f, 0.08f);
            }
            case JIMMY -> {
                animal(m, Material.BROWN_WOOL, Material.BROWN_WOOL, 0.2f, 0.17f, 0.44f, 0.17f);
                for (int i = 0; i < 3; i++) {
                    box(m, Material.BLACK_TERRACOTTA, -0.104f, 0.2f, -0.17f + i * 0.13f, 0.208f, 0.145f, 0.045f);
                }
                box(m, Material.BROWN_WOOL, -0.105f, 0.28f, 0.17f, 0.21f, 0.18f, 0.18f);
                box(m, Material.BLACK_TERRACOTTA, -0.03f, 0.4f, 0.172f, 0.06f, 0.064f, 0.181f);
                box(m, Material.WHITE_WOOL, -0.05f, 0.285f, 0.34f, 0.1f, 0.07f, 0.05f);
                face(m, 0.35f, 0.385f, 0.045f);
                ears(m, Material.BROWN_WOOL, 0.46f, 0.21f, 0.06f);
            }
            case SUCKALOT -> {
                float r = 0.34f;
                float strip = r * 0.828f;
                for (int i = 0; i < 4; i++) {
                    Matrix4f a = new Matrix4f().rotateY((float) (i * Math.PI / 4));
                    m.add(new Part(Material.BLACK_CONCRETE, Moves.STILL, new Matrix4f(a).translate(-strip / 2, 0.03f, -r).scale(strip, 0.24f + i * 0.001f, 2 * r), 0, 0, 0));
                    m.add(new Part(Material.LIGHT_GRAY_CONCRETE, Moves.STILL, new Matrix4f(a).translate(-strip * 0.42f, 0.27f, -r * 0.84f).scale(strip * 0.84f, 0.03f + i * 0.001f, 1.68f * r), 0, 0, 0));
                }
                box(m, Material.GRAY_CONCRETE, -0.09f, 0.3f, -0.13f, 0.18f, 0.05f, 0.18f);
                for (int side = -1; side <= 1; side += 2) {
                    m.add(new Part(Material.REDSTONE_BLOCK, Moves.STILL, new Matrix4f().translate(side * 0.08f, 0.18f, r + 0.003f)
                            .rotateZ(side * 0.42f).translate(-0.052f, -0.02f, 0).scale(0.104f, 0.04f, 0.012f), 0, 0, 0));
                    m.add(new Part(Material.WHITE_WOOL, Moves.BRUSH, new Matrix4f().translate(-0.13f, 0, -0.01f).scale(0.26f, 0.015f, 0.02f), side * 0.24f, 0.01f, 0.24f));
                }
            }
            case HOLLOW -> {
                for (int i = 0; i < 3; i++) {
                    m.add(new Part(i == 1 ? Material.GOLD_BLOCK : Material.AMETHYST_BLOCK, Moves.SHARD,
                            new Matrix4f().translate(-0.05f, -0.14f, -0.05f).scale(0.1f, 0.28f, 0.1f), i / 3f, 1.1f, 0));
                }
            }
            case BEANIS -> {
                box(m, Material.CYAN_CONCRETE, -0.17f, 0.05f, -0.3f, 0.34f, 0.12f, 0.6f);
                box(m, Material.CYAN_CONCRETE, -0.16f, 0.16f, 0.1f, 0.32f, 0.05f, 0.19f);
                box(m, Material.CYAN_CONCRETE, -0.16f, 0.16f, -0.29f, 0.32f, 0.05f, 0.12f);
                box(m, Material.SMOOTH_SANDSTONE, -0.11f, 0.16f, -0.15f, 0.22f, 0.16f, 0.2f);
                box(m, Material.SMOOTH_SANDSTONE, -0.075f, 0.3f, -0.12f, 0.15f, 0.07f, 0.14f);
                box(m, Material.SMOOTH_SANDSTONE, -0.1f, 0.35f, -0.145f, 0.2f, 0.18f, 0.19f);
                box(m, Material.BROWN_TERRACOTTA, -0.08f, 0.52f, -0.125f, 0.16f, 0.05f, 0.15f);
                box(m, Material.BLACK_CONCRETE, -0.03f, 0.385f, 0.04f, 0.06f, 0.012f, 0.012f);
                for (int side = -1; side <= 1; side += 2) {
                    box(m, Material.BLACK_CONCRETE, side * 0.045f - 0.02f, 0.44f, 0.04f, 0.04f, 0.04f, 0.012f);
                    box(m, Material.BLACK_CONCRETE, side * 0.04f - 0.012f, 0.373f, 0.04f, 0.024f, 0.014f, 0.012f);
                    box(m, Material.SEA_LANTERN, side * 0.12f - 0.03f, 0.1f, 0.295f, 0.06f, 0.05f, 0.012f);
                    for (int end = -1; end <= 1; end += 2) {
                        box(m, Material.BLACK_CONCRETE, side * 0.175f - 0.02f, 0f, end * 0.19f - 0.055f, 0.04f, 0.11f, 0.11f);
                    }
                }
            }
            case MULLET -> {
                box(m, Material.PURPLE_CONCRETE, -0.1f, 0.18f, -0.06f, 0.2f, 0.12f, 0.12f);
                box(m, Material.CYAN_CONCRETE, -0.102f, 0.3f, -0.062f, 0.204f, 0.1f, 0.124f);
                box(m, Material.WHITE_CONCRETE, -0.035f, 0.21f, 0.055f, 0.07f, 0.18f, 0.012f);
                box(m, Material.GOLD_BLOCK, -0.025f, 0.33f, 0.064f, 0.05f, 0.014f, 0.01f);
                box(m, Material.PINK_CONCRETE, -0.06f, 0.17f, 0.06f, 0.12f, 0.06f, 0.035f);
                box(m, Material.WHITE_TERRACOTTA, -0.085f, 0.4f, -0.08f, 0.17f, 0.15f, 0.16f);
                box(m, Material.BLACK_CONCRETE, -0.088f, 0.475f, 0.07f, 0.176f, 0.035f, 0.02f);
                box(m, Material.BROWN_TERRACOTTA, -0.04f, 0.435f, 0.075f, 0.08f, 0.02f, 0.015f);
                box(m, Material.PINK_CONCRETE, -0.092f, 0.52f, -0.088f, 0.184f, 0.035f, 0.176f);
                box(m, Material.BROWN_WOOL, -0.1f, 0.55f, -0.1f, 0.2f, 0.07f, 0.19f);
                box(m, Material.BROWN_WOOL, -0.1f, 0.34f, -0.13f, 0.2f, 0.22f, 0.06f);
                for (int side = -1; side <= 1; side += 2) {
                    box(m, Material.PURPLE_CONCRETE, side * 0.125f - 0.028f, 0.2f, -0.035f, 0.056f, 0.18f, 0.07f);
                    box(m, Material.PINK_CONCRETE, side * 0.125f - 0.03f, 0.29f, -0.037f, 0.06f, 0.03f, 0.074f);
                    leg(m, Material.PURPLE_CONCRETE, side * 0.05f, 0.18f, side < 0);
                }
            }
            case GIGA -> {
                box(m, Material.LAPIS_BLOCK, -0.07f, 0f, -0.07f, 0.14f, 0.22f, 0.14f);
                box(m, Material.LAPIS_BLOCK, -0.13f, 0.2f, -0.12f, 0.26f, 0.28f, 0.24f);
                box(m, Material.BLUE_CONCRETE, -0.15f, 0.47f, -0.14f, 0.3f, 0.1f, 0.28f);
                box(m, Material.BLACK_WOOL, -0.1f, 0.18f, -0.09f, 0.2f, 0.07f, 0.215f);
                box(m, Material.LIGHT_BLUE_CONCRETE, -0.055f, 0.245f, 0.115f, 0.11f, 0.035f, 0.015f);
                box(m, Material.LAPIS_BLOCK, -0.02f, 0.3f, 0.115f, 0.04f, 0.08f, 0.03f);
                for (int side = -1; side <= 1; side += 2) {
                    box(m, Material.SMOOTH_QUARTZ, side * 0.065f - 0.032f, 0.365f, 0.115f, 0.064f, 0.032f, 0.012f);
                    box(m, Material.BROWN_CONCRETE, side * 0.065f - 0.013f, 0.365f, 0.12f, 0.026f, 0.032f, 0.012f);
                    box(m, Material.BLACK_WOOL, side * 0.065f - 0.036f, 0.415f, 0.117f, 0.072f, 0.016f, 0.012f);
                    box(m, Material.LAPIS_BLOCK, side * 0.14f - 0.012f, 0.3f, -0.02f, 0.024f, 0.09f, 0.05f);
                }
            }
            case HUSH -> {
                box(m, Material.SCULK, -0.14f, 0.18f, -0.09f, 0.28f, 0.24f, 0.18f);
                box(m, Material.WARPED_WART_BLOCK, -0.07f, 0.24f, 0.085f, 0.14f, 0.12f, 0.015f);
                box(m, Material.SCULK, -0.12f, 0.42f, -0.08f, 0.24f, 0.17f, 0.17f);
                for (int side = -1; side <= 1; side += 2) {
                    box(m, Material.LIGHT_BLUE_WOOL, side * 0.17f - 0.05f, 0.5f, -0.02f, 0.1f, 0.13f, 0.02f);
                    leg(m, Material.SCULK, side * 0.08f, 0.18f, side < 0);
                }
            }
            case WEEPINGTON -> {
                box(m, Material.WHITE_WOOL, -0.16f, 0.3f, -0.16f, 0.32f, 0.32f, 0.32f);
                box(m, Material.BLACK_WOOL, -0.1f, 0.62f, -0.1f, 0.2f, 0.02f, 0.2f);
                box(m, Material.RED_WOOL, -0.066f, 0.64f, -0.066f, 0.132f, 0.03f, 0.132f);
                box(m, Material.BLACK_WOOL, -0.065f, 0.67f, -0.065f, 0.13f, 0.1f, 0.13f);
                for (int i = 0; i < 4; i++) {
                    m.add(new Part(Material.WHITE_WOOL, i % 2 == 0 ? Moves.LEG_A : Moves.LEG_B, new Matrix4f().translate(-0.025f, -0.17f, -0.025f).scale(0.05f, 0.18f, 0.05f),
                            i < 2 ? -0.1f : 0.1f, 0.3f, i % 2 == 0 ? -0.1f : 0.1f));
                }
                box(m, Material.LIGHT_BLUE_WOOL, -0.095f, 0.37f, 0.157f, 0.03f, 0.08f, 0.01f);
                box(m, Material.LIGHT_BLUE_WOOL, 0.065f, 0.37f, 0.157f, 0.03f, 0.08f, 0.01f);
                face(m, 0.16f, 0.47f, 0.08f);
            }
            case CONDUCTOR -> {
                box(m, Material.BLUE_CONCRETE, -0.1f, 0.18f, -0.06f, 0.2f, 0.22f, 0.12f);
                box(m, Material.GOLD_BLOCK, -0.012f, 0.2f, 0.055f, 0.024f, 0.18f, 0.012f);
                box(m, Material.BLACK_CONCRETE, -0.09f, 0.4f, -0.09f, 0.18f, 0.16f, 0.18f);
                box(m, Material.BLUE_CONCRETE, -0.1f, 0.55f, -0.1f, 0.2f, 0.07f, 0.2f);
                box(m, Material.GOLD_BLOCK, -0.02f, 0.56f, 0.095f, 0.04f, 0.04f, 0.012f);
                for (int side = -1; side <= 1; side += 2) {
                    box(m, Material.LIGHT_GRAY_CONCRETE, side * 0.045f - 0.02f, 0.46f, 0.085f, 0.04f, 0.04f, 0.012f);
                    leg(m, Material.BLACK_CONCRETE, side * 0.05f, 0.18f, side < 0);
                }
            }
            case CLANK -> {
                box(m, Material.IRON_BLOCK, -0.16f, 0.2f, -0.1f, 0.32f, 0.22f, 0.2f);
                box(m, Material.IRON_BLOCK, -0.08f, 0.42f, -0.06f, 0.16f, 0.17f, 0.16f);
                box(m, Material.WHITE_TERRACOTTA, -0.02f, 0.44f, 0.1f, 0.04f, 0.07f, 0.03f);
                face(m, 0.1f, 0.51f, 0.045f);
                box(m, Material.GOLD_BLOCK, -0.015f, 0.3f, -0.18f, 0.03f, 0.03f, 0.09f);
                box(m, Material.GOLD_BLOCK, -0.1f, 0.27f, -0.2f, 0.2f, 0.09f, 0.025f);
                for (int side = -1; side <= 1; side += 2) {
                    m.add(new Part(Material.IRON_BLOCK, side < 0 ? Moves.LEG_A : Moves.LEG_B, new Matrix4f().translate(-0.035f, -0.3f, -0.04f).scale(0.07f, 0.32f, 0.08f),
                            side * 0.2f, 0.4f, 0));
                    leg(m, Material.IRON_BLOCK, side * 0.08f, 0.2f, side > 0);
                }
            }
        }
        return m;
    }

    private Material coat() {
        return switch (plugin.getConfig().getString("shadow-coat", "black").toLowerCase(Locale.ROOT)) {
            case "black" -> Material.BLACK_WOOL;
            case "snowy" -> Material.WHITE_WOOL;
            case "chestnut", "rusty", "woods", "striped", "spotted" -> Material.BROWN_WOOL;
            default -> Material.LIGHT_GRAY_WOOL;
        };
    }

    /** Body, four legs and a tail. */
    private static void animal(List<Part> m, Material coat, Material paws, float w, float h, float d, float leg) {
        box(m, coat, -w / 2, leg, -d / 2, w, h, d);
        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                Moves moves = side == end ? Moves.LEG_A : Moves.LEG_B;
                m.add(new Part(paws, moves, new Matrix4f().translate(-0.04f, -leg, -0.04f).scale(0.08f, leg + 0.03f, 0.08f),
                        side * (w / 2 - 0.045f), leg, end * (d / 2 - 0.06f)));
            }
        }
        m.add(new Part(coat, Moves.TAIL, new Matrix4f().rotateX(0.7f).translate(-0.03f, -0.03f, -0.24f).scale(0.06f, 0.06f, 0.26f),
                0, leg + h - 0.05f, -d / 2 + 0.02f));
    }

    private static void leg(List<Part> m, Material block, float x, float length, boolean first) {
        m.add(new Part(block, first ? Moves.LEG_A : Moves.LEG_B, new Matrix4f().translate(-0.045f, -length, -0.045f).scale(0.09f, length + 0.02f, 0.09f), x, length, 0));
    }

    private static void face(List<Part> m, float z, float y, float out) {
        for (int side = -1; side <= 1; side += 2) {
            box(m, Material.BLACK_CONCRETE, side * out - 0.018f, y, z - 0.005f, 0.036f, 0.036f, 0.012f);
        }
    }

    private static void ears(List<Part> m, Material coat, float y, float z, float out) {
        for (int side = -1; side <= 1; side += 2) {
            box(m, coat, side * out - 0.035f, y - 0.01f, z, 0.07f, 0.075f, 0.045f);
        }
    }

    private static void box(List<Part> m, Material block, float x, float y, float z, float w, float h, float d) {
        m.add(new Part(block, Moves.STILL, new Matrix4f().translate(x, y, z).scale(w, h, d), 0, 0, 0));
    }
}
