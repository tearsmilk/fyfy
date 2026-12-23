package me.tearsmilk.startyfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player came into a claim, left it, or went from one to another. On the thread of the player. */
public final class ClaimEnterEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final ClaimInfo from;
    private final ClaimInfo to;

    public ClaimEnterEvent(Player player, ClaimInfo from, ClaimInfo to) {
        super(player);
        this.from = from;
        this.to = to;
    }

    /** null = free land */
    public ClaimInfo getFrom() {
        return from;
    }

    /** null = free land */
    public ClaimInfo getTo() {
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
