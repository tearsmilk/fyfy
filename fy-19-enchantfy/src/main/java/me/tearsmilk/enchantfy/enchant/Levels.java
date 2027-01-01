package me.tearsmilk.enchantfy.enchant;

/** Roman numbers, as the game writes levels. */
public final class Levels {

    private static final int[] VALUES = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    private static final String[] LETTERS = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};

    private Levels() {}

    public static String roman(int n) {
        if (n <= 0) {
            return String.valueOf(n);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < VALUES.length; i++) {
            while (n >= VALUES[i]) {
                out.append(LETTERS[i]);
                n -= VALUES[i];
            }
        }
        return out.toString();
    }
}
