package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** A player in the rain killed a mob, which is getContext().entity(). */
public final class RainMobKillEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainMobKillEvent(RainContext context) {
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
