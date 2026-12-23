package me.tearsmilk.minesfy.mine;

/** A rarity from rarities.yml. */
public final class Rarity {

    public final String id;
    public final String name;
    public final double chance;
    public final double price;

    public Rarity(String id, String name, double chance, double price) {
        this.id = id;
        this.name = name;
        this.chance = chance;
        this.price = price;
    }
}
