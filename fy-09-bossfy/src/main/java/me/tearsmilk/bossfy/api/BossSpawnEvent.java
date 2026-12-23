package me.tearsmilk.bossfy.api;

import me.tearsmilk.bossfy.fight.Fight;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** The boss stands in the arena. Called on the thread of the arena. */
public final class BossSpawnEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Fight fight;

    public BossSpawnEvent(Fight fight) {
        this.fight = fight;
    }

    public Fight getFight() {
        return fight;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
