package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ClaimLogicTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final Map<Flag, Boolean> USUAL = new EnumMap<>(Flag.class);

    private static Claim claim(String name, Box box, UUID owner, int priority) {
        Claim c = new Claim(name, "w", box, 1, null);
        c.owner(owner, true);
        c.priority = priority;
        return c;
    }

    @Test
    public void bordersAreExact() {
        ClaimIndex i = new ClaimIndex();
        Claim c = claim("home", new Box(-33, 10, 31, -31, 20, 32), A, 0);
        assertTrue(i.add(c));
        for (int x = -35; x <= -29; x++) {
            for (int y = 9; y <= 21; y++) {
                for (int z = 29; z <= 34; z++) {
                    boolean in = x >= -33 && x <= -31 && y >= 10 && y <= 20 && z >= 31 && z <= 32;
                    assertSame(in ? c : null, i.at("w", x, y, z));
                }
            }
        }
        assertNull(i.at("other", -32, 15, 31));
        assertFalse("names are taken without looking at the case", i.add(claim("HOME", new Box(0, 0, 0, 1, 1, 1), B, 0)));
        assertTrue(i.remove(c));
        assertFalse(i.remove(c));
        assertNull(i.at("w", -32, 15, 31));
        assertTrue(i.all().isEmpty());
    }

    /** The quick index against looking through the whole list, with wide claims among them. */
    @Test
    public void indexIsTheSameAsTheList() {
        Random r = new Random(4);
        ClaimIndex index = new ClaimIndex();
        List<Claim> list = new ArrayList<>();
        for (int n = 0; n < 400; n++) {
            int size = n % 50 == 0 ? 5000 : 60;
            int x = r.nextInt(1000) - 500;
            int z = r.nextInt(1000) - 500;
            Claim c = claim("c" + n, new Box(x, r.nextInt(100), z, x + r.nextInt(size), r.nextInt(100), z + r.nextInt(size)), A, r.nextInt(3));
            index.add(c);
            list.add(c);
            if (n % 3 == 0) {
                Claim gone = list.remove(r.nextInt(list.size()));
                assertTrue(index.remove(gone));
            }
        }
        for (int n = 0; n < 20000; n++) {
            int x = r.nextInt(1200) - 600;
            int y = r.nextInt(100);
            int z = r.nextInt(1200) - 600;
            Claim best = null;
            int all = 0;
            for (Claim c : list) {
                if (c.box.contains(x, y, z)) {
                    all++;
                    if (best == null || c.priority > best.priority || c.priority == best.priority && c.box.volume() < best.box.volume()) {
                        best = c;
                    }
                }
            }
            Claim got = index.at("w", x, y, z);
            assertEquals(best == null, got == null);
            if (best != null) {
                assertEquals(best.priority, got.priority);
                assertEquals(best.box.volume(), got.box.volume());
            }
            assertEquals(all, index.allAt("w", x, y, z).size());
        }
        for (int n = 0; n < 300; n++) {
            int x = r.nextInt(6000) - 3000;
            int z = r.nextInt(6000) - 3000;
            Box b = new Box(x, r.nextInt(100), z, x + r.nextInt(n % 7 == 0 ? 9000 : 100), r.nextInt(100), z + r.nextInt(n % 7 == 0 ? 9000 : 100));
            assertEquals(list.stream().filter(c -> c.box.touches(b)).count(), index.touching("w", b).size());
        }
    }

    @Test
    public void whoMayDoWhat() {
        ClaimIndex i = new ClaimIndex();
        Claim house = claim("house", new Box(0, 0, 0, 20, 20, 20), A, 0);
        house.member(B, true);
        i.add(house);
        assertTrue(i.allowed(Flag.BUILD, "w", 5, 5, 5, A, USUAL));
        assertTrue(i.allowed(Flag.BUILD, "w", 5, 5, 5, B, USUAL));
        assertFalse(i.allowed(Flag.BUILD, "w", 5, 5, 5, C, USUAL));
        assertFalse(i.allowed(Flag.BUILD, "w", 5, 5, 5, null, USUAL));
        assertTrue(i.allowed(Flag.BUILD, "w", 21, 5, 5, C, USUAL));
        house.flag(Flag.USE, "allow");
        assertTrue(i.allowed(Flag.USE, "w", 5, 5, 5, C, USUAL));
        // a room in the house for C only, stronger than the house; its flags are its own, the rest comes from the house
        Claim room = claim("room", new Box(5, 5, 5, 8, 8, 8), A, 1);
        room.member(C, true);
        i.add(room);
        assertTrue(i.allowed(Flag.BUILD, "w", 6, 6, 6, C, USUAL));
        assertFalse("a member of the house is a stranger in the room", i.allowed(Flag.BUILD, "w", 6, 6, 6, B, USUAL));
        assertTrue("the flag of the house below", i.allowed(Flag.USE, "w", 6, 6, 6, B, USUAL));
        room.flag(Flag.USE, "deny");
        assertFalse(i.allowed(Flag.USE, "w", 6, 6, 6, B, USUAL));
        // flags that are for everybody
        house.flag(Flag.PVP, "deny");
        assertFalse(i.allowed(Flag.PVP, "w", 5, 15, 5, A, USUAL));
        assertFalse(i.allowed(Flag.PVP, "w", 6, 6, 6, A, USUAL));
        assertFalse(i.allowed(Flag.EXPLOSIONS, "w", 5, 15, 5, null, USUAL));
        assertTrue(i.allowed(Flag.EXPLOSIONS, "w", 5, 15, 5, null, Collections.singletonMap(Flag.EXPLOSIONS, true)));
        assertTrue(i.allowed(Flag.EXPLOSIONS, "w", 50, 15, 5, null, USUAL));
    }

    @Test
    public void worldSettings() {
        ClaimIndex i = new ClaimIndex();
        Claim world = new Claim("global", "w", null, 0, null);
        world.flag(Flag.BUILD, "deny");
        world.flag(Flag.PVP, "deny");
        world.member(B, true);
        i.global(world);
        i.add(claim("house", new Box(0, 0, 0, 20, 20, 20), A, 0));
        assertFalse(i.allowed(Flag.BUILD, "w", 50, 5, 5, A, USUAL));
        assertTrue(i.allowed(Flag.BUILD, "w", 50, 5, 5, B, USUAL));
        assertTrue(i.allowed(Flag.BUILD, "w", 5, 5, 5, A, USUAL));
        assertFalse(i.allowed(Flag.PVP, "w", 50, 5, 5, B, USUAL));
        assertTrue("a claim does not take over the settings of free land", i.allowed(Flag.PVP, "w", 5, 5, 5, B, USUAL));
        assertTrue(i.allowed(Flag.BUILD, "nether", 50, 5, 5, A, USUAL));
    }

    @Test
    public void thingsDoNotComeIn() {
        ClaimIndex i = new ClaimIndex();
        i.add(claim("a", new Box(0, 0, 0, 9, 9, 9), A, 0));
        i.add(claim("a2", new Box(10, 0, 0, 19, 9, 9), A, 0));
        i.add(claim("b", new Box(20, 0, 0, 29, 9, 9), B, 0));
        assertTrue(i.mayReach("w", 5, 5, 5, 6, 5, 5));
        assertTrue("out", i.mayReach("w", 5, 5, 0, 5, 5, -1));
        assertFalse("in", i.mayReach("w", 5, 5, -1, 5, 5, 0));
        assertTrue("one owner", i.mayReach("w", 9, 5, 5, 10, 5, 5));
        assertFalse("another owner", i.mayReach("w", 19, 5, 5, 20, 5, 5));
        assertTrue(i.mayReach("w", 50, 5, 5, 51, 5, 5));
    }

    @Test
    public void overlap() {
        ClaimIndex i = new ClaimIndex();
        Claim a = claim("a", new Box(0, 0, 0, 9, 9, 9), A, 0);
        a.member(B, true);
        i.add(a);
        assertSame(a, Overlap.blocker(i, "w", new Box(9, 9, 9, 12, 12, 12), B, null, 0));
        assertNull(Overlap.blocker(i, "w", new Box(9, 9, 9, 12, 12, 12), A, null, 0));
        assertNull(Overlap.blocker(i, "w", new Box(10, 9, 9, 12, 12, 12), B, null, 0));
        assertSame(a, Overlap.blocker(i, "w", new Box(12, 9, 9, 13, 12, 12), B, null, 3));
        assertNull(Overlap.blocker(i, "w", new Box(13, 9, 9, 14, 12, 12), B, null, 3));
        assertNull(Overlap.blocker(i, "w", new Box(0, 0, 0, 12, 12, 12), A, a, 0));
    }

    /** While a claim is made bigger or renamed nobody may slip through. */
    @Test
    public void noGapWhileReplacing() throws Exception {
        ClaimIndex i = new ClaimIndex();
        Claim now = claim("a", new Box(0, 0, 0, 9, 9, 9), A, 0);
        i.add(now);
        AtomicBoolean end = new AtomicBoolean();
        AtomicReference<String> hole = new AtomicReference<>();
        Thread t = new Thread(() -> {
            while (!end.get()) {
                if (i.allowed(Flag.BUILD, "w", 5, 5, 5, B, USUAL)) {
                    hole.set("open");
                }
            }
        });
        t.start();
        for (int n = 1; n < 20000; n++) {
            Claim next = now.moved(n % 5 == 0 ? "a" + n : now.name, new Box(-n % 40, 0, 0, 9, 9, 9));
            assertTrue(i.replace(now, next));
            now = next;
        }
        end.set(true);
        t.join();
        assertNull(hole.get());
        assertEquals(1, i.all().size());
        assertSame(now, i.at("w", 5, 5, 5));
        assertNotNull(i.byName(now.name));
        i.add(claim("b", new Box(50, 0, 0, 59, 9, 9), A, 0));
        assertFalse(i.replace(now, now.moved("B", now.box)));
    }
}
