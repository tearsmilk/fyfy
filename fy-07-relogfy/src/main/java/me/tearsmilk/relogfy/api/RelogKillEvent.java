package me.tearsmilk.relogfy.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** A player died in combat: directly, by leaving, or because his body was killed. The victim may be offline. */
public final class RelogKillEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID victim;
    private final String victimName;
    private final UUID killer;
    private final String killerName;
    private final boolean byLeaving;

    public RelogKillEvent(UUID victim, String victimName, UUID killer, String killerName, boolean byLeaving) {
        this.victim = victim;
        this.victimName = victimName;
        this.killer = killer;
        this.killerName = killerName;
        this.byLeaving = byLeaving;
    }

    public UUID getVictim() {
        return victim;
    }

    public String getVictimName() {
        return victimName;
    }

    /** Null when there was no player opponent. */
    public UUID getKiller() {
        return killer;
    }

    public String getKillerName() {
        return killerName;
    }

    /** True when the victim died because he left the server. */
    public boolean isByLeaving() {
        return byLeaving;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
