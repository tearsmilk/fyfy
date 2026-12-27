package me.tearsmilk.systematic.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player is about to buy pebbles of other players for money. Nothing has moved yet. */
public final class PebbleTradeEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final int amount;
    private final double cost;
    private boolean cancelled;

    public PebbleTradeEvent(Player buyer, int amount, double cost) {
        super(buyer);
        this.amount = amount;
        this.cost = cost;
    }

    public int getAmount() {
        return amount;
    }

    /** For all of them. */
    public double getCost() {
        return cost;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
