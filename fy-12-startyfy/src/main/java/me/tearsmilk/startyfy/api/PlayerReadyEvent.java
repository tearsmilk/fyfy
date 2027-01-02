package me.tearsmilk.startyfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * The player is really there: he has joined and, when the login module works, has proved who he is.
 * Once per visit, on the thread of the player. Use it instead of PlayerJoinEvent for everything a player gets to see.
 */
public final class PlayerReadyEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final boolean first;

    public PlayerReadyEvent(Player player, boolean first) {
        super(player);
        this.first = first;
    }

    /** He has never played on this server before. */
    public boolean isFirst() {
        return first;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
