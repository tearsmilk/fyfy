package me.tearsmilk.systematic.api;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Pebbles are about to lie in a chest that the game is filling, or to come out of a vault. */
public final class PebbleLootEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final NamespacedKey table;
    private final Entity finder;
    private int amount;
    private boolean cancelled;

    public PebbleLootEvent(NamespacedKey table, Entity finder, int amount) {
        this.table = table;
        this.finder = finder;
        this.amount = amount;
    }

    /** minecraft:chests/... */
    public NamespacedKey getTable() {
        return table;
    }

    /** Who has opened it, or null. */
    public Entity getFinder() {
        return finder;
    }

    public int getAmount() {
        return amount;
    }

    /** 1 to 64. */
    public void setAmount(int amount) {
        this.amount = Math.max(1, Math.min(64, amount));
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
