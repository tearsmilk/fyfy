package me.tearsmilk.systematic.chest;

import me.tearsmilk.systematic.chest.ChestBook.Entry;
import me.tearsmilk.systematic.chest.ChestBook.Spot;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChestBookTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);

    private static ChestBook book() {
        ChestBook b = new ChestBook();
        b.put(new Spot("world", 0, 64, 0), new Entry(A, "Ann", 10));
        b.put(new Spot("world", -1, 64, -17), new Entry(A, "Ann", 5));
        b.put(new Spot("world", 100, 64, 0), new Entry(B, "Bob", 12));
        b.put(new Spot("other", 0, 64, 0), new Entry(B, "Bob", 0));
        return b;
    }

    @Test
    public void whoHasMost() {
        ChestBook b = book();
        assertEquals("[Place[owner=" + A + ", name=Ann, count=15], Place[owner=" + B + ", name=Bob, count=12]]", b.top().toString());
        b.count(new Spot("other", 0, 64, 0), 4);
        assertEquals("Bob", b.top().get(0).name());
        b.remove(new Spot("world", 100, 64, 0));
        assertEquals(4, b.top().get(1).count());
        b.count(new Spot("world", 5, 5, 5), 99);
        assertNull("nobody knows it", b.get(new Spot("world", 5, 5, 5)));
        b.count(new Spot("other", 0, 64, 0), 0);
        assertEquals("nothing is no place", 1, b.top().size());
        assertTrue(b.move(A, B));
        assertEquals(B, b.top().get(0).owner());
        assertEquals(15, b.top().get(0).count());
    }

    @Test
    public void inABox() {
        ChestBook b = book();
        assertEquals(1, b.inside("world", new int[] {0, 0, 0}, new int[] {99, 100, 0}));
        assertEquals("the corners count", 2, b.inside("world", new int[] {0, 64, 0}, new int[] {100, 64, 0}));
        assertEquals(0, b.inside("world", new int[] {0, 65, 0}, new int[] {100, 70, 0}));
        assertEquals("another world", 1, b.inside("other", new int[] {-9, 0, -9}, new int[] {9, 99, 9}));
        assertEquals("below zero", List.of(new Spot("world", -1, 64, -17)), b.chunk("world", -1, -2));
    }

    @Test
    public void theFile() {
        ChestBook b = book();
        String text = b.text();
        assertNotNull(text);
        assertNull("nothing new", b.text());
        b.count(new Spot("world", 0, 64, 0), 10);
        assertNull("the same number", b.text());
        b.again();
        assertEquals(text, b.text());
        ChestBook c = new ChestBook();
        assertEquals(2, c.load(List.of((text + "world\t1\tx\nnonsense\n\n").split("\n"))));
        assertEquals(b.top(), c.top());
        assertEquals(4, c.size());
    }
}
