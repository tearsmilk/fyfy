package me.tearsmilk.eventyfy.api;

import me.tearsmilk.eventyfy.event.Volcano;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A player has held out next to a present and its lid is about to open. Cancel it and it stays closed. On the thread of the player. */
public final class PresentOpenEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano tree;
    private final String tier;
    private boolean cancelled;

    public PresentOpenEvent(Volcano tree, Player player, String tier) {
        super(player);
        this.tree = tree;
        this.tier = tier;
    }

    public Volcano getTree() {
        return tree;
    }

    /** From trees.yml: "common", "rare", "epic"; "big" is the big present at the end. */
    public String getTier() {
        return tier;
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
