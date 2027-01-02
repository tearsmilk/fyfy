package me.tearsmilk.enchantfy.enchant;

/** What fusing two equal books may bring, in parts of the whole (any numbers, their sum is the whole). */
public record Chances(double raise, double keep, double lower) {

    public static final Chances DEFAULT = new Chances(30, 35, 35);

    public Chances {
        raise = Math.max(0, raise);
        keep = Math.max(0, keep);
        lower = Math.max(0, lower);
        if (raise + keep + lower <= 0) {
            keep = 1;
        }
    }

    /**
     * As they really are at a level: at the lowest one nothing can be lowered (that part keeps it), at the highest nothing
     * is fused at all.
     *
     * @return in percent, summing to 100
     */
    public int[] percent(boolean lowest) {
        double r = raise;
        double k = keep + (lowest ? lower : 0);
        double l = lowest ? 0 : lower;
        double all = r + k + l;
        int pr = (int) Math.round(r * 100 / all);
        int pl = (int) Math.round(l * 100 / all);
        return new int[] {pr, 100 - pr - pl, pl};
    }

    /** @param roll 0 inclusive to 100 exclusive: -1 lower, 0 keep, 1 raise */
    public int outcome(boolean lowest, double roll) {
        double r = raise;
        double k = keep + (lowest ? lower : 0);
        double l = lowest ? 0 : lower;
        double at = roll / 100 * (r + k + l);
        return at < r ? 1 : at < r + k ? 0 : -1;
    }
}
