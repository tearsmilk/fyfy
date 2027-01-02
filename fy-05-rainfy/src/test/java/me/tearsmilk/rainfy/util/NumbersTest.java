package me.tearsmilk.rainfy.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Times and Ranges: every number of the configs goes through them. */
public class NumbersTest {

    @Test
    public void durations() {
        assertEquals(600, Times.ticks("30s", 7));
        assertEquals(6000, Times.ticks("5m", 7));
        assertEquals(72000, Times.ticks("1h", 7));
        assertEquals(15, Times.ticks("15t", 7));
        assertEquals(200, Times.ticks("10", 7));
        assertEquals(30, Times.ticks(" 1.5S ", 7));
        assertEquals(0, Times.ticks("0", 7));
        for (String bad : new String[] {null, "", " ", "s", "abc", "1d2h"}) {
            assertEquals(String.valueOf(bad), 7, Times.ticks(bad, 7));
        }
        assertEquals(Integer.MAX_VALUE, Times.ticks("99999999h", 7));
    }

    @Test
    public void clock() {
        assertEquals("1:15", Times.clock(75));
        assertEquals("0:05", Times.clock(5));
        assertEquals("1:01:01", Times.clock(3661));
        assertEquals("0:00", Times.clock(-3));
    }

    @Test
    public void wholeRangesReachBothEndsAndStayWhole() {
        boolean low = false;
        boolean high = false;
        for (int i = 0; i < 2000; i++) {
            double v = Ranges.roll("2-6", -1);
            assertTrue(v >= 2 && v <= 6 && v == Math.rint(v));
            low |= v == 2;
            high |= v == 6;
            double f = Ranges.roll("0.5-1.5", -1);
            assertTrue(f >= 0.5 && f <= 1.5);
            double n = Ranges.roll("-3--1", 9);
            assertTrue(n >= -3 && n <= -1);
        }
        assertTrue(low && high);
        assertEquals(-4, Ranges.roll("-4", 1), 0);
        assertEquals(1, Ranges.roll("many", 1), 0);
        assertFalse(Ranges.valid("5-"));
        assertEquals("5", Ranges.show(5.0));
        assertEquals("2.5", Ranges.show(2.5));
    }
}
