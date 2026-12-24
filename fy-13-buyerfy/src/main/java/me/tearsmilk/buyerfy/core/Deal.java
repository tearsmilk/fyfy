package me.tearsmilk.buyerfy.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** What the buyer takes and pays right now, already reserved. Ends with {@link Market#paid} or {@link Market#cancel}. */
public final class Deal {

    /** Why nothing can be sold. */
    public enum No { NOTHING, NOT_BOUGHT, LIMIT, CHANGED, TOO_LITTLE }

    public static final class Part {
        public final Goods goods;
        public final boolean season;
        public final int amount;
        public final double sum;
        /** Which of the wants it belongs to. */
        public final int want;
        double drop;

        Part(Goods goods, boolean season, int amount, double sum, int want) {
            this.goods = goods;
            this.season = season;
            this.amount = amount;
            this.sum = sum;
            this.want = want;
        }
    }

    public final UUID player;
    public final List<Part> parts = new ArrayList<>();
    /** Null when there is something to sell. */
    public No no;
    public double total;
    public double multiplier = 1;
    /** Pieces that stay with the player because of a limit. */
    public int over;
    long rotation;
    String day;
    String week;
    boolean open;

    Deal(UUID player) {
        this.player = player;
    }

    public int amount() {
        int n = 0;
        for (Part p : parts) {
            n += p.amount;
        }
        return n;
    }

    /** Pieces that belong to this want. */
    public int amount(int want) {
        int n = 0;
        for (Part p : parts) {
            n += p.want == want ? p.amount : 0;
        }
        return n;
    }
}
