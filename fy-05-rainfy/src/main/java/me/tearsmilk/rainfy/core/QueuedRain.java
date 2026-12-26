package me.tearsmilk.rainfy.core;

import java.util.UUID;

/** A rain waiting for its turn. Kept in queue.yml, so paid orders survive a restart. */
public final class QueuedRain {

    public final String rain;
    /** Zone text, or null for the default of the rain. */
    public final String zone;
    /** Null when it was added by the console. Another one when the player gets a new id. */
    public volatile UUID buyer;
    public final String buyerName;
    /** What was paid, for a refund; 0 when free. */
    public final double price;
    /** Id of the economy that was charged, may be null. */
    public final String currency;

    public QueuedRain(String rain, String zone, UUID buyer, String buyerName, double price, String currency) {
        this.rain = rain;
        this.zone = zone;
        this.buyer = buyer;
        this.buyerName = buyerName;
        this.price = price;
        this.currency = currency;
    }
}
