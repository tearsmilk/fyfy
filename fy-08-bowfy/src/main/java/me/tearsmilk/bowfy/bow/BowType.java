package me.tearsmilk.bowfy.bow;

import me.tearsmilk.bowfy.mode.Rarity;
import me.tearsmilk.bowfy.util.Params;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A bow from bows.yml. */
public final class BowType {

    public enum Wear { NONE, DURABILITY, CHARGES }

    public enum Stat { DAMAGE, SPEED, COOLDOWN }

    /** Price and strength of one upgrade line. */
    public static final class Upgrade {
        public final int max;
        public final double perLevel;
        public final double price;
        public final double growth;
        public final String currency;

        Upgrade(Params p) {
            this.max = p.integer("max", 0, 0, 1000);
            this.perLevel = p.num("per-level", 10D, 0D, 1000D);
            this.price = p.num("price", 0D, 0D, 1e12);
            this.growth = p.num("price-growth", 1D, 0.01D, 100D);
            this.currency = p.str("currency", null);
        }

        public double priceOf(int nextLevel) {
            return Math.rint(price * Math.pow(growth, nextLevel - 1) * 100D) / 100D;
        }
    }

    public final String id;
    public final String name;
    public final List<String> description;
    public final Rarity rarity;
    public final String item;
    public final int customModelData;
    public final String itemModel;
    public final boolean glint;
    public final Params enchants;
    public final double damage;
    public final double speed;
    public final double cooldown;
    /** Modes a new bow already has. */
    public final List<String> modes;
    /** Modes the bow may ever get; empty means all. */
    public final List<String> allowed;
    public final Wear wear;
    public final int wearMax;
    public final double refillPrice;
    public final String refillCurrency;
    public final boolean sold;
    public final double price;
    public final String currency;
    public final Map<Stat, Upgrade> upgrades = new EnumMap<>(Stat.class);

    public BowType(String id, Params p, Rarity rarity, String name, List<String> description) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.rarity = rarity;
        this.item = p.str("item", "BOW");
        this.customModelData = p.integer("custom-model-data", 0);
        this.itemModel = p.str("item-model", "");
        this.glint = p.flag("glint", false);
        this.enchants = p.child("enchants");
        this.damage = p.num("damage-multiplier", 1D, 0D, 1000D);
        this.speed = p.num("speed-multiplier", 1D, 0.05D, 5D);
        this.cooldown = p.num("cooldown-multiplier", 1D, 0D, 100D);
        this.modes = p.strings("modes");
        this.allowed = p.strings("allowed-modes");
        Params w = p.child("wear");
        Wear t;
        try {
            t = Wear.valueOf(w.str("type", "none").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            t = Wear.NONE;
        }
        this.wear = t;
        this.wearMax = w.integer("amount", 300, 1, 10_000_000);
        this.refillPrice = w.num("refill-price", -1D);
        this.refillCurrency = w.str("currency", null);
        Params shop = p.child("shop");
        this.sold = shop.has("price") && shop.flag("sell", true);
        this.price = shop.num("price", 0D, 0D, 1e12);
        this.currency = shop.str("currency", null);
        Params up = p.child("upgrades");
        for (Stat s : Stat.values()) {
            upgrades.put(s, new Upgrade(up.child(s.name().toLowerCase(Locale.ROOT))));
        }
    }

    public boolean allows(String mode) {
        return allowed.isEmpty() || allowed.contains(mode) || modes.contains(mode);
    }
}
