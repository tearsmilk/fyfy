package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.util.Times;
import org.bukkit.Location;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BaseLogicTest {

    @Test
    public void sums() {
        assertEquals(5, Money.parse("5"), 0);
        assertEquals(1.25, Money.parse("1,25"), 0);
        for (String bad : new String[] {"0", "-1", "NaN", "Infinity", "1e3", "0x10", "1.234", "", "5d", "9999999999999", "1.2.3", "٣"}) {
            assertEquals(bad, -1, Money.parse(bad), 0);
        }
    }

    @Test
    public void onlyLongWaysAreRemembered() {
        Location from = new Location(null, 10, 64, 10);
        assertFalse(Travels.far(from, new Location(null, 40, 64, 10)));
        assertFalse(Travels.far(from, new Location(null, 30, 74, 25)));
        assertTrue(Travels.far(from, new Location(null, 41, 64, 10)));
        assertTrue(Travels.far(from, new Location(null, 10, 100, 10)));
    }

    @Test
    public void times() {
        assertEquals(90, Times.parse("90"));
        assertEquals(5400, Times.parse("1h30m"));
        assertEquals(172800, Times.parse("2d"));
        assertEquals(600, Times.parse("10 мин"));
        for (String bad : new String[] {"", "x", "10x", "-5", "1h x", "99999999999"}) {
            assertEquals(bad, -1, Times.parse(bad));
        }
    }
}
