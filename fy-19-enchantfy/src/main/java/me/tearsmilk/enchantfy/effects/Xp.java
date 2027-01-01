package me.tearsmilk.enchantfy.effects;

import java.util.function.DoubleSupplier;

/** Experience sums of the effects. Parts of a point come by chance, as in the game's furnace. */
public final class Xp {

    private Xp() {
    }

    /** 2.3 -> 2, or 3 with a chance of 30%. roll gives 0..1. */
    public static int round(double amount, DoubleSupplier roll) {
        if (amount <= 0) {
            return 0;
        }
        int whole = (int) Math.floor(amount);
        return whole + (roll.getAsDouble() < amount - whole ? 1 : 0);
    }

    /** The farmer: base experience plus percent per level on top. */
    public static int farmer(int base, int level, int percentPerLevel, DoubleSupplier roll) {
        if (base <= 0 || level <= 0 || percentPerLevel <= 0) {
            return Math.max(0, base);
        }
        return round(base * (1 + level * percentPerLevel / 100.0), roll);
    }
}
