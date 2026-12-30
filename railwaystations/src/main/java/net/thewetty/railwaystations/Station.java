package net.thewetty.railwaystations;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;

/** A named spot. A radius of 0 means the one in config.yml. */
record Station(String name, NamespacedKey world, double x, double y, double z, TextColor color, int radius) {

    double distanceSquared(Location at) {
        double dx = at.getX() - x;
        double dz = at.getZ() - z;
        return dx * dx + dz * dz;
    }

    boolean within(Location at, double blocks, double height) {
        return world.equals(at.getWorld().getKey()) && Math.abs(at.getY() - y) <= height
                && distanceSquared(at) <= blocks * blocks;
    }

    Station withName(String v) {
        return new Station(v, world, x, y, z, color, radius);
    }

    Station withColor(TextColor v) {
        return new Station(name, world, x, y, z, v, radius);
    }

    Station withRadius(int v) {
        return new Station(name, world, x, y, z, color, v);
    }
}
