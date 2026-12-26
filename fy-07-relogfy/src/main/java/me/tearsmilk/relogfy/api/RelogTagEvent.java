package me.tearsmilk.relogfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

import java.util.UUID;

/** A player is about to get into combat. Not called for hits that only refresh the time. */
public final class RelogTagEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID opponent;
    private final String opponentName;
    private final TagCause cause;
    private int seconds;
    private boolean cancelled;

    public RelogTagEvent(Player player, UUID opponent, String opponentName, TagCause cause, int seconds) {
        super(player);
        this.opponent = opponent;
        this.opponentName = opponentName;
        this.cause = cause;
        this.seconds = seconds;
    }

    /** Null when the fight is with a mob. */
    public UUID getOpponent() {
        return opponent;
    }

    public String getOpponentName() {
        return opponentName;
    }

    public TagCause getCause() {
        return cause;
    }

    public int getSeconds() {
        return seconds;
    }

    public void setSeconds(int seconds) {
        this.seconds = Math.max(1, seconds);
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
