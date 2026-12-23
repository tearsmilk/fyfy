package me.tearsmilk.volcanofy.api;

import me.tearsmilk.volcanofy.event.Volcano;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.inventory.ItemStack;

/** A player is about to take a piece of loot. Cancel it and the piece stays on the ground. On the thread of the player. */
public final class VolcanoLootEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Volcano volcano;
    private final ItemStack item;
    private final boolean rare;
    private boolean cancelled;

    public VolcanoLootEvent(Volcano volcano, Player player, ItemStack item, boolean rare) {
        super(player);
        this.volcano = volcano;
        this.item = item;
        this.rare = rare;
    }

    public Volcano getVolcano() {
        return volcano;
    }

    /** One piece of the item, a copy. Null for money and commands. */
    public ItemStack getItem() {
        return item;
    }

    public boolean isRare() {
        return rare;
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
