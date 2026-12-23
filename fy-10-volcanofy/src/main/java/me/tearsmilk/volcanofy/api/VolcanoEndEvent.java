package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.event.Volcano;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** The land is back, the event is over. Global thread. */
public final class VolcanoEndEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano volcano;
    private final boolean aborted;

    public VolcanoEndEvent(Volcano volcano, boolean aborted) {
        this.volcano = volcano;
        this.aborted = aborted;
    }

    public Volcano getVolcano() {
        return volcano;
    }

    /** Stopped by an admin, by an error or called off before it began. */
    public boolean isAborted() {
        return aborted;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
