package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** The player is covered by a roof, a helmet or an umbrella. */
public final class RainPlayerShelteredEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainPlayerShelteredEvent(RainContext context) {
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
