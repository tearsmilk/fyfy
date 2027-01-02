package me.tearsmilk.skillsfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player is about to use an active perk. Cancelled: neither energy nor cooldown is spent. On the thread of the player. */
public final class PerkUseEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String perk;
    private final int level;
    private boolean cancelled;

    public PerkUseEvent(Player player, String perk, int level) {
        super(player);
        this.perk = perk;
        this.level = level;
    }

    /** Id of the perk in perks.yml. */
    public String getPerk() {
        return perk;
    }

    public int getLevel() {
        return level;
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
