package me.tearsmilk.bowfy.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/** Before money is taken. getMode() is the bought mode, or an empty text for bows, upgrades and refills. */
public final class BowPurchaseEvent extends BowEvent {

    public enum Kind { BOW, MODE, UPGRADE, REFILL }

    private static final HandlerList HANDLERS = new HandlerList();
    private final Kind kind;
    private final String bow;
    private final double price;

    public BowPurchaseEvent(Player player, Kind kind, String bow, String mode, double price) {
        super(player, mode);
        this.kind = kind;
        this.bow = bow;
        this.price = price;
    }

    public Kind getKind() {
        return kind;
    }

    public String getBow() {
        return bow;
    }

    public double getPrice() {
        return price;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
