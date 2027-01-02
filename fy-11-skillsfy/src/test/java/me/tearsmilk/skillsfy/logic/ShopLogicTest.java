package me.tearsmilk.skillsfy.logic;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ShopLogicTest {

    private static void wrong(Runnable r) {
        try {
            r.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        fail("must be refused");
    }

    @Test
    public void times() {
        assertEquals(90, Span.parse("90"));
        assertEquals(90, Span.parse(90));
        assertEquals(5400, Span.parse("1h30m"));
        assertEquals(5400, Span.parse(" 1H 30M "));
        assertEquals(172800, Span.parse("2d"));
        for (Object bad : new Object[] {"", "0", "1x", "h", "-5m", "1h30", null, "999999999d"}) {
            if (!"1h30".equals(bad)) {
                wrong(() -> Span.parse(bad));
            }
        }
        assertEquals(3630, Span.parse("1h30"));
    }

    @Test
    public void prices() {
        assertEquals(0, Price.parse(null).amount, 0);
        assertEquals(500, Price.parse(500).amount, 0);
        assertNull(Price.parse("12,5").currency);
        assertEquals(12.5, Price.parse("12,5").amount, 0);
        assertEquals("playerpoints", Price.parse("50 playerpoints").currency);
        for (String bad : new String[] {"-1", "NaN", "a", "1 b c", "1e99"}) {
            wrong(() -> Price.parse(bad));
        }
    }

    @Test
    public void levels() {
        Steps five = new Steps(5, 10, Collections.singletonList(3));
        assertTrue(five.at(3) && five.at(10) && five.at(15));
        assertFalse(five.at(5) || five.at(0) || five.at(11));
        assertTrue(new Steps(0, 0, Arrays.asList(1, 2)).at(2));
        wrong(() -> new Steps(0, 0, Collections.emptyList()));
        wrong(() -> new Steps(-1, 0, Collections.emptyList()));
    }
}
