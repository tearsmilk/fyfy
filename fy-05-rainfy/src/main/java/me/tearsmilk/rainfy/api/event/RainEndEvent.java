package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** The rain is over. */
public final class RainEndEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainEndEvent(RainContext context) {
        super(context);
    }

    public me.tearsmilk.rainfy.api.EndReason getReason() {
        return me.tearsmilk.rainfy.api.EndReason.valueOf(getContext().vars().get("reason"));
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
