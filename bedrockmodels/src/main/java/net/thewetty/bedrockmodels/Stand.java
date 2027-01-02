package net.thewetty.bedrockmodels;

import java.util.Collection;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * One model. In the world it is an "interaction": an entity with no body, no size and no effect on anything, never
 * saved, and sent only to Bedrock players. Geyser swaps it for the custom model on the way.
 */
final class Stand {
    static final String TAG = "bedrockmodels";

    final String model;
    /** Null for a stand that follows something instead of riding. */
    final Player wearer;
    private final GeyserLink geyser;
    private final Interaction entity;
    private float yaw;
    private boolean flip;
    private int age;

    Stand(Plugin plugin, GeyserLink geyser, String model, Location at, Player wearer, Collection<Player> viewers, Part part, float[] bend) {
        this.model = model;
        this.geyser = geyser;
        this.wearer = wearer;
        this.yaw = at.getYaw();
        Location spot = at.clone();
        spot.setPitch(0);
        entity = at.getWorld().spawn(spot, Interaction.class, e -> {
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setInteractionWidth(0);
            e.setInteractionHeight(0);
            e.setResponsive(false);
            e.setSilent(true);
            e.addScoreboardTag(TAG);
        });
        geyser.add(entity.getUniqueId(), model, yaw);
        if (part != null) {
            geyser.part(entity.getUniqueId(), part, java.util.List.of());
        }
        if (bend != null) {
            geyser.bend(entity.getUniqueId(), bend, java.util.List.of());
        }
        if (wearer != null) {
            wearer.addPassenger(entity);
        }
        viewers.forEach(v -> show(plugin, v));
    }

    /** Not to the wearer: what is on their back would swing into their first-person view, and the server can't see which view they use. */
    void show(Plugin plugin, Player viewer) {
        if (viewer.equals(wearer)) {
            return;
        }
        viewer.showEntity(plugin, entity);
        age = 0;
    }

    /** Changes sent while a viewer's game was still loading the model can get lost, so say everything again soon after. */
    void settle(Collection<UUID> viewers) {
        if (++age == 10 || age == 40) {
            geyser.repeat(id(), yaw, wearer != null, viewers);
        }
    }

    boolean usable() {
        return entity.isValid() && (wearer == null || wearer.equals(entity.getVehicle()));
    }

    UUID id() {
        return entity.getUniqueId();
    }

    void turn(float to, Collection<UUID> viewers) {
        if (Math.abs(Location.normalizeYaw(to - yaw)) > 0.7f) {
            yaw = to;
            geyser.turn(id(), to, wearer != null, viewers);
        }
    }

    void moveTo(Location at, Collection<UUID> viewers) {
        Location now = entity.getLocation();
        boolean turned = Math.abs(Location.normalizeYaw(at.getYaw() - yaw)) > 0.7f;
        if (!turned && now.getWorld() == at.getWorld() && now.distanceSquared(at) < 1e-6) {
            return;
        }
        turn(at.getYaw(), viewers);
        Location to = at.clone();
        to.setPitch(0);
        to.setYaw(yaw);
        entity.teleport(to);
        // The game only sends moves of an interaction now and then, unless something else about it changed.
        flip = !flip;
        entity.setResponsive(flip);
    }

    void remove() {
        entity.remove();
        geyser.remove(id());
    }

    static boolean isStand(Entity e) {
        return e instanceof Interaction && e.getScoreboardTags().contains(TAG);
    }
}
