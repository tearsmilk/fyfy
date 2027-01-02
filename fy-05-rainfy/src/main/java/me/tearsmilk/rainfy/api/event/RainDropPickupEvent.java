package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/** A player takes a drop. Cancelling leaves it on the ground. The value can be changed with getDrop().setValue(). */
public final class RainDropPickupEvent extends RainEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private boolean cancelled;

    public RainDropPickupEvent(RainContext context) {
        super(context);
    }

    public org.bukkit.entity.Player getPlayer() {
        return getContext().player();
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
