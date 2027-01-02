package me.tearsmilk.rainfy.api.event;

import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.RunningRain;
import me.tearsmilk.rainfy.api.Trigger;
import org.bukkit.event.Event;

/**
 * Base of all RainFy events. On Folia it is called on the thread that owns the player or drop, or on the
 * global thread when there is none.
 */
public abstract class RainEvent extends Event {

    private final RainContext context;

    protected RainEvent(RainContext context) {
        this.context = context;
    }

    public RunningRain getRain() {
        return context.rain();
    }

    public Trigger getTrigger() {
        return context.trigger();
    }

    /** Placeholders added here with var(...) are available to the actions of the config. */
    public RainContext getContext() {
        return context;
    }
}
