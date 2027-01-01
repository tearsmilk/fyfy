package me.tearsmilk.enchantfy.loot;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LootBooksTest {

    @Test
    public void entries() {
        assertEquals(new LootBooks.Entry("sweeping_edge", 1, 5), LootBooks.entry("sweeping_edge-1", 5));
        assertEquals(new LootBooks.Entry("drill", 7, 1), LootBooks.entry("DRILL-7", 1));
        assertNull(LootBooks.entry("drill", 1));
        assertNull(LootBooks.entry("drill-x", 1));
    }

    @Test
    public void weights() {
        List<LootBooks.Entry> all = List.of(new LootBooks.Entry("a", 1, 1), new LootBooks.Entry("b", 1, 3));
        assertEquals("a", LootBooks.pick(all, () -> 0).id());
        assertEquals("a", LootBooks.pick(all, () -> 0.2499).id());
        assertEquals("b", LootBooks.pick(all, () -> 0.25).id());
        assertEquals("b", LootBooks.pick(all, () -> 0.9999).id());
        assertNull(LootBooks.pick(List.of(), () -> 0.5));
    }
}
