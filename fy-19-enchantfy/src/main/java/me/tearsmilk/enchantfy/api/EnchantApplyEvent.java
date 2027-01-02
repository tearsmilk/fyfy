package me.tearsmilk.enchantfy.api;

import me.tearsmilk.enchantfy.enchant.EnchantType;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

/** A book is about to go on an item. The result is the item as it will be; cancelled = nothing is taken. */
public final class EnchantApplyEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final EnchantType type;
    private final int level;
    private final ItemStack result;
    private boolean cancelled;

    public EnchantApplyEvent(Player player, EnchantType type, int level, ItemStack result) {
        this.player = player;
        this.type = type;
        this.level = level;
        this.result = result;
    }

    public Player getPlayer() {
        return player;
    }

    public EnchantType getType() {
        return type;
    }

    public int getLevel() {
        return level;
    }

    /** A copy: changes to it are not used. */
    public ItemStack getResult() {
        return result.clone();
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
