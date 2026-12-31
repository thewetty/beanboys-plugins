package net.thewetty.bossnights;

import java.util.Set;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** For other plugins: a boss was beaten. Everyone's list of beaten bosses is up to date by now. */
public final class BossBeatenEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final String boss;
    private final Set<UUID> fighters;
    private final UUID lastHitter;

    BossBeatenEvent(String boss, Set<UUID> fighters, UUID lastHitter) {
        this.boss = boss;
        this.fighters = Set.copyOf(fighters);
        this.lastHitter = lastHitter;
    }

    /** The boss's id, for example "shadow". */
    public String getBoss() {
        return boss;
    }

    /** Everyone who hit him. Some may have logged out. */
    public Set<UUID> getFighters() {
        return fighters;
    }

    public UUID getLastHitter() {
        return lastHitter;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
