package me.tearsmilk.enchantfy.enchant;

import java.util.function.DoubleSupplier;

/** Two equal books become one: its level goes up, stays or goes down by the chances of that level. */
public final class Fusion {

    private Fusion() {}

    /** Whether two books of this level can be fused: the same enchantment, the same level, not the highest. */
    public static boolean possible(EnchantType type, int level) {
        return type.valid(level) && type.next(level) > 0;
    }

    /**
     * @param roll gives a number from 0 inclusive to 100 exclusive
     * @return the level of the new book
     */
    public static int fuse(EnchantType type, int level, DoubleSupplier roll) {
        if (!possible(type, level)) {
            throw new IllegalArgumentException(type.id() + " " + level + " cannot be fused");
        }
        int way = type.chances(level).outcome(level == type.min(), roll.getAsDouble());
        if (way > 0) {
            return type.next(level);
        }
        if (way < 0 && type.previous(level) > 0) {
            return type.previous(level);
        }
        return level;
    }
}
