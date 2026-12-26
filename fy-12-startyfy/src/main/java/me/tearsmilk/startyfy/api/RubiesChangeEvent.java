package me.tearsmilk.startyfy.api;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Somebody has more or fewer rubies than before; it has happened already. On the thread that has changed it, see {@link #isAsynchronous()}. */
public final class RubiesChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final long before;
    private final long after;
    private final String reason;

    public RubiesChangeEvent(UUID player, long before, long after, String reason) {
        super(!Bukkit.isPrimaryThread());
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
