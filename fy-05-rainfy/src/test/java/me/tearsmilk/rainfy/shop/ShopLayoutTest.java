package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.util.Conf;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShopLayoutTest {

    private static ShopLayout layout(String yaml, int rains) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        return ShopLayout.of(Conf.of(y, t -> t), rains);
    }

    /** Whatever the height and the number of rains: one free slot each, inside the frame, mirrored left to right. */
    @Test
    public void linesAreCentredInsideTheFrame() throws Exception {
        for (String rows : new String[] {"auto", "1", "3", "4", "5", "6"}) {
            for (int rains = 0; rains <= 70; rains++) {
                ShopLayout l = layout("rows: " + rows, rains);
                int left = rains;
                for (int page = 0; page < l.pages(rains); page++) {
                    int[] slots = l.slots(Math.min(l.perPage, left));
                    left -= slots.length;
                    Set<Integer> seen = new HashSet<>();
                    for (int slot : slots) {
                        assertTrue(rows + " " + rains, seen.add(slot) && slot < l.size && !l.frame(slot));
                    }
                    for (int slot : slots) {
                        assertTrue(rows + " " + rains, seen.contains(slot / 9 * 9 + 8 - slot % 9));
                    }
                }
                assertEquals(rows + " " + rains, 0, left);
            }
        }
    }

    @Test
    public void ownSlotsAndButtons() throws Exception {
        ShopLayout l = layout("rows: 4\nrain-slots: [3, 5, 5, 99, x]", 5);
        assertEquals(36, l.size);
        assertEquals(3, l.pages(5));
        assertArrayEquals(new int[] {3, 5}, l.slots(2));
        assertTrue(l.frame(4));
        assertFalse(l.frame(5));
        assertEquals(30, l.slot("last+3"));
        assertEquals(7, l.slot("7"));
        assertEquals(-1, l.slot("36"));
        assertEquals(-1, l.slot("last+9"));
        assertEquals(-1, l.slot(""));
    }
}
