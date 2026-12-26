package me.tearsmilk.bowfy.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;

/** Base of all BowFy events: a player, a mode and a way to say no. Fired on the player's thread. */
public abstract class BowEvent extends Event implements Cancellable {

    private final Player player;
    private final String mode;
    private boolean cancelled;

    protected BowEvent(Player player, String mode) {
        this.player = player;
        this.mode = mode;
    }

    public Player getPlayer() {
        return player;
    }

    /** Mode id from modes.yml. */
    public String getMode() {
        return mode;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }
}
