package me.tearsmilk.relogfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Combat of a player is over. */
public final class RelogUntagEvent extends PlayerEvent {

    public enum Reason { TIME, DEATH, OPPONENT_DEATH, LEFT, COMMAND, API }

    private static final HandlerList HANDLERS = new HandlerList();
    private final Reason reason;

    public RelogUntagEvent(Player player, Reason reason) {
        super(player);
        this.reason = reason;
    }

    public Reason getReason() {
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
