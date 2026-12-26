package me.tearsmilk.skillsfy.logic;

/** How several perks for the same thing add up. */
public final class Mix {

    private Mix() {
    }

    /** Bonuses in percent are added, not multiplied: 20 and 30 give x1.5. Never below 0. */
    public static double more(double value, double percent) {
        return Math.max(0, value * (1 + percent / 100));
    }

    /** Two protections of 50 leave a quarter; the whole is not greater than the limit. */
    public static double protect(double before, double percent, double limit) {
        double left = (1 - Math.max(0, Math.min(100, before)) / 100) * (1 - Math.max(0, Math.min(100, percent)) / 100);
        return Math.min(limit, (1 - left) * 100);
    }

    /** 250 percent = two for sure and a half chance of the third. @param roll from 0 to 1 */
    public static int times(double percent, double roll) {
        double v = Math.max(0, percent) / 100;
        int sure = (int) Math.floor(v + 1e-9);
        return sure + (roll < v - sure ? 1 : 0);
    }
}
