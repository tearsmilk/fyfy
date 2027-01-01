package me.tearsmilk.enchantfy.enchant;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FusionTest {

    static EnchantType type(String id, Kind kind, List<Integer> steps) {
        return new EnchantType(id, kind, steps, null, List.of(), Chances.DEFAULT, Map.of(9, new Chances(10, 45, 45)), null);
    }

    static final EnchantType LOOTING = type("looting", Kind.VANILLA, List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
    static final EnchantType DRILL = type("drill", Kind.CUSTOM, List.of(3, 5, 7));
    static final EnchantType MENDING = type("mending", Kind.MENDING, List.of(1, 2, 4));

    @Test
    public void percentAsTheBookSaysIt() {
        assertArrayEquals(new int[] {30, 35, 35}, LOOTING.percent(5));
        assertArrayEquals("the lowest level cannot go down", new int[] {30, 70, 0}, LOOTING.percent(1));
        assertArrayEquals("own chances of a level", new int[] {10, 45, 45}, LOOTING.percent(9));
        assertArrayEquals("mending is no exception", new int[] {30, 70, 0}, MENDING.percent(1));
        assertArrayEquals(new int[] {30, 35, 35}, MENDING.percent(2));
        int[] odd = new Chances(1, 1, 1).percent(false);
        assertEquals(100, odd[0] + odd[1] + odd[2]);
    }

    @Test
    public void rolls() {
        assertEquals(6, Fusion.fuse(LOOTING, 5, () -> 0));
        assertEquals(6, Fusion.fuse(LOOTING, 5, () -> 29.99));
        assertEquals(5, Fusion.fuse(LOOTING, 5, () -> 30));
        assertEquals(5, Fusion.fuse(LOOTING, 5, () -> 64.99));
        assertEquals(4, Fusion.fuse(LOOTING, 5, () -> 65));
        assertEquals(4, Fusion.fuse(LOOTING, 5, () -> 99.99));
        assertEquals("level 1 never goes down", 1, Fusion.fuse(LOOTING, 1, () -> 99.99));
        assertEquals(2, Fusion.fuse(LOOTING, 1, () -> 10));
    }

    @Test
    public void stepsOfTheDrill() {
        assertEquals(5, Fusion.fuse(DRILL, 3, () -> 1));
        assertEquals(7, Fusion.fuse(DRILL, 5, () -> 1));
        assertEquals(3, Fusion.fuse(DRILL, 5, () -> 99));
        assertEquals(3, Fusion.fuse(DRILL, 3, () -> 99));
        assertFalse("the top is not fused", Fusion.possible(DRILL, 7));
        assertFalse("no such level", Fusion.possible(DRILL, 4));
        assertFalse(Fusion.possible(LOOTING, 10));
    }

    @Test
    public void mendingHasChancesToo() {
        assertEquals(2, Fusion.fuse(MENDING, 1, () -> 29.99));
        assertEquals(1, Fusion.fuse(MENDING, 1, () -> 30));
        assertEquals("1/4 never goes down", 1, Fusion.fuse(MENDING, 1, () -> 99.99));
        assertEquals(4, Fusion.fuse(MENDING, 2, () -> 29.99));
        assertEquals(2, Fusion.fuse(MENDING, 2, () -> 64.99));
        assertEquals("2/4 can drop to 1/4", 1, Fusion.fuse(MENDING, 2, () -> 65));
        assertTrue(MENDING.whole(4));
        assertFalse(MENDING.whole(2));
        assertFalse(DRILL.whole(7));
        assertFalse(Fusion.possible(MENDING, 4));
        assertFalse("parts do not go on items", MENDING.applicable(1));
        assertFalse(MENDING.applicable(2));
        assertFalse("the whole one is a book of the game", MENDING.applicable(4));
        assertTrue(DRILL.applicable(3));
    }

    @Test
    public void statistics() {
        java.util.Random r = new java.util.Random(7);
        int up = 0, same = 0, down = 0;
        for (int i = 0; i < 100_000; i++) {
            int n = Fusion.fuse(LOOTING, 5, () -> r.nextDouble() * 100);
            if (n == 6) up++;
            else if (n == 5) same++;
            else down++;
        }
        assertTrue(Math.abs(up - 30_000) < 1000 && Math.abs(same - 35_000) < 1000 && Math.abs(down - 35_000) < 1000);
    }

    @Test
    public void roman() {
        assertEquals("I", Levels.roman(1));
        assertEquals("IV", Levels.roman(4));
        assertEquals("IX", Levels.roman(9));
        assertEquals("X", Levels.roman(10));
        assertEquals("VII", Levels.roman(7));
        assertEquals("CCLV", Levels.roman(255));
    }

    @Test
    public void items() {
        assertTrue(EnchantType.fits("DIAMOND_PICKAXE", List.of("_PICKAXE", "_SHOVEL")));
        assertTrue(EnchantType.fits("NETHERITE_SHOVEL", List.of("_pickaxe", "_shovel")));
        assertFalse(EnchantType.fits("DIAMOND_AXE", List.of("_PICKAXE")));
        assertFalse("_AXE is not _PICKAXE", EnchantType.fits("DIAMOND_PICKAXE", List.of("_AXE")));
        assertTrue(EnchantType.fits("TRIDENT", List.of("TRIDENT")));
        assertTrue(EnchantType.fits("BOW", List.of("*")));
        assertTrue(EnchantType.fits("GOLDEN_HOE", List.of("GOLDEN_")));
    }

    @Test
    public void nextAndPrevious() {
        assertEquals(-1, DRILL.next(7));
        assertEquals(-1, DRILL.previous(3));
        assertEquals(5, DRILL.previous(7));
        assertEquals(3, DRILL.min());
        assertEquals(7, DRILL.max());
    }
}
