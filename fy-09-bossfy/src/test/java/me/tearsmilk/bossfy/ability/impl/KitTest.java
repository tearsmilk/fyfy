package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.arena.Cuboid;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/** Attacks on "the whole arena" on arenas of different width. */
public class KitTest {

    @Test
    public void onAnArenaOfTheOldSizeNothingChanges() {
        assertEquals(0.5, Kit.middle(-21, 22, 0.5, 18), 0);
        assertEquals(22, Kit.reach(new Cuboid(-21, 0, -21, 21, 9, 21)), 0);
        assertArrayEquals(new double[] {-21, 22}, Kit.part(-21, 22, 0.5), 0);
        assertArrayEquals(new double[] {0, 40}, Kit.part(0, 40, 5), 0); // the spot of the boss at one side
    }

    @Test
    public void onAWideOneTheyGoWithTheBossAndStayInside() {
        assertEquals(3, Kit.middle(-36, 37, 0.5, 3), 0);
        assertEquals(15, Kit.middle(-36, 37, 0.5, 34), 0);
        assertEquals(-14, Kit.middle(-36, 37, 0.5, -30), 0);
        assertEquals(22, Kit.reach(new Cuboid(-36, 0, -36, 36, 9, 36)), 0);
        assertArrayEquals(new double[] {-7, 37}, Kit.part(-36, 37, 15), 0);
    }
}
