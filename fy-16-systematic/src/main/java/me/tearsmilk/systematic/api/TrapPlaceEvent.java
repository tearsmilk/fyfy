package me.tearsmilk.systematic.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A trap is about to go up. Cancelled = it does not, the item stays with the player; tell him why yourself. */
public final class TrapPlaceEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final Location min;
    private final Location max;
    private boolean cancelled;

    public TrapPlaceEvent(Player who, Location min, Location max) {
        super(who);
        this.min = min;
        this.max = max;
    }

    /** The lowest corner of the box, floor and walls included. */
    public Location getMin() {
        return min.clone();
    }

    /** The highest corner. */
    public Location getMax() {
        return max.clone();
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
