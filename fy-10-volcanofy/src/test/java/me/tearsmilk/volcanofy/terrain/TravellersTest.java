package me.tearsmilk.volcanofy.terrain;

import org.bukkit.Location;
import org.junit.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

public class TravellersTest {

    private static String under(double x, double z, double width) {
        Set<String> all = new TreeSet<>();
        for (int[] c : Travellers.columns(x, z, width)) {
            all.add(Arrays.toString(c));
        }
        return all.toString();
    }

    /** The place where a player was hurt by the rock of the next column. */
    @Test
    public void aShoulderInTheNextColumnIsSeen() {
        assertEquals("[[61, 59], [61, 60], [62, 59], [62, 60]]", under(62.01, 59.95, 0.6));
        assertEquals("[[-6, 3], [-7, 3]]", under(-5.99, 3.5, 0.6));
    }

    @Test
    public void whoOnlyTouchesAWallStays() {
        assertEquals("[[62, 60]]", under(62.3, 60.7, 0.6));
        assertEquals("[[-6, -4]]", under(-5.7, -3.3, 0.6));
    }

    /** Whoever is moved gets a place that passes the same check. */
    @Test
    public void aBodyFitsInTheMiddle() {
        for (double width : new double[]{0.3, 0.6, 0.9, 1}) {
            for (double x = -3; x < 3; x += 0.07) {
                Location to = Travellers.middle(new Location(null, x, 5, -x));
                assertEquals("[[" + (int) Math.floor(x) + ", " + (int) Math.floor(-x) + "]]", under(to.getX(), to.getZ(), width));
            }
        }
    }
}
