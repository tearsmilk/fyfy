package me.tearsmilk.startyfy.stats;

import me.tearsmilk.startyfy.util.Numbers;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class StatsLogicTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static UUID id(int n) {
        return new UUID(0, n);
    }

    @Test
    public void tiesSharePlaces() {
        Map<UUID, Long> values = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        String[] who = {"Zed", "anna", "Bob", "carl", "dave", "eve"};
        long[] sums = {50, 100, 50, 50, 10, 0};
        for (int i = 0; i < who.length; i++) {
            values.put(id(i), sums[i]);
            names.put(id(i), who[i]);
        }
        values.put(id(99), 70L); // nobody knows his name
        Ranking r = Ranking.of(values, names::get, Collections.singleton("dave"));
        assertEquals(4, r.places.size()); // without eve (0), dave (left out), the nameless
        assertEquals("anna", r.at(1).name);
        assertEquals("Bob", r.at(2).name); // equal ones by name, case ignored
        assertEquals("carl", r.at(3).name);
        assertEquals("Zed", r.at(4).name);
        assertEquals(1, r.rank(id(1)));
        assertEquals(2, r.rank(id(2)));
        assertEquals(2, r.rank(id(3)));
        assertEquals(2, r.rank(id(0)));
        assertEquals(2, r.at(4).rank);
        assertEquals(0, r.rank(id(4)));
        assertEquals(0, r.rank(id(5)));
        assertNull(r.at(5));
        assertNull(r.at(0));
        assertEquals(1, r.pages(10));
        assertEquals(2, r.pages(3));
        assertEquals(1, Ranking.EMPTY.pages(10));
    }

    @Test
    public void rankAfterTieSkips() {
        Map<UUID, Long> values = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        long[] sums = {9, 9, 9, 5, 5, 1};
        for (int i = 0; i < sums.length; i++) {
            values.put(id(i), sums[i]);
            names.put(id(i), "p" + i);
        }
        Ranking r = Ranking.of(values, names::get, Collections.emptySet());
        int[] want = {1, 1, 1, 4, 4, 6};
        for (int i = 0; i < sums.length; i++) {
            assertEquals(want[i], r.at(i + 1).rank);
        }
    }

    @Test
    public void playtime() {
        String[] u = {"d", "h", "m"};
        assertEquals("0m", Numbers.played(0, u));
        assertEquals("0m", Numbers.played(59, u));
        assertEquals("1m", Numbers.played(60, u));
        assertEquals("1h", Numbers.played(3600, u));
        assertEquals("1h 1m", Numbers.played(3661, u));
        assertEquals("23h 59m", Numbers.played(86399, u));
        assertEquals("1d", Numbers.played(86400 + 59 * 60, u)); // minutes are not shown with days
        assertEquals("29d 4h", Numbers.played(29 * 86400 + 4 * 3600 + 120, u));
        assertEquals("1,234,567", Numbers.of(1234567, ","));
        assertEquals("1 234", Numbers.of(1234, " "));
    }

    @Test
    public void bookKeepsAndMoves() throws Exception {
        File f = new File(folder.getRoot(), "stats.txt");
        Book b = new Book(f);
        b.put(id(1), new Book.Page("anna", 3, 2, 7200, 500));
        b.save();
        Book again = new Book(f);
        assertEquals(3, again.pages.get(id(1)).kills);
        assertEquals(7200, again.pages.get(id(1)).playtime);
        again.move(id(1), id(2));
        Book moved = new Book(f);
        assertNull(moved.pages.get(id(1)));
        assertEquals("anna", moved.pages.get(id(2)).name);
        assertEquals(500, moved.pages.get(id(2)).balance);
    }

    @Test
    public void numbersOfTheGameFile() {
        String json = "{\"stats\":{\"minecraft:custom\":{\"minecraft:player_kills\":4,\"minecraft:deaths\":2,\"minecraft:play_time\":72000}},\"DataVersion\":4000}";
        assertEquals(4, Book.number(json, "player_kills"));
        assertEquals(2, Book.number(json, "deaths"));
        assertEquals(72000, Book.number(json, "play_time", "play_one_minute"));
        assertEquals(0, Book.number(json, "nothing"));
    }

    @Test
    public void kinds() {
        assertEquals(Kind.RUBIES, Kind.of("Rubies"));
        assertNull(Kind.of("world"));
    }
}
