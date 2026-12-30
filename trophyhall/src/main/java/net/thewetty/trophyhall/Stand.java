package net.thewetty.trophyhall;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One placed trophy. Made only of entities, never blocks, and none of them are saved
 * with the world: they are put back whenever their chunk is loaded.
 */
final class Stand {
    static final double PEDESTAL = 0.95;

    final String trophyId;
    final String world;
    final double x;
    final double y;
    final double z;
    final float yaw;

    private final List<Entity> pedestal = new ArrayList<>();
    private Mannequin statue;
    private TextDisplay label;

    Stand(String trophyId, String world, double x, double y, double z, float yaw) {
        this.trophyId = trophyId;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
    }

    Location base() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, 0);
    }

    boolean loaded() {
        World w = Bukkit.getWorld(world);
        int cx = (int) Math.floor(x) >> 4;
        int cz = (int) Math.floor(z) >> 4;
        return w != null && w.isChunkLoaded(cx, cz) && w.getChunkAt(cx, cz).isEntitiesLoaded();
    }

    boolean owns(Entity e) {
        return e.equals(statue) || e.equals(label) || pedestal.contains(e);
    }

    /** Puts back anything missing. Holder is null while nobody has a score. */
    void update(Trophy t, Component text, PlayerProfile holder) {
        if (!loaded()) {
            return;
        }
        if (pedestal.isEmpty() || !pedestal.stream().allMatch(Entity::isValid)) {
            pedestal.forEach(Entity::remove);
            pedestal.clear();
            buildPedestal(t);
        }
        if (label == null || !label.isValid()) {
            label = base().getWorld().spawn(base().add(0, PEDESTAL + 2.15, 0), TextDisplay.class, d -> {
                common(d);
                d.setBillboard(Display.Billboard.VERTICAL);
                d.setLineWidth(400);
                // Small enough for trophies standing 3 blocks apart.
                d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                        new Vector3f(0.75f), new Quaternionf()));
                d.text(text);
            });
        } else if (!label.text().equals(text)) {
            label.text(text);
        }
        if (holder == null) {
            if (statue != null) {
                statue.remove();
                statue = null;
            }
            return;
        }
        Location at = base().add(0, PEDESTAL, 0);
        ResolvableProfile look = ResolvableProfile.resolvableProfile(holder);
        if (statue == null || !statue.isValid()) {
            statue = at.getWorld().spawn(at, Mannequin.class, m -> {
                common(m);
                m.setGravity(false);
                m.setImmovable(true);
                m.setInvulnerable(true);
                m.setCollidable(false);
                m.setCanPickupItems(false);
                m.setRemoveWhenFarAway(false);
                m.setDescription(null);
                m.setBodyYaw(yaw);
                EntityEquipment e = m.getEquipment();
                if (t.hand() != null) {
                    e.setItemInMainHand(new ItemStack(t.hand()), true);
                }
                if (t.chest() != null) {
                    e.setChestplate(new ItemStack(t.chest()), true);
                }
                m.setProfile(look);
            });
            return;
        }
        if (!statue.getProfile().equals(look)) {
            statue.setProfile(look);
        }
        if (statue.getLocation().distanceSquared(at) > 0.0001) {
            statue.teleport(at);
        }
    }

    private static void common(Entity e) {
        e.setPersistent(false);
        e.setSilent(true);
    }

    private void buildPedestal(Trophy t) {
        slab(Material.POLISHED_BLACKSTONE, 1.0f, 0f, 0.12f);
        slab(Material.SMOOTH_QUARTZ, 0.76f, 0.12f, 0.71f);
        slab(Material.GOLD_BLOCK, 0.9f, 0.83f, 0.12f);
        if (t.icon() != null) {
            pedestal.add(base().getWorld().spawn(base(), ItemDisplay.class, d -> {
                common(d);
                d.setItemStack(new ItemStack(t.icon()));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
                // Squashed flat, so that it looks like a badge on the front.
                d.setTransformation(new Transformation(new Vector3f(0, 0.475f, 0.39f), new Quaternionf(),
                        new Vector3f(0.5f, 0.5f, 0.02f), new Quaternionf()));
            }));
        }
    }

    private void slab(Material block, float width, float from, float height) {
        pedestal.add(base().getWorld().spawn(base(), BlockDisplay.class, d -> {
            common(d);
            d.setBlock(block.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-width / 2, from, -width / 2), new Quaternionf(),
                    new Vector3f(width, height, width), new Quaternionf()));
        }));
    }

    void celebrate() {
        if (loaded()) {
            Location at = base().add(0, PEDESTAL + 1, 0);
            at.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, at, 120, 0.4, 0.8, 0.4, 0.4);
            at.getWorld().spawnParticle(Particle.FIREWORK, at, 60, 0.3, 0.8, 0.3, 0.12);
        }
    }

    void despawn() {
        pedestal.forEach(Entity::remove);
        pedestal.clear();
        if (statue != null) {
            statue.remove();
            statue = null;
        }
        if (label != null) {
            label.remove();
            label = null;
        }
    }
}
