package me.tearsmilk.buyerfy.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

import java.util.Collections;
import java.util.Map;

/** Somebody is about to sell. The items are still in the inventory; cancelled = nothing happens. On the thread of the player. */
public final class BuyerSellEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Map<String, Integer> goods;
    private final Map<String, Integer> seasonal;
    private final double sum;
    private final String economy;
    private boolean cancelled;

    public BuyerSellEvent(Player player, Map<String, Integer> goods, Map<String, Integer> seasonal, double sum, String economy) {
        super(player);
        this.goods = Collections.unmodifiableMap(goods);
        this.seasonal = Collections.unmodifiableMap(seasonal);
        this.sum = sum;
        this.economy = economy;
    }

    /** Pieces by the names of items.yml. */
    public Map<String, Integer> getGoods() {
        return goods;
    }

    /** Pieces by the names of season.yml. */
    public Map<String, Integer> getSeasonal() {
        return seasonal;
    }

    /** What the player gets for all of it. */
    public double getSum() {
        return sum;
    }

    /** vault, cmi, playerpoints or builtin. */
    public String getEconomy() {
        return economy;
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
