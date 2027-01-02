package me.tearsmilk.skillsfy.gui;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LookTest {

    @Test
    public void bars() {
        assertEquals("....", Look.bar(0, 100, 4, "#", "."));
        assertEquals("#...", Look.bar(0.1, 100, 4, "#", "."));
        assertEquals("###.", Look.bar(99.99, 100, 4, "#", "."));
        assertEquals("####", Look.bar(100, 100, 4, "#", "."));
        assertEquals("####", Look.bar(5, 0, 4, "#", "."));
        assertEquals("....", Look.bar(Double.NaN, 10, 4, "#", "."));
        assertEquals(99, Look.percent(99.99, 100));
        assertEquals(100, Look.percent(0, 0));
    }

    @Test
    public void numbers() {
        assertEquals("0", Look.number(0));
        assertEquals("0.3", Look.number(0.3));
        assertEquals("999.9", Look.number(999.99));
        assertEquals("1 000", Look.number(1000));
        assertEquals("9 999", Look.number(9999.9));
        assertEquals("10k", Look.number(10000));
        assertEquals("999.9k", Look.number(999999));
        assertEquals("1M", Look.number(1000000));
        assertEquals("-2 500", Look.number(-2500));
        assertEquals("5000T", Look.number(5e15));
    }

    @Test
    public void longListsBreakAfterAComma() {
        assertEquals("&7a, b", Look.wrap("&7a, b", 6));
        assertEquals("&7aaaa, \n&7  bbbb, \n&7  cccc", Look.wrap("&7aaaa, bbbb, cccc", 8));
        assertEquals("no comma at all", Look.wrap("no comma at all", 3));
    }

    @Test
    public void pages() {
        assertEquals(1, Look.pages(0, 21));
        assertEquals(1, Look.pages(21, 21));
        assertEquals(2, Look.pages(22, 21));
        assertEquals(1, Look.page(9, 22, 21));
        assertEquals(0, Look.page(-1, 22, 21));
    }

    @Test
    public void iconsStandInsideOfTheFrame() {
        assertArrayEquals(new int[]{12, 14, 22}, Look.spread(3, 2));
        for (int lines = 1; lines <= 4; lines++) {
            for (int n = 0; n <= lines * 7 + 3; n++) {
                Set<Integer> seen = new HashSet<>();
                for (int slot : Look.spread(n, lines)) {
                    assertTrue(seen.add(slot));
                    assertTrue(slot % 9 > 0 && slot % 9 < 8 && slot >= 9 && slot < 9 + lines * 9);
                }
                assertEquals(Math.min(n, lines * 7), seen.size());
            }
        }
    }
}
