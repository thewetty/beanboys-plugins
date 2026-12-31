package net.thewetty.bedrockmodels;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.cloudburstmc.protocol.bedrock.packet.MoveEntityDeltaPacket;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.entity.data.GeyserEntityDataTypes;
import org.geysermc.geyser.api.entity.property.BatchPropertyUpdater;
import org.geysermc.geyser.api.entity.property.type.GeyserBooleanEntityProperty;
import org.geysermc.geyser.api.entity.property.type.GeyserFloatEntityProperty;
import org.geysermc.geyser.api.entity.property.type.GeyserIntEntityProperty;
import org.geysermc.geyser.api.entity.type.GeyserEntity;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntityPropertiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.Identifier;
import org.geysermc.geyser.entity.type.Entity;
import org.geysermc.geyser.session.GeyserSession;

/**
 * Everything that talks to Geyser. Geyser calls these from its own threads, so this class never touches the
 * Minecraft world. Most of it is Geyser's public API; the few parts that are not are in {@link Inside}.
 */
final class GeyserLink {
    static final String NAMESPACE = "beanboys";

    /**
     * How the wearer of a cosmetic is standing. Lie is how far the body is tipped over, in degrees. Spread is how far
     * their elytra is open and flight how far they are into a glide, both from 0 to 1.
     */
    record Pose(boolean moving, boolean sneak, boolean swim, float lie, boolean elytra, float spread, float flight) {
        static final Pose STILL = new Pose(false, false, false, 0, false, 0, 0);
    }

    private final JavaPlugin plugin;
    private final List<String> models;
    private final Looks looks;
    /** The numbers that move the limbs of a boss, in the order of looks.txt. */
    private Map<String, List<GeyserFloatEntityProperty>> limbs = Map.of();
    private final Map<UUID, float[]> bent = new ConcurrentHashMap<>();
    private final Map<String, CustomEntityDefinition> definitions = new HashMap<>();
    /** Which model stands in for which of our entities. */
    private final Map<UUID, String> stands = new ConcurrentHashMap<>();
    private final Map<UUID, Pose> poses = new ConcurrentHashMap<>();
    /** Where each one faces now. A turn can come before a viewer's game has the model, and must not be lost. */
    private final Map<UUID, Float> yaws = new ConcurrentHashMap<>();
    private final AtomicBoolean complained = new AtomicBoolean();
    private volatile boolean ready;
    private Map<String, Properties> properties = Map.of();
    private Map<String, Numbers> numbers = Map.of();
    private final Map<UUID, Part> parts = new ConcurrentHashMap<>();

    /** What the models "block", "glass" and "item" take, in the order of {@link Part}. */
    private record Numbers(GeyserIntEntityProperty picture, GeyserBooleanEntityProperty glow, GeyserBooleanEntityProperty face, List<GeyserFloatEntityProperty> place) {}

    private record Properties(GeyserBooleanEntityProperty moving, GeyserBooleanEntityProperty sneak,
            GeyserBooleanEntityProperty swim, GeyserFloatEntityProperty lie,
            GeyserBooleanEntityProperty elytra, GeyserFloatEntityProperty spread, GeyserFloatEntityProperty flight) {}

    GeyserLink(JavaPlugin plugin, List<String> models, Looks looks) {
        this.looks = looks;
        this.plugin = plugin;
        this.models = models;
    }

    void register() {
        var bus = GeyserApi.api().eventBus();
        EventRegistrar me = EventRegistrar.of(this);
        bus.subscribe(me, GeyserDefineEntitiesEvent.class, this::defineEntities);
        bus.subscribe(me, GeyserDefineEntityPropertiesEvent.class, this::defineProperties);
        bus.subscribe(me, GeyserDefineResourcePacksEvent.class, this::definePack);
        bus.subscribe(me, ServerSpawnEntityEvent.class, this::onSpawn);
    }

    boolean ready() {
        return ready;
    }

    boolean known(String model) {
        return definitions.containsKey(model);
    }

    private void defineEntities(GeyserDefineEntitiesEvent e) {
        for (String model : models) {
            CustomEntityDefinition d = CustomEntityDefinition.of(Identifier.of(NAMESPACE, model));
            e.register(d);
            definitions.put(model, d);
        }
    }

