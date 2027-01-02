package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import org.bukkit.event.HandlerList;

/** After the end, for each online player at a place that has an on-top-player block. */
public final class RainTopPlayerEvent extends RainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RainTopPlayerEvent(RainContext context) {
        super(context);
    }

    public org.bukkit.entity.Player getPlayer() {
        return getContext().player();
    }

    /** 1 for the winner. */
    public int getPlace() {
        return Integer.parseInt(getContext().vars().get("place"));
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
