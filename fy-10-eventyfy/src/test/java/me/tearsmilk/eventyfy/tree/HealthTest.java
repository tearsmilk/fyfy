package me.tearsmilk.eventyfy.tree;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HealthTest {

    private final UUID a = new UUID(0, 1);
    private final UUID b = new UUID(0, 2);

    @Test
    public void hitsOfAllAddUpAndOnlyOneIsTheLast() {
        Health h = new Health(6, 0);
        int last = 0;
        for (int i = 0; i < 9; i++) {
            last += h.hit(i % 3 == 0 ? a : b, i % 3 == 0 ? "A" : "B", 100) ? 1 : 0; // all in one tick
        }
        assertEquals(1, last);
        assertEquals(0, h.left());
        assertEquals(1, h.damage(), 0);
        assertEquals("B", h.best().name);
        assertEquals(4, h.best().hits);
    }

    @Test
    public void ofEqualsTheFirstIsTheBest() {
        Health h = new Health(10, 0);
        assertNull(h.best());
        h.hit(b, "B", 1);
        h.hit(a, "A", 2);
        h.hit(a, "A", 3);
        h.hit(b, "B", 4);
        assertEquals("A", h.best().name);
    }

    @Test
    public void quarters() {
        Health h = new Health(8, 0);
        StringBuilder seen = new StringBuilder();
        while (h.left() > 0) {
            seen.append(h.quarter());
            h.hit(a, "A", 1);
        }
        assertEquals("44332211", seen.toString());
    }

    @Test
    public void healsOnlyWhenAskedTo() {
        Health never = new Health(5, 0);
        never.hit(a, "A", 1);
        assertFalse(never.heal(1_000_000));
        Health h = new Health(5, 300);
        assertFalse(h.heal(1000));
        h.hit(a, "A", 1000);
        assertFalse(h.heal(1299));
        assertTrue(h.heal(1300));
        assertEquals(5, h.left());
        assertNull(h.best());
        assertFalse(h.heal(1301));
    }

    @Test
    public void anAutoclickerGainsNothing() {
        Pace p = new Pace(5);
        int quick = 0;
        int calm = 0;
        for (int t = 0; t < 100; t++) {
            for (int i = 0; i < 3; i++) {
                quick += p.may(a, t) ? 1 : 0;
            }
            calm += t % 5 == 0 && p.may(b, t) ? 1 : 0;
        }
        assertEquals(20, quick);
        assertEquals(20, calm);
    }
}
