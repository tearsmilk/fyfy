package me.tearsmilk.enchantfy.api;

import me.tearsmilk.enchantfy.enchant.EnchantType;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Two equal books are about to become one. The result is already rolled; it may be changed, or the fusion cancelled (nothing is taken then). */
public final class BookFuseEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final EnchantType type;
    private final int level;
    private int result;
    private boolean cancelled;

    public BookFuseEvent(Player player, EnchantType type, int level, int result) {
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

    /** The level of both books. */
    public int getLevel() {
        return level;
    }

    public int getResult() {
        return result;
    }

    /** Must be one of the steps of the enchantment, otherwise it is ignored. */
    public void setResult(int result) {
        if (type.valid(result)) {
            this.result = result;
        }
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
