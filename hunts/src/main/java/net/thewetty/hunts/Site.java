package net.thewetty.hunts;

import java.util.UUID;

/** One undiscovered place. owner is null while it waits for someone to find its compass. */
final class Site {
    final String id;
    final String place;
    final String structure;
    final int x;
    final int z;
    UUID owner;

    Site(String id, String place, String structure, int x, int z, UUID owner) {
        this.id = id;
        this.place = place;
        this.structure = structure;
        this.x = x;
        this.z = z;
        this.owner = owner;
    }
}
