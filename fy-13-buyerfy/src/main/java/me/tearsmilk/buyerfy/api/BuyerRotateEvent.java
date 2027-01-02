package me.tearsmilk.buyerfy.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Collections;
import java.util.Map;

/** The buyer has new prices. On the main thread (Folia: the global one). */
public final class BuyerRotateEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Map<String, Double> prices;

    public BuyerRotateEvent(Map<String, Double> prices) {
        this.prices = Collections.unmodifiableMap(prices);
    }

    /** Price of one piece by the names of items.yml. What is not in here is not bought now. */
    public Map<String, Double> getPrices() {
        return prices;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
