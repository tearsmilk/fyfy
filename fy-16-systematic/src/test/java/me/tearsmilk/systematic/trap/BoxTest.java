package me.tearsmilk.systematic.trap;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BoxTest {

    @Test
    public void sevenBySeven() {
        Box b = Box.around(10, 64, -5, 7, 7);
        assertEquals(new Box(7, 63, -8, 13, 69, -2), b);
        assertEquals(7, b.width());
        assertEquals(7, b.height());
        List<int[]> shell = b.shell();
        assertEquals("7^3 - 5^3", 343 - 125, shell.size());
        Set<Long> keys = new HashSet<>();
        for (int[] p : shell) {
            assertTrue(b.onShell(p[0], p[1], p[2]));
            keys.add(Box.key(p[0], p[1], p[2]));
        }
        assertEquals("no two blocks share a key", shell.size(), keys.size());
        assertEquals("the floor first", 63, shell.get(0)[1]);
        assertEquals("the ceiling last", 69, shell.get(shell.size() - 1)[1]);
    }

    @Test
    public void theUserIsInside() {
        Box b = Box.around(0, 64, 0, 7, 7);
        assertTrue("feet on the floor", b.inside(0.5, 64.0, 0.5));
        assertTrue("head", b.inside(0.5, 65.8, 0.5));
        assertTrue("five blocks of room", b.inside(0.5, 68.9, 0.5));
        assertTrue("near a wall", b.inside(-1.9, 64, 2.9));
        assertFalse("in the wall", b.inside(-2.1, 64, 0.5));
        assertFalse("under the floor", b.inside(0.5, 63.5, 0.5));
        assertFalse("in the ceiling", b.inside(0.5, 69.2, 0.5));
        assertFalse("shell is not inside", b.onShell(0, 65, 0));
    }

    @Test
    public void overlapAndSpawn() {
        Box a = Box.around(0, 64, 0, 7, 7);
        assertTrue(a.intersects(Box.around(6, 64, 0, 7, 7)));
        assertFalse("touching walls would share a column: 7 apart is free", a.intersects(Box.around(7, 64, 0, 7, 7)));
        assertFalse(a.intersects(Box.around(0, 71, 0, 7, 7)));
        assertTrue(a.nearXZ(0, 0, 1));
        assertTrue("edge 3 blocks out: wall at -3 reaches to x=-3", a.nearXZ(-10, 0.5, 7.1));
        assertFalse(a.nearXZ(-10, 0.5, 7));
        assertFalse(a.nearXZ(100, 100, 64));
    }

    @Test
    public void evenAndSmall() {
        assertEquals("an even width is one larger", 9, Box.around(0, 0, 0, 8, 7).width());
        assertEquals(3, Box.around(0, 0, 0, 1, 1).height());
    }

    @Test
    public void textAndKeys() {
        Box b = new Box(-30000000, -64, 29999999, -29999990, 319, 30000000);
        assertEquals(b, Box.parse(b.text()));
        assertTrue(Box.key(0, -64, 0) != Box.key(0, 0, 0));
        assertTrue(Box.key(-1, 5, 0) != Box.key(0, 5, -1));
    }

    @Test
    public void areas() {
        Settings.Area a = Settings.area("arena", "world 10 0 -5 -10 100 5");
        assertEquals(new Box(-10, 0, -5, 10, 100, 5), a.box());
        assertEquals("world", a.world());
        assertEquals(null, Settings.area("x", "world 1 2 3"));
        assertEquals(null, Settings.area("x", "world a 2 3 4 5 6"));
    }
}
