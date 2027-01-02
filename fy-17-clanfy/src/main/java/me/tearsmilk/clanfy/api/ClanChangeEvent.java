package me.tearsmilk.clanfy.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Something about the clan of a player is different: he has come or gone, or its level, points, treasury or leader have
 * changed (then for every member). It has happened already, ask {@link ClanFyApi}. Main thread. He may be away.
 */
public final class ClanChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;

    public ClanChangeEvent(UUID player) {
        this.player = player;
    }

    public UUID getPlayer() {
        return player;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
