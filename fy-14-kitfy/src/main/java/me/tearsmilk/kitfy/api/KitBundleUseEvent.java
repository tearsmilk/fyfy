package me.tearsmilk.kitfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Somebody is about to open a bundle. Cancelled = he keeps it. On the thread of the player. */
public final class KitBundleUseEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String kit;
    private final String bundle;
    private boolean cancelled;

    public KitBundleUseEvent(Player player, String kit, String bundle) {
        super(player);
        this.kit = kit;
        this.bundle = bundle;
    }

    /** What comes out of it. */
    public String getKit() {
        return kit;
    }

    /** The id of this one bundle. */
    public String getBundle() {
        return bundle;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