    private void defineProperties(GeyserDefineEntityPropertiesEvent e) {
        Map<String, Properties> made = new HashMap<>();
        for (String model : models) {
            if (!looks.worn(model)) {
                continue;
            }
            Identifier id = Identifier.of(NAMESPACE, model);
            made.put(model, new Properties(
                    e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "moving"), false),
                    e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "sneak"), false),
                    e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "swim"), false),
                    e.registerFloatProperty(id, Identifier.of(NAMESPACE, "lie"), -360f, 360f, 0f),
                    e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "elytra"), false),
                    e.registerFloatProperty(id, Identifier.of(NAMESPACE, "spread"), 0f, 1f, 0f),
                    e.registerFloatProperty(id, Identifier.of(NAMESPACE, "flight"), 0f, 1f, 0f)));
        }
        properties = Map.copyOf(made);
        Map<String, Numbers> any = new HashMap<>();
        for (String model : BedrockModelsPlugin.ANY) {
            Identifier id = Identifier.of(NAMESPACE, model);
            var picture = e.registerIntegerProperty(id, Identifier.of(NAMESPACE, "picture"), 0, 1000, 0);
            var glow = e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "glow"), false);
            var face = e.registerBooleanProperty(id, Identifier.of(NAMESPACE, "face"), false);
            List<GeyserFloatEntityProperty> place = new java.util.ArrayList<>();
            for (String key : List.of("x", "y", "z", "a", "b", "c", "w", "h", "d")) {
                boolean turn = "abc".contains(key);
                place.add(e.registerFloatProperty(id, Identifier.of(NAMESPACE, key), turn ? -180f : -Part.FAR, turn ? 180f : Part.FAR, 0f));
            }
            any.put(model, new Numbers(picture, glow, face, List.copyOf(place)));
        }
        numbers = Map.copyOf(any);
        Map<String, List<GeyserFloatEntityProperty>> moving = new HashMap<>();
        looks.numbers().forEach((model, kinds) -> {
            List<GeyserFloatEntityProperty> list = new java.util.ArrayList<>();
            for (int i = 0; i < kinds.length(); i++) {
                boolean turn = "abc".indexOf(kinds.charAt(i)) >= 0;
                boolean size = "sf".indexOf(kinds.charAt(i)) >= 0;
                list.add(e.registerFloatProperty(Identifier.of(NAMESPACE, model), Identifier.of(NAMESPACE, "n" + i), turn ? -180f : -Part.FAR, turn ? 180f : Part.FAR, size ? 1f : 0f));
            }
            moving.put(model, List.copyOf(list));
        });
        limbs = Map.copyOf(moving);
    }

    private void definePack(GeyserDefineResourcePacksEvent e) {
        try (InputStream in = plugin.getResource("pack.mcpack")) {
            Path file = plugin.getDataFolder().toPath().resolve("BeanBoysModels.mcpack");
            Files.createDirectories(file.getParent());
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            e.register(ResourcePack.create(PackCodec.path(file)));
            ready = !definitions.isEmpty();
        } catch (IOException | RuntimeException ex) {
            // Without the pack the models would be invisible anyway, so nothing is sent.
            plugin.getLogger().log(Level.SEVERE, "Could not give Geyser the Bedrock resource pack. Bedrock players won't see the models.", ex);
        }
    }

    private void onSpawn(ServerSpawnEntityEvent e) {
        String model = stands.get(e.uuid());
        if (model == null) {
            return;
        }
        e.definition(definitions.get(model));
        Pose pose = poses.getOrDefault(e.uuid(), Pose.STILL);
        e.preSpawnConsumer(entity -> {
            if (looks.worn(model)) {
                // Sit at the wearer's feet whatever their pose. The model itself bends with them.
                entity.override(GeyserEntityDataTypes.SEAT_OFFSET, Vector3f.from(0f, -1.62f, 0f));
                entity.updatePropertiesBatched(u -> write(u, model, pose), true);
            }
            Part part = parts.get(e.uuid());
            if (part != null) {
                entity.updatePropertiesBatched(u -> write(u, part), true);
            }
            float[] bend = bent.get(e.uuid());
            if (bend != null) {
                entity.updatePropertiesBatched(u -> write(u, model, bend), true);
            }
            attempt(() -> Inside.prepare(entity, yaws.get(e.uuid())));
        });
    }

    private void write(BatchPropertyUpdater u, String model, Pose pose) {
        Properties p = properties.get(model);
        u.update(p.moving, pose.moving);
        u.update(p.sneak, pose.sneak);
        u.update(p.swim, pose.swim);
        u.update(p.lie, pose.lie);
        u.update(p.elytra, pose.elytra);
        u.update(p.spread, pose.spread);
        u.update(p.flight, pose.flight);
    }

    private void write(BatchPropertyUpdater u, Part part) {
        Numbers n = numbers.get(part.model());
        u.update(n.picture, part.picture());
        u.update(n.glow, part.glow());
        u.update(n.face, part.face());
        float[] values = {part.x(), part.y(), part.z(), part.a(), part.b(), part.c(), part.w(), part.h(), part.d()};
        for (int i = 0; i < values.length; i++) {
            u.update(n.place.get(i), values[i]);
        }
    }

    private void write(BatchPropertyUpdater u, String model, float[] bend) {
        List<GeyserFloatEntityProperty> list = limbs.get(model);
        for (int i = 0; i < bend.length; i++) {
            u.update(list.get(i), bend[i]);
        }
    }

    // ---- called from the server thread --------------------------------------

    static boolean isBedrock(UUID player) {
        return GeyserApi.api().isBedrockPlayer(player);
    }

    void add(UUID stand, String model, float yaw) {
        yaws.put(stand, yaw);
        stands.put(stand, model);
    }

    void remove(UUID stand) {
        stands.remove(stand);
        poses.remove(stand);
        yaws.remove(stand);
        parts.remove(stand);
        bent.remove(stand);
    }

    void pose(UUID stand, Pose pose, Iterable<UUID> viewers) {
        if (pose.equals(poses.put(stand, pose))) {
            return;
        }
        String model = stands.get(stand);
        each(stand, viewers, entity -> entity.updatePropertiesBatched(u -> write(u, model, pose), true));
    }

    void part(UUID stand, Part part, Iterable<UUID> viewers) {
        if (!part.equals(parts.put(stand, part))) {
            each(stand, viewers, entity -> entity.updatePropertiesBatched(u -> write(u, part), true));
        }
    }

    void bend(UUID stand, float[] numbers, Iterable<UUID> viewers) {
        if (!java.util.Arrays.equals(numbers, bent.put(stand, numbers))) {
            String model = stands.get(stand);
            each(stand, viewers, entity -> entity.updatePropertiesBatched(u -> write(u, model, numbers), true));
        }
    }

    void repeat(UUID stand, float yaw, boolean worn, Iterable<UUID> viewers) {
        String model = stands.get(stand);
        Part part = parts.get(stand);
        Pose pose = poses.get(stand);
        float[] bend = bent.get(stand);
        each(stand, viewers, entity -> {
            if (part != null) {
                entity.updatePropertiesBatched(u -> write(u, part), true);
            } else if (pose != null) {
                entity.updatePropertiesBatched(u -> write(u, model, pose), true);
            }
            if (bend != null) {
                entity.updatePropertiesBatched(u -> write(u, model, bend), true);
            }
            Inside.turn(entity, yaw, true);
        });
    }

    /**
     * Java only sends a head direction for living things, but Bedrock wants one with every turn.
     * A worn model is turned from here, because Geyser would also send its out of date position.
     */
    void turn(UUID stand, float yaw, boolean worn, Iterable<UUID> viewers) {
        yaws.put(stand, yaw);
        each(stand, viewers, entity -> Inside.turn(entity, yaw, worn));
    }

    private void each(UUID stand, Iterable<UUID> viewers, java.util.function.Consumer<GeyserEntity> action) {
        for (UUID viewer : viewers) {
            var connection = GeyserApi.api().connectionByUuid(viewer);
            if (connection != null) {
                attempt(() -> Inside.run(connection, () -> {
                    GeyserEntity entity = connection.entities().byUuid(stand);
                    if (entity != null) {
                        attempt(() -> action.accept(entity));
                    }
                }));
            }
        }
    }

    void day(UUID viewer, String text) {
        var connection = GeyserApi.api().connectionByUuid(viewer);
        if (connection != null) {
            attempt(() -> Inside.run(connection, () -> Inside.tip(connection, "beanboysday", text)));
        }
    }

    /** A Geyser update can change its insides. Then only the small part that used them stops working. */
    private void attempt(Runnable r) {
        try {
            r.run();
        } catch (LinkageError | RuntimeException ex) {
            if (complained.compareAndSet(false, true)) {
                plugin.getLogger().log(Level.WARNING, "This version of Geyser works differently inside. Some models may look wrong on Bedrock.", ex);
            }
        }
    }

    /** The parts of Geyser that are not a promised API. */
    private static final class Inside {
        static void prepare(GeyserEntity entity, Float yaw) {
            Entity e = (Entity) entity;
            e.setFlag(EntityFlag.INVISIBLE, false);
            if (yaw != null) {
                e.setYaw(yaw);
            }
            e.setHeadYaw(e.getYaw());
        }

        static void turn(GeyserEntity entity, float yaw, boolean send) {
            Entity e = (Entity) entity;
            e.setHeadYaw(yaw);
            if (!send) {
                return;
            }
            e.setYaw(yaw);
            MoveEntityDeltaPacket packet = new MoveEntityDeltaPacket();
            packet.setRuntimeEntityId(e.geyserId());
            packet.setYaw(yaw);
            packet.setHeadYaw(yaw);
            packet.getFlags().add(MoveEntityDeltaPacket.Flag.HAS_YAW);
            packet.getFlags().add(MoveEntityDeltaPacket.Flag.HAS_HEAD_YAW);
            e.getSession().sendUpstreamPacket(packet);
        }

        static void run(Object connection, Runnable r) {
            ((GeyserSession) connection).ensureInEventLoop(r);
        }

        static void tip(Object connection, String key, String text) {
            ((GeyserSession) connection).sendJsonUIData(key, text);
        }
    }
}
