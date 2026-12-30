package net.thewetty.clanmap;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.entity.Player;

/**
 * The map mods draw a synced position only if they know a player with that id. This tells one client about a
 * "player" with the boss's name and icon. It is not on the tab list and nobody joins the server.
 * It uses the server's own classes, so if a later version changes them only the boss's icon is lost.
 */
final class Marker {

    /** The face of MHF_Exclamation, Mojang's exclamation mark block. Clients only accept faces Mojang has signed. */
    private static final String FACE = "ewogICJ0aW1lc3RhbXAiIDogMTc5ODYxMDU2OTUwOSwKICAicHJvZmlsZUlkIiA6ICJkM2M0N2Y2ZmFlM2E0NWMxYWQ3Y2UyYzc2MmIwM2FlNi"
            + "IsCiAgInByb2ZpbGVOYW1lIiA6ICJNSEZfRXhjbGFtYXRpb24iLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIg"
            + "OiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNDBiMDVlNjk5ZD"
            + "I4YjNhMjc4YTkyZDE2OWRjYTlkNTdjMDc5MWQwNzk5NGQ4MmRlM2Y5ZWQ0YTQ4YWZlMGUxZCIKICAgIH0KICB9Cn0=";
    private static final String SIGNATURE = "PQPLHjSClF1jZGQAUTznmDF87gjliafQOjaI/If5DN3bye0rrNvkOmshsfj5MrUD/ksuPFvlG9Qswxnhp0KMyuJMqS+SSccTq06MSp819ahcWU"
            + "i3/COuVM3D8jQceNwEtGgh0Hu/vohtDnxS5SfozwMISGqtWeDMVee1CWwoD1/Kcdu8KjMN9y2MK9hiPghAUdNcg+E0nv/gAzF+6vroIoIPTQ/x"
            + "LIIcV78k/ZZMYKrk6sZ+E0tA0L0k0NZ9Ea5QjosYMJu6WbM4aJLlfB6tQuhCrwm+ZezvrsK3EB1XWBwqCfCpOVmzuqqnyYvO2z0cR80a7qN817"
            + "odbUItPqBUjTVGNXM+3NVmptQ72UI6y9QRWAyi0SHMTMRR7g/lHMFzlr3Dp9aMkkOd/R41pQREhs7LFKrhs9wYBVa6XjUHFkG0p4YSnQmjWEYs"
            + "iJwtOEIraM4Je1P9ophR7ZyLxjBq7y1Mo55jSurti4xHQW0PLiq7bjJOS/dc9ihVcpCgg5Wvq/j3KHYWHEpY0mzyuCiaABjx+pEmF2xj4o6LX0"
            + "fHzbfCU3AD4uzaUQO0/pk+hIIugNMDiER3y8+RwSPxjAm3UCj0mhfBHelmRB6JFLeebJC1O6wCiVlMchgcDoG1OkcnLGd4ftLAdHDaRcSYULte"
            + "k16w0Nfze4P8mQJuv1LojOg=";

    private final ClanMapPlugin plugin;
    private boolean broken;

    Marker(ClanMapPlugin plugin) {
        this.plugin = plugin;
    }

    boolean show(Player to, UUID id, String name) {
        if (broken) {
            return false;
        }
        try {
            String shortName = name.length() > 16 ? name.substring(0, 16) : name;
            // Made directly because the server's own profiles don't allow a space in a name.
            Multimap<String, Object> properties = HashMultimap.create();
            properties.put("textures", Class.forName("com.mojang.authlib.properties.Property")
                    .getConstructor(String.class, String.class, String.class).newInstance("textures", FACE, SIGNATURE));
            Class<?> map = Class.forName("com.mojang.authlib.properties.PropertyMap");
            Object profile = Class.forName("com.mojang.authlib.GameProfile").getConstructor(UUID.class, String.class, map)
                    .newInstance(id, shortName, map.getConstructor(Multimap.class).newInstance(properties));
            Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket");
            Class<?> entry = Class.forName(packet.getName() + "$Entry");
            Class<?> mode = Class.forName("net.minecraft.world.level.GameType");
            Object survival = mode.getField("SURVIVAL").get(null);
            Object row = null;
            for (Constructor<?> c : entry.getConstructors()) {
                if (c.getParameterCount() == 9) {
                    row = c.newInstance(id, profile, false, 0, survival, null, true, 0, null);
                }
            }
            if (row == null) {
                throw new NoSuchMethodException("player info entry");
            }
            Object add = Class.forName(packet.getName() + "$Action").getField("ADD_PLAYER").get(null);
            send(to, packet.getConstructor(EnumSet.class, List.class).newInstance(set(add), new ArrayList<>(List.of(row))));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
            return false;
        }
    }

    void hide(Player to, UUID id) {
        if (broken) {
            return;
        }
        try {
            send(to, Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket")
                    .getConstructor(List.class).newInstance(List.of(id)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static EnumSet set(Object value) {
        return EnumSet.of((Enum) value);
    }

    private static void send(Player to, Object packet) throws ReflectiveOperationException {
        Object handle = to.getClass().getMethod("getHandle").invoke(to);
        Object connection = handle.getClass().getField("connection").get(handle);
        Method m = connection.getClass().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
        m.invoke(connection, packet);
    }

    private void fail(Throwable e) {
        broken = true;
        plugin.getLogger().log(Level.WARNING, "This server version can't show the boss's icon on the map. Clanmates and /find still work", e);
    }
}
