package me.tearsmilk.bowfy.mode;

/** A rarity from config.yml: an id, a coloured name and its place in the order. */
public final class Rarity {

    public final String id;
    public final String name;
    public final int order;

    public Rarity(String id, String name, int order) {
        this.id = id;
        this.name = name;
        this.order = order;
    }
}
