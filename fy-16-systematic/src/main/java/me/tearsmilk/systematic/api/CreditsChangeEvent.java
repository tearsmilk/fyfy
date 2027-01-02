package me.tearsmilk.systematic.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** The credits of a player have changed; it has happened already. Main thread. He may be away. */
public final class CreditsChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID player;
    private final long before;
    private final long after;
    private final String reason;

    public CreditsChangeEvent(UUID player, long before, long after, String reason) {
        this.player = player;
        this.before = before;
        this.after = after;
        this.reason = reason;
    }

    public UUID getPlayer() {
        return player;
    }

    public long getBefore() {
        return before;
    }

    public long getAfter() {
        return after;
    }

    public String getReason() {
        return reason;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
