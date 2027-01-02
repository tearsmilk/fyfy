package me.tearsmilk.relogfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

import java.util.UUID;

/** A player left in combat. The mode can be changed; a cancelled event means no punishment. */
public final class RelogLeaveEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID opponent;
    private final LeaveKind kind;
    private LeaveMode mode;
    private boolean cancelled;

    public RelogLeaveEvent(Player player, UUID opponent, LeaveKind kind, LeaveMode mode) {
        super(player);
        this.opponent = opponent;
        this.kind = kind;
        this.mode = mode;
    }

    public UUID getOpponent() {
        return opponent;
    }

    public LeaveKind getKind() {
        return kind;
    }

    public LeaveMode getMode() {
        return mode;
    }

    public void setMode(LeaveMode mode) {
        this.mode = mode;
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
