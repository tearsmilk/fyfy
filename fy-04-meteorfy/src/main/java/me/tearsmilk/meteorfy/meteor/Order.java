package me.tearsmilk.meteorfy.meteor;

import java.util.UUID;

/** A summon waiting for its turn. */
public final class Order {

    public final String id;
    public final String type;
    /** Who asked for it; null for the console. Another one when the player gets a new id. */
    public volatile UUID player;
    public final String name;
    /** What was really paid, 0 for a free one. */
    public final double paid;
    /** Id of the economy it was paid from. */
    public final String currency;
    /** How many times it could not land in this run of the server. */
    public int failed;

    public Order(String id, String type, UUID player, String name, double paid, String currency) {
        this.id = id;
        this.type = type;
        this.player = player;
        this.name = name;
        this.paid = paid;
        this.currency = currency;
    }
}
