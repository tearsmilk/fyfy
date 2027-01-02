package me.tearsmilk.buyerfy.core;

import java.util.ArrayList;
import java.util.List;

/** Pieces of one kind of item a player wants to sell, and what the buyer may count them as. */
public final class Want {

    public static final class Ref {
        public final String key;
        public final boolean season;
        /** Only while these seasonal goods last; null = whatever week it is. */
        public final String week;

        public Ref(String key, boolean season, String week) {
            this.key = key;
            this.season = season;
            this.week = week;
        }
    }

    public final int amount;
    public final List<Ref> as = new ArrayList<>();

    public Want(int amount) {
        this.amount = amount;
    }

    public Want as(String key, boolean season, String week) {
        as.add(new Ref(key, season, week));
        return this;
    }
}
