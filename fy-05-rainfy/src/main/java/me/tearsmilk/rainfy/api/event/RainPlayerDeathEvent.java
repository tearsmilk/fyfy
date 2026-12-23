package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** A player died in the rain. */
public final class RainPlayerDeathEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainPlayerDeathEvent(RainContext context) {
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
