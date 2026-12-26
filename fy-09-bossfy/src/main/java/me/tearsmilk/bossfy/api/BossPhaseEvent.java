package me.tearsmilk.bossfy.api;

import me.tearsmilk.bossfy.fight.Fight;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A new phase has begun. Called on the thread of the arena. */
public final class BossPhaseEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Fight fight;
    private final int phase;

    public BossPhaseEvent(Fight fight, int phase) {
        this.fight = fight;
        this.phase = phase;
    }

    public Fight getFight() {
        return fight;
    }

    /** 0 is the first phase. */
    public int getPhase() {
        return phase;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
