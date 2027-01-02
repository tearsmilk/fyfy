package me.tearsmilk.kitfy.kit;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TagTest {

    private static final byte[] SECRET = "0123456789abcdef".getBytes();

    @Test
    public void thereAndBack() {
        UUID owner = new UUID(3, 4);
        Tag t = Tag.read(SECRET, Tag.make(SECRET, "hero+", "Ab-_1", owner, 77).toString());
        assertNotNull(t);
        assertEquals("hero+", t.kit);
        assertEquals("Ab-_1", t.id);
        assertEquals(owner, t.owner);
        assertEquals(77, t.expires);
        Tag free = Tag.read(SECRET, Tag.make(SECRET, "?random", "x", null, 0).toString());
        assertNull(free.owner);
        assertTrue(free.mystery());
    }

    @Test
    public void nobodyMakesOne() {
        String good = Tag.make(SECRET, "free", "x", null, 0).toString();
        assertNull(Tag.read(SECRET, good.replace("free", "zeus")));
        assertNull(Tag.read(SECRET, good.replace("|x|", "|y|")));
        assertNull(Tag.read("another secret...".getBytes(), good));
        for (String bad : new String[] {null, "", "free", "free|x||0|", "|||"}) {
            assertNull(Tag.read(SECRET, bad));
        }
    }

    /** The luck of a bundle is fixed, and all luck together is even. */
    @Test
    public void chance() {
        int[] tenths = new int[10];
        for (int i = 0; i < 20000; i++) {
            Tag t = Tag.make(SECRET, "?random", "id" + i, null, 0);
            double c = t.chance(SECRET);
            assertEquals(c, Tag.read(SECRET, t.toString()).chance(SECRET), 0);
            tenths[(int) (c * 10)]++;
        }
        for (int n : tenths) {
            assertTrue(String.valueOf(n), n > 1800 && n < 2200);
        }
    }
}
