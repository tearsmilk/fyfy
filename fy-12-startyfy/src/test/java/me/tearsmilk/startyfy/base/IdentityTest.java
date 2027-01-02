package me.tearsmilk.startyfy.base;

import org.bukkit.Location;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;

/** What is only in memory follows a player to his other UUID. */
public class IdentityTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);
    private static final UUID D = new UUID(4, 4);

    @Test
    public void letters() {
        Map<UUID, Set<UUID>> ignored = new HashMap<>();
        ignored.put(C, new HashSet<>(Arrays.asList(A, D)));
        ignored.put(D, new HashSet<>(Collections.singletonList(C)));
        Map<UUID, UUID> last = new HashMap<>();
        last.put(A, C);
        last.put(B, D);
        last.put(C, A);
        for (int i = 0; i < 2; i++) { // the second time changes nothing
            Letters.move(ignored, last, A, B);
            assertEquals(new HashSet<>(Arrays.asList(B, D)), ignored.get(C));
            assertEquals(Collections.singleton(C), ignored.get(D));
            assertEquals(C, last.get(B));
            assertEquals(B, last.get(C));
            assertEquals(2, last.size());
        }
    }

    /** The file of an older version, one of them has another UUID now, and one word is damaged. */
    @Test
    public void ignoreList() {
        assertEquals(new HashSet<>(Arrays.asList(B, D)), Letters.read(A + " nonsense " + D, id -> id.equals(A) ? B : id));
        assertEquals(Collections.emptySet(), Letters.read("", id -> id));
        assertEquals(Collections.emptySet(), Letters.read(null, id -> id));
    }

    @Test
    public void wayBack() {
        Travels t = new Travels(null);
        Location mine = new Location(null, 1, 2, 3);
        t.remember(A, mine);
        t.remember(B, new Location(null, 7, 7, 7));
        t.move(A, B);
        t.move(A, B);
        assertEquals(mine, t.back(B));
        assertEquals(null, t.back(A));
        t.move(B, A);
        assertEquals(mine, t.back(A));
    }
}
