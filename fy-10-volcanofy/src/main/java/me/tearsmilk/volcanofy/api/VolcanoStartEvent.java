package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.event.Volcano;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A place is found, nothing is announced yet. Cancel it to call the volcano off. Global thread. */
public final class VolcanoStartEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano volcano;
    private boolean cancelled;

    public VolcanoStartEvent(Volcano volcano) {
        this.volcano = volcano;
    }

    public Volcano getVolcano() {
        return volcano;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
