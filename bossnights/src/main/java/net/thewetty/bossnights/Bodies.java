package net.thewetty.bossnights;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Cat;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Stray;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Wolf;
import org.bukkit.inventory.ItemStack;

/** Makes the mobs. Bedrock players see these too, because they are the game's own. */
final class Bodies {
    private Bodies() {}

    static Mob spawn(Kind kind, Location at, Component name, double health, double melee, FileConfiguration config) {
        Class<? extends Mob> type = switch (kind) {
            case SHADOW -> Wolf.class;
            case JASPER, JIMMY -> Cat.class;
            case SUCKALOT -> MagmaCube.class;
            case HOLLOW -> WitherSkeleton.class;
        };
        Mob boss = at.getWorld().spawn(at, type, b -> {
            basics(b, name);
            b.addScoreboardTag("bossnights_boss");
            coat(b, kind, config);
            set(b, Attribute.MAX_HEALTH, health);
            set(b, Attribute.KNOCKBACK_RESISTANCE, 1);
            set(b, Attribute.STEP_HEIGHT, 1.6);
            set(b, Attribute.ARMOR, 0);
            if (kind == Kind.HOLLOW) {
                set(b, Attribute.ATTACK_DAMAGE, melee);
                set(b, Attribute.MOVEMENT_SPEED, 0.29);
                set(b, Attribute.FOLLOW_RANGE, 64);
                Gear.dressKing(b);
            } else {
                Bukkit.getMobGoals().removeAllGoals(b);
            }
        });
        if (boss instanceof MagmaCube cube) {
            // The game picks a random size while spawning, and a new size resets the rest.
            cube.setSize((int) kind.scale);
            set(boss, Attribute.MAX_HEALTH, health);
            set(boss, Attribute.ARMOR, 0);
        }
        return boss;
    }

    private static void basics(Mob b, Component name) {
        b.setPersistent(false);
        b.setRemoveWhenFarAway(false);
        b.setCanPickupItems(false);
        b.customName(name);
        b.setSilent(true);
        if (b instanceof Ageable a) {
            a.setAdult();
        }
    }

    private static void coat(Mob b, Kind kind, FileConfiguration config) {
        if (b instanceof Wolf wolf) {
            NamespacedKey key = NamespacedKey.minecraft(config.getString("shadow-coat", "black").toLowerCase(Locale.ROOT));
            Wolf.Variant coat = io.papermc.paper.registry.RegistryAccess.registryAccess()
                    .getRegistry(io.papermc.paper.registry.RegistryKey.WOLF_VARIANT).get(key);
            wolf.setVariant(coat == null ? Wolf.Variant.BLACK : coat);
        } else if (b instanceof Cat cat) {
            // Grey with a white chest, and stripy.
            cat.setCatType(kind == Kind.JASPER ? Cat.Type.JELLIE : Cat.Type.TABBY);
        }
        if (kind != Kind.SUCKALOT) {
            set(b, Attribute.SCALE, kind.scale);
        }
    }

    static void sit(Mob b) {
        if (b instanceof Sittable s) {
            s.setSitting(true);
        }
    }

    /** Same look as the boss, but one hit pops it. */
    static Mob decoy(Kind kind, Location at, Component name) {
        return at.getWorld().spawn(at, Cat.class, c -> {
            basics(c, name);
            coat(c, kind, null);
            set(c, Attribute.MAX_HEALTH, 1);
            c.setHealth(1);
            set(c, Attribute.STEP_HEIGHT, 1.6);
            Bukkit.getMobGoals().removeAllGoals(c);
        });
    }

    static Mob dustBunny(Location at, double damage) {
        return at.getWorld().spawn(at, Rabbit.class, r -> {
            basics(r, Component.text("Dust Bunny", NamedTextColor.GRAY));
            r.setRabbitType(Rabbit.Type.THE_KILLER_BUNNY);
            r.customName(Component.text("Dust Bunny", NamedTextColor.GRAY));
            set(r, Attribute.SCALE, 1.6);
            set(r, Attribute.ARMOR, 0);
            set(r, Attribute.MAX_HEALTH, 14);
            r.setHealth(14);
            set(r, Attribute.ATTACK_DAMAGE, damage);
            set(r, Attribute.FOLLOW_RANGE, 64);
        });
    }

    /** The glowing things that hold up his shield. They stand still. */
    static Mob keeper(Kind kind, Location at) {
        World w = at.getWorld();
        Component name = Component.text(kind.keeper, NamedTextColor.LIGHT_PURPLE);
        Mob mob = switch (kind) {
            case SHADOW, SUCKALOT -> {
                Slime ball = w.spawn(at, Slime.class);
                ball.setSize(3);
                yield ball;
            }
            case JASPER -> {
                MagmaCube dot = w.spawn(at, MagmaCube.class);
                dot.setSize(2);
                yield dot;
            }
            case JIMMY -> w.spawn(at.clone().add(0, 0.8, 0), Allay.class, a -> {
                a.getEquipment().setItemInMainHand(new ItemStack(Material.COOKIE));
                set(a, Attribute.SCALE, 2);
            });
            case HOLLOW -> w.spawn(at, Stray.class, s -> {
                Gear.dressAcolyte(s);
                set(s, Attribute.SCALE, 1.2);
            });
        };
        basics(mob, name);
        mob.addScoreboardTag("bossnights_keeper");
        mob.setCustomNameVisible(true);
        mob.setAI(false);
        mob.setGlowing(true);
        set(mob, Attribute.ARMOR, 0);
        set(mob, Attribute.MAX_HEALTH, 50);
        mob.setHealth(50);
        return mob;
    }

    private static void set(LivingEntity e, Attribute a, double value) {
        var at = e.getAttribute(a);
        if (at != null) {
            at.setBaseValue(value);
        }
    }
}
