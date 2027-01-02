package me.tearsmilk.systematic.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** The active title of a player has changed; it has happened already. Main thread. Texts with section-sign colours, "" = none. */
public final class TitleChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID player;
    private final String beforeId;
    private final String before;
    private final String afterId;
    private final String after;

    public TitleChangeEvent(UUID player, String beforeId, String before, String afterId, String after) {
        this.player = player;
        this.beforeId = beforeId;
        this.before = before;
        this.afterId = afterId;
        this.after = after;
    }

    public UUID getPlayer() {
        return player;
    }

    public String getBefore() {
        return before;
    }

    public String getAfter() {
        return after;
    }

    public String getBeforeId() {
        return beforeId;
    }

    public String getAfterId() {
        return afterId;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
