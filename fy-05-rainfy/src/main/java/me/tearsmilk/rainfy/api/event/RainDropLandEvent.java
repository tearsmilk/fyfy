package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/** A drop reached the ground. Cancelling skips the actions. */
public final class RainDropLandEvent extends RainEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private boolean cancelled;

    public RainDropLandEvent(RainContext context) {
        super(context);
    }

    public me.tearsmilk.rainfy.api.RainDrop getDrop() {
        return getContext().drop();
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
