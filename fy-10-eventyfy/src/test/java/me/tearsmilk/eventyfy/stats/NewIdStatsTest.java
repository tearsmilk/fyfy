package me.tearsmilk.eventyfy.stats;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NewIdStatsTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();
    private Stats stats;

    @Before
    public void data() {
        stats = open();
        stats.add(from, "Old", Stats.Stat.LOOT, 10);
        stats.add(from, "Old", Stats.Stat.PRESENTS, 3);
        stats.add(to, "New", Stats.Stat.LOOT, 5);
        assertEquals(10, stats.top(Stats.Stat.LOOT).get(0).value, 0);
    }

    private Stats open() {
        Stats s = new Stats(null, new File(dir.getRoot(), "stats.yml"));
        s.read();
        return s;
    }

    private void holds(Stats s, UUID with, UUID without) {
        assertEquals(15, s.get(with, Stats.Stat.LOOT), 0);
        assertEquals(3, s.get(with, Stats.Stat.PRESENTS), 0);
        assertEquals(0, s.get(without, Stats.Stat.LOOT), 0);
        assertEquals(1, s.top(Stats.Stat.LOOT).size());
        assertEquals(1, s.place(with, Stats.Stat.LOOT));
    }

    @Test
    public void bothAreAddedUpOnceAndAreOnTheDisk() {
        assertTrue(stats.move(from, to));
        holds(stats, to, from);
        assertFalse(stats.move(from, to));
        holds(open(), to, from); // killed right after it
        assertFalse(open().move(from, to));
    }

    @Test
    public void andBackAgain() {
        assertTrue(stats.move(from, to));
        assertTrue(stats.move(to, from));
        holds(stats, from, to);
        holds(open(), from, to);
    }

    @Test
    public void theSameIdLosesNothing() {
        assertFalse(stats.move(from, from));
        assertEquals(10, stats.get(from, Stats.Stat.LOOT), 0);
    }
}
