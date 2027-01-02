package me.tearsmilk.chestfy.shop;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What the n-th slot costs. Within a tier: (base + growth * k) * (1 + growth-percent / 100) ^ k,
 * where k is the number of slots bought since the tier started, cut by the maximum.
 */
final class Price {

    /** One stretch of the formula; from = the first bought slot it is for, counted from 1. */
    private static final class Tier {
        final int from;
        final double base;
        final double growth;
        final double percent;
        final double maximum;

        Tier(int from, double base, double growth, double percent, double maximum) {
            this.from = from;
            this.base = base;
            this.growth = growth;
            this.percent = percent;
            this.maximum = maximum;
        }

        double at(int number) {
            int k = number - from;
            double value = base + growth * k;
            if (percent != 0D) {
                value *= Math.pow(1D + percent / 100D, k);
            }
            if (maximum > 0D && value > maximum) {
                value = maximum;
            }
            return value > 0D ? value : 0D;
        }
    }

    private final List<Tier> tiers = new ArrayList<>(); // ascending, the first one starts at 1

    /** @throws IllegalArgumentException when a number is missing or is not one: a typo must not make slots free */
    Price(ConfigurationSection section) {
        // Only what is really written there: get() would fill the gaps with the numbers of the bundled config.
        Map<String, Object> c = section.getValues(false);
        double base = number(c.get("base"), "base", null);
        double growth = number(c.get("growth"), "growth", 0D);
        double percent = number(c.get("growth-percent"), "growth-percent", 0D);
        double maximum = number(c.get("maximum"), "maximum", 0D);
        tiers.add(new Tier(1, base, growth, percent, maximum));
        Object written = c.get("tiers");
        if (written != null && !(written instanceof List)) {
            throw new IllegalArgumentException("tiers is not a list");
        }
        for (Object entry : written == null ? Collections.emptyList() : (List<?>) written) {
            if (!(entry instanceof Map)) {
                throw new IllegalArgumentException("tiers: not a tier: " + entry);
            }
            Map<?, ?> t = (Map<?, ?>) entry;
            double from = number(t.get("from"), "tiers.from", null);
            if (from < 1 || from > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("tiers.from must be 1 or more");
            }
            tiers.add(new Tier((int) from, number(t.get("base"), "tiers.base", base), number(t.get("growth"), "tiers.growth", growth),
                    number(t.get("growth-percent"), "tiers.growth-percent", percent), number(t.get("maximum"), "tiers.maximum", maximum)));
        }
        Collections.sort(tiers, (a, b) -> Integer.compare(a.from, b.from)); // stable: a tier from 1 beats the main formula
    }

    private static double number(Object value, String name, Double def) {
        if (value == null && def != null) {
            return def;
        }
        if (value instanceof Number && !Double.isNaN(((Number) value).doubleValue()) && !Double.isInfinite(((Number) value).doubleValue())) {
            return ((Number) value).doubleValue();
        }
        throw new IllegalArgumentException(name + " is not a number: " + value);
    }

    /**
     * The price of several slots at once, rounded up to cents or, for currencies without
     * fractions, to whole units. May be infinite when the formula explodes.
     *
     * @param bought how many slots were paid for before
     */
    double of(int bought, int amount, boolean whole) {
        double sum = 0D;
        int tier = 0;
        for (int i = 1; i <= amount; i++) {
            long number = Math.min(Integer.MAX_VALUE, (long) Math.max(0, bought) + i);
            while (tier + 1 < tiers.size() && tiers.get(tier + 1).from <= number) {
                tier++;
            }
            sum += tiers.get(tier).at((int) number);
        }
        // The tiny step back keeps 3 * 0.1 from becoming 0.31.
        return whole ? Math.ceil(sum - 1e-6) : Math.ceil(sum * 100D - 1e-4) / 100D;
    }
}
