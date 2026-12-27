package me.tearsmilk.buyerfy.roll;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class PlayerRollTest {

    private static final UUID A = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID B = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private static final List<String> POOL = Arrays.asList("BONE", "SPIDER_EYE", "STRING", "GUNPOWDER", "ROTTEN_FLESH", "ENDER_PEARL", "SLIME_BALL", "BLAZE_ROD", "GHAST_TEAR", "MAGMA_CREAM");

    @Test
    public void theSameForTheSamePlayerRotationAndSection() {
        assertEquals("fixed for ever: a restart or another Java gives the same", -6084334544149600182L, PlayerRoll.hash("offers"));
        long s = PlayerRoll.seed(A, 42, "offers");
        assertEquals(s, PlayerRoll.seed(A, 42, "offers"));
        assertNotEquals(s, PlayerRoll.seed(B, 42, "offers"));
        assertNotEquals(s, PlayerRoll.seed(A, 43, "offers"));
        assertNotEquals(s, PlayerRoll.seed(A, 42, "black"));
        assertEquals(PlayerRoll.pick(POOL, 4, s), PlayerRoll.pick(POOL, 4, s));
        assertEquals(PlayerRoll.price(100, 0.15, s, "BONE"), PlayerRoll.price(100, 0.15, s, "BONE"), 0);
    }

    @Test
    public void playersGetOtherGoodsButAsMany() {
        int differ = 0;
        for (int rotation = 0; rotation < 50; rotation++) {
            List<String> a = PlayerRoll.pick(POOL, 4, PlayerRoll.seed(A, rotation, "trade"));
            List<String> b = PlayerRoll.pick(POOL, 4, PlayerRoll.seed(B, rotation, "trade"));
            assertEquals(4, a.size());
            assertEquals("no goods twice", 4, new HashSet<>(a).size());
            differ += new HashSet<>(a).equals(new HashSet<>(b)) ? 0 : 1;
        }
        assertTrue(differ > 40);
        assertEquals(POOL.size(), PlayerRoll.pick(POOL, 99, 1).size());
        assertTrue(PlayerRoll.pick(POOL, 0, 1).isEmpty());
        assertTrue(PlayerRoll.pick(new ArrayList<String>(), 3, 1).isEmpty());
    }

    @Test
    public void everyTierHasItsCountForEverybody() {
        Map<String, List<String>> tiers = new LinkedHashMap<>();
        tiers.put("common", POOL.subList(0, 6));
        tiers.put("rare", POOL.subList(6, 9));
        tiers.put("ultra", POOL.subList(9, 10));
        Map<String, Integer> counts = new HashMap<>();
        counts.put("common", 3);
        counts.put("rare", 2);
        counts.put("ultra", 1);
        for (UUID who : new UUID[] {A, B, UUID.randomUUID(), UUID.randomUUID()}) {
            List<String> got = PlayerRoll.pickTiers(tiers, counts, PlayerRoll.seed(who, 7, "offers"));
            assertEquals(6, got.size());
            assertEquals(3, got.stream().filter(POOL.subList(0, 6)::contains).count());
            assertEquals(2, got.stream().filter(POOL.subList(6, 9)::contains).count());
            assertTrue(got.contains("MAGMA_CREAM"));
        }
    }

    @Test
    public void pricesStayNearTheBase() {
        double low = Double.MAX_VALUE;
        double high = 0;
        double sum = 0;
        int n = 0;
        for (int rotation = 0; rotation < 400; rotation++) {
            for (UUID who : new UUID[] {A, B}) {
                double p = PlayerRoll.price(100, 0.15, PlayerRoll.seed(who, rotation, "trade"), "BONE");
                low = Math.min(low, p);
                high = Math.max(high, p);
                sum += p;
                n++;
            }
        }
        assertTrue(low + " " + high, low >= 85 && high <= 115 && low < 92 && high > 108);
        assertEquals(100, sum / n, 2);
        for (int i = 0; i < 200; i++) {
            double p = PlayerRoll.price(1.5, 2.5, 0.1, PlayerRoll.seed(A, i, "trade"), "COAL");
            assertTrue(String.valueOf(p), p >= 1.35 && p <= 2.75);
        }
        assertEquals(50, PlayerRoll.price(50, 0, 3, "x"), 0);
    }

    @Test
    public void theWordyFormsAgree() {
        List<String> shuffled = new ArrayList<>(POOL);
        java.util.Collections.reverse(shuffled);
        assertEquals("the order of the file does not matter", PlayerRoll.pick(A, 3, "offers.rare", POOL, 4, x -> x), PlayerRoll.pick(A, 3, "offers.rare", shuffled, 4, x -> x));
        assertEquals(PlayerRoll.price(100, 0.15, PlayerRoll.seed(A, 3, "trade"), "BONE"), PlayerRoll.price(A, 3, "trade", "BONE", 100, 15), 1e-12);
        double p = PlayerRoll.price(A, 3, "trade", "BONE", 100, 50, 95, 105);
        assertTrue(p >= 95 && p <= 105);
    }
}
