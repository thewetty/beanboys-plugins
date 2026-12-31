package net.thewetty.hunts;

import java.util.Set;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Called on the main thread after a crew was paid. */
public final class HuntWonEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final int danger;
    private final Set<UUID> crew;

    HuntWonEvent(int danger, Set<UUID> crew) {
        this.danger = danger;
        this.crew = Set.copyOf(crew);
    }

    public int getDanger() {
        return danger;
    }

    public Set<UUID> getCrew() {
        return crew;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
