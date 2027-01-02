package me.tearsmilk.skillsfy.gui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GainsTest {

    @Test
    public void addsUpAndDrawsOnce() {
        Gains g = new Gains(3000);
        assertTrue(g.add("mining", 5, 1000));
        assertFalse("one redraw for all of a tick", g.add("mining", 5, 1000));
        g.drawn();
        assertTrue(g.add("mining", 2.5, 3999));
        assertEquals(12.5, g.sum(), 0);
        assertFalse(g.over(6998));
        assertTrue(g.over(6999));
    }

    @Test
    public void startsAnew() {
        Gains g = new Gains(3000);
        g.add("mining", 5, 1000);
        g.add("mining", 1, 4000);
        assertEquals("after a pause", 1, g.sum(), 0);
        g.add("digging", 2, 4001);
        assertEquals("another skill", 2, g.sum(), 0);
        assertEquals("digging", g.skill());
    }
}
