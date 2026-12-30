package net.thewetty.clanmap;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;
import org.bukkit.Location;

/** The messages Xaero's Minimap and World Map accept from a server. Both mods use the same ones. */
final class Xaero {

    static final String[] CHANNELS = {"xaerominimap:main", "xaeroworldmap:main"};
    private static final int VERSION = 3;

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private Xaero() {}

    /** The mod answers this with its own version. Until it does, nothing else about players is sent. */
    static byte[] hello() {
        return message(1, o -> o.writeInt(VERSION));
    }

    /** The mods ignore synced positions until the server has named the world. */
    static byte[] world(int id) {
        return message(0, o -> o.writeInt(id));
    }

    static byte[] rules(boolean cave, boolean netherCave, boolean radar) {
        return message(4, o -> {
            o.writeByte(10);
            flag(o, "cm", cave);
            flag(o, "ncm", netherCave);
            flag(o, "r", radar);
            o.writeByte(0);
        });
    }

    static byte[] position(int version, UUID id, Location at) {
        return message(2, o -> {
            o.writeByte(10);
            flag(o, "r", false);
            uuid(o, version, id);
            number(o, "x", at.getX());
            number(o, "y", at.getY());
            number(o, "z", at.getZ());
            o.writeByte(8);
            o.writeUTF("d");
            o.writeUTF(at.getWorld().getKey().toString());
            o.writeByte(0);
        });
    }

    static byte[] remove(int version, UUID id) {
        return message(2, o -> {
            o.writeByte(10);
            flag(o, "r", true);
            uuid(o, version, id);
            o.writeByte(0);
        });
    }

    private static void uuid(DataOutputStream o, int version, UUID id) throws IOException {
        // Mods before network version 3 read two longs, later ones four ints. The bytes in between are the same.
        o.writeByte(version < 3 ? 12 : 11);
        o.writeUTF("i");
        o.writeInt(version < 3 ? 2 : 4);
        o.writeLong(id.getMostSignificantBits());
        o.writeLong(id.getLeastSignificantBits());
    }

    private static void flag(DataOutputStream o, String name, boolean value) throws IOException {
        o.writeByte(1);
        o.writeUTF(name);
        o.writeBoolean(value);
    }

    private static void number(DataOutputStream o, String name, double value) throws IOException {
        o.writeByte(6);
        o.writeUTF(name);
        o.writeDouble(value);
    }

    private static byte[] message(int type, Body body) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            DataOutputStream o = new DataOutputStream(bytes);
            o.writeByte(type);
            body.write(o);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }
}
