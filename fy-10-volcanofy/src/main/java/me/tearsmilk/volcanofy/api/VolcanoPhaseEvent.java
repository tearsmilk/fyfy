package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.event.Phase;
import me.tearsmilk.volcanofy.event.Volcano;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A new phase has begun. Global thread. */
public final class VolcanoPhaseEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano volcano;
    private final Phase from;
    private final Phase to;

    public VolcanoPhaseEvent(Volcano volcano, Phase from, Phase to) {
        this.volcano = volcano;
        this.from = from;
        this.to = to;
    }

    public Volcano getVolcano() {
        return volcano;
    }

    public Phase getFrom() {
        return from;
    }

    public Phase getTo() {
        return to;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
