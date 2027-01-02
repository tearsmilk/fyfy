package me.tearsmilk.startyfy.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * A player gets another UUID: his own licence one after /premium link, or the old one back after an unlink. Called on a
 * thread of the plugin before he joins, nobody with this name is online. Move everything you keep under {@link #getFrom()}
 * to {@link #getTo()} before the handler returns, on the disk too. After a crash it may come twice: when nothing is left
 * under the old UUID, change nothing. A handler has a few seconds; who misses the event asks {@link StartyApi#current}.
 */
public final class PlayerIdentityMoveEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String name;
    private final UUID from;
    private final UUID to;
    private final boolean unlink;

    public PlayerIdentityMoveEvent(String name, UUID from, UUID to, boolean unlink) {
        super(true);
        this.name = name;
        this.from = from;
        this.to = to;
        this.unlink = unlink;
    }

    /** The name on this server. It does not change. */
    public String getName() {
        return name;
    }

    public UUID getFrom() {
        return from;
    }

    public UUID getTo() {
        return to;
    }

    /** true = the binding was taken back, he has the UUID of an offline server again. */
    public boolean isUnlink() {
        return unlink;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
