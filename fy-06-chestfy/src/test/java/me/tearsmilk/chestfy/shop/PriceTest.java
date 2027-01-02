package me.tearsmilk.chestfy.shop;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class PriceTest {

    private static Price price(String yaml) {
        YamlConfiguration c = new YamlConfiguration();
        try {
            c.loadFromString(yaml.substring(1, yaml.length() - 1).replace("; ", "\n"));
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return new Price(c);
    }

    @Test
    public void linearGrowthAndMaximum() {
        Price p = price("{base: 100; growth: 10; maximum: 125}");
        assertEquals(100, p.of(0, 1, false), 0);
        assertEquals(120, p.of(2, 1, false), 0);
        assertEquals(125, p.of(3, 1, false), 0);
        assertEquals(100 + 110 + 120 + 125 + 125, p.of(0, 5, false), 0);
    }

    @Test
    public void onePurchaseCostsAsMuchAsManySmallOnes() {
        Price p = price("{base: 100; growth: 7; tiers: [{from: 4, base: 500}, {from: 6, base: 900, growth: 0}]}");
        double single = 0;
        for (int i = 0; i < 20; i++) {
            single += p.of(i, 1, false);
        }
        assertEquals(single, p.of(0, 20, false), 0);
        assertEquals(100 + 107 + 114 + 500 + 507 + 900 * 15, single, 0);
    }

    @Test
    public void percentGrowth() {
        assertEquals(121, price("{base: 100; growth-percent: 10}").of(2, 1, false), 0.011);
        assertEquals(Double.POSITIVE_INFINITY, price("{base: 100; growth-percent: 100}").of(5000, 1, false), 0);
    }

    @Test
    public void rounding() {
        assertEquals(0.3, price("{base: 0.1}").of(0, 3, false), 0);
        assertEquals(1, price("{base: 0.1}").of(0, 3, true), 0);
        assertEquals(5, price("{base: 5}").of(0, 1, true), 0);
        assertEquals(0.01, price("{base: 0.001}").of(0, 1, false), 0);
    }

    @Test
    public void neverNegativeAndFarNumbers() {
        assertEquals(0, price("{base: 5; growth: -1}").of(50, 1, false), 0);
        assertEquals(10, price("{base: 5; maximum: 10; growth: 1}").of(Integer.MAX_VALUE, 1, false), 0);
    }

    @Test
    public void typosAreRefused() {
        for (String bad : new String[] {"{growth: 5}", "{base: 1OO}", "{base: 5; tiers: [{base: 3}]}",
                "{base: 5; tiers: [{from: 0}]}", "{base: 5; tiers: 7}", "{base: .nan}"}) {
            try {
                price(bad);
            } catch (IllegalArgumentException expected) {
                continue;
            }
            fail(bad);
        }
    }

    /** The bundled config.yml stands behind the one of the owner; its numbers must not leak into his formula. */
    @Test
    public void bundledNumbersDoNotFillGaps() throws InvalidConfigurationException {
        YamlConfiguration own = new YamlConfiguration();
        own.loadFromString("a: {base: 5}\nb: {growth: 1}");
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.loadFromString("a: {base: 1000, growth: 50, maximum: 7, tiers: [{from: 2, base: 1}]}\nb: {base: 1000}");
        own.setDefaults(bundled);
        assertEquals(50, new Price(own.getConfigurationSection("a")).of(0, 10, false), 0);
        try {
            new Price(own.getConfigurationSection("b"));
            fail("no base, but a price");
        } catch (IllegalArgumentException expected) {
            // reported in the console, not sold
        }
    }
}
