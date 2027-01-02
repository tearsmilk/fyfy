package me.tearsmilk.yumi.api;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Something about the groups or permissions of a player is different: a command, a time that has run out, another
 * plugin, or the settings were read again (then for everybody who is here). It has happened already. On any thread, see
 * {@link #isAsynchronous()}.
 */
public final class GroupChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final String before;
    private final String after;

    public GroupChangeEvent(UUID player, String before, String after) {
        super(!Bukkit.isPrimaryThread());
        this.player = player;
        this.before = before;
        this.after = after;
    }

    /** He may be away. */
    public UUID getPlayer() {
        return player;
    }

    /** His primary group before; the same as {@link #getAfter()} when only something else has changed. */
    public String getBefore() {
        return before;
    }

    public String getAfter() {
        return after;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
