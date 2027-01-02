package me.tearsmilk.buyerfy.gui;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TilesTest {

    @Test
    public void eightStandInTwoRows() {
        assertArrayEquals(new int[] {10, 12, 14, 16, 28, 30, 32, 34}, Tiles.slots(8));
        assertArrayEquals(new int[] {22}, Tiles.slots(1));
        assertArrayEquals(new int[] {20, 22, 24}, Tiles.slots(3));
        assertArrayEquals(new int[] {10, 12, 14, 16, 29, 31, 33}, Tiles.slots(7));
    }

    @Test
    public void everyNumberIsCentredAndInsideOfTheFrame() {
        for (int n = 0; n <= 30; n++) {
            int[] slots = Tiles.slots(n);
            assertEquals(Math.min(n, Tiles.MOST), slots.length);
            Set<Integer> all = new HashSet<>();
            for (int s : slots) {
                assertTrue(n + ": " + Arrays.toString(slots), all.add(s) && s >= 10 && s <= 34 && s % 9 >= 1 && s % 9 <= 7);
            }
            for (int s : slots) { // the left half is the mirror of the right one
                assertTrue(n + ": " + Arrays.toString(slots), all.contains(s / 9 * 9 + 8 - s % 9));
            }
        }
    }
}
