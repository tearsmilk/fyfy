package me.tearsmilk.bowfy.mode;

import me.tearsmilk.bowfy.util.Params;

import java.util.Locale;

/** What one shot costs. */
public final class Ammo {

    public enum Type { ARROW, ITEM, MONEY, FREE }

    public final Type type;
    public final double amount;
    public final String item;
    public final String currency;

    public Ammo(Params p) {
        Type t;
        try {
            t = Type.valueOf(p.str("type", "arrow").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            t = Type.ARROW;
        }
        this.type = t;
        double n = p.num("amount", 1D, 0D, 1_000_000D);
        this.amount = t == Type.MONEY ? n : Math.rint(n);
        this.item = p.str("item", "ARROW");
        this.currency = p.str("currency", null);
    }
}
