package me.tearsmilk.bossfy.api;

import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.fight.FightResult;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A fight that had a boss is over. Called on the thread of the arena. */
public final class BossFightEndEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Fight fight;
    private final FightResult result;

    public BossFightEndEvent(Fight fight, FightResult result) {
        this.fight = fight;
        this.result = result;
    }

    public Fight getFight() {
        return fight;
    }

    public FightResult getResult() {
        return result;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
