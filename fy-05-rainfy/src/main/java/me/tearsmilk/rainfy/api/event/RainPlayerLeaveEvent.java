package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** The player left the zone or the server while it rained. */
public final class RainPlayerLeaveEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainPlayerLeaveEvent(RainContext context) {
        super(context);
    }

    public org.bukkit.entity.Player getPlayer() {
        return getContext().player();
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
