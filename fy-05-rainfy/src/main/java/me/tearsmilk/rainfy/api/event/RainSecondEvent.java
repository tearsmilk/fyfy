package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** Every second of a running rain. */
public final class RainSecondEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainSecondEvent(RainContext context) {
        super(context);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
