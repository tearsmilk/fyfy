package me.tearsmilk.buyerfy.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Collections;
import java.util.Map;

/** The seasonal goods have changed. On the main thread (Folia: the global one). */
public final class BuyerSeasonRotateEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Map<String, Double> prices;

    public BuyerSeasonRotateEvent(Map<String, Double> prices) {
        this.prices = Collections.unmodifiableMap(prices);
    }

    /** Price of one piece by the names of season.yml, the same for everybody. */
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
