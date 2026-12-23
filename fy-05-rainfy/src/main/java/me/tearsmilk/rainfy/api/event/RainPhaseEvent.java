package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** An on-phase block of the config is due. */
public final class RainPhaseEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainPhaseEvent(RainContext context) {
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
