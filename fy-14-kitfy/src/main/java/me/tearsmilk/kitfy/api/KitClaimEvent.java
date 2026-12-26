package me.tearsmilk.kitfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Somebody is about to get a kit or to buy a bundle. Cancelled = no money is taken and no cooldown starts. On the thread of the player. */
public final class KitClaimEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String kit;
    private final double price;
    private final boolean bundle;
    private boolean cancelled;

    public KitClaimEvent(Player player, String kit, double price, boolean bundle) {
        super(player);
        this.kit = kit;
        this.price = price;
        this.bundle = bundle;
    }

    public String getKit() {
        return kit;
    }

    public double getPrice() {
        return price;
    }

    /** He pays the price of the bundle, not that of the kit. */
    public boolean isBundle() {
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
