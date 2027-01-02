package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.api.ClaimInfo;
import me.tearsmilk.startyfy.api.ClaimsApi;
import me.tearsmilk.startyfy.axe.Box;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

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

    private static boolean claimed(ClaimIndex i, String world, int... b) {
        ClaimsApi.source(new ClaimsApi.Source() {
            @Override
            public ClaimInfo at(Location at) {
                return null;
            }

            @Override
            public boolean may(Player player, Location at, String flag) {
                return true;
            }

            @Override
            public Collection<ClaimInfo> of(UUID owner) {
                return Collections.emptyList();
            }

            @Override
            public boolean touched(String w, int x1, int y1, int z1, int x2, int y2, int z2) {
                return i.anyIn(w, new Box(x1, y1, z1, x2, y2, z2));
            }
        });
        try {
            return ClaimsApi.isClaimed(world, b[0], b[1], b[2], b[3], b[4], b[5]);
        } finally {
            ClaimsApi.source(null);
        }
    }

    @Test
    public void claimedBox() {
        assertFalse("no module", ClaimsApi.isClaimed("w", 0, 0, 0, 1, 1, 1));
        ClaimIndex i = new ClaimIndex();
        assertFalse("nothing at all", claimed(i, "w", -70, -64, -70, 70, 319, 70));
        i.global(claim("w", null, A, 0));
        assertFalse("only the settings of the world", claimed(i, "w", -70, -64, -70, 70, 319, 70));
        assertFalse("the same, a huge box", claimed(i, "w", -30000000, -64, -30000000, 30000000, 319, 30000000));
        i.add(claim("home", new Box(100, 60, 100, 110, 70, 110), A, 0));
        assertTrue("claim within the box", claimed(i, "w", 40, -64, 40, 180, 319, 180));
        assertTrue("box within the claim", claimed(i, "w", 104, 64, 104, 105, 65, 105));
        for (int c = 0; c < 8; c++) { // every corner: one common block, and one block beside on each axis
            int x = (c & 1) == 0 ? 100 : 110;
            int y = (c & 2) == 0 ? 60 : 70;
            int z = (c & 4) == 0 ? 100 : 110;
            int ox = (c & 1) == 0 ? -1 : 1;
            int oy = (c & 2) == 0 ? -1 : 1;
            int oz = (c & 4) == 0 ? -1 : 1;
            assertTrue(claimed(i, "w", x, y, z, x + 140 * ox, y + 140 * oy, z + 140 * oz));
            assertFalse(claimed(i, "w", x + ox, y, z, x + 140 * ox, y + 140 * oy, z + 140 * oz));
            assertFalse(claimed(i, "w", x, y + oy, z, x + 140 * ox, y + 140 * oy, z + 140 * oz));
            assertFalse(claimed(i, "w", x, y, z + oz, x + 140 * ox, y + 140 * oy, z + 140 * oz));
        }
        assertFalse("other world", claimed(i, "other", 40, -64, 40, 180, 319, 180));
        assertFalse("no world", claimed(i, null, 40, -64, 40, 180, 319, 180));
        assertTrue("mixed-up corners", claimed(i, "w", 180, 319, 40, 40, -64, 180));
        assertTrue("a huge box goes through the names", claimed(i, "w", -30000000, -64, -30000000, 30000000, 319, 30000000));
        assertFalse(claimed(i, "w", -30000000, 71, -30000000, 30000000, 319, 30000000));
        i.add(claim("wide", new Box(5000, 0, 5000, 15000, 100, 15000), A, 0));
        assertTrue("a wide claim", claimed(i, "w", 9000, 100, 9000, 9140, 319, 9140));
        assertFalse(claimed(i, "w", 9000, 101, 9000, 9140, 319, 9140));
    }

    /** The same answer as the whole list gives, also for boxes over negative places. */
    @Test
    public void claimedIsTheSameAsTouching() {
        Random r = new Random(9);
        ClaimIndex i = new ClaimIndex();
        for (int n = 0; n < 300; n++) {
            int x = r.nextInt(8000) - 4000;
            int z = r.nextInt(8000) - 4000;
            i.add(claim("c" + n, new Box(x, r.nextInt(200), z, x + r.nextInt(n % 60 == 0 ? 3000 : 50), r.nextInt(200), z + r.nextInt(50)), A, 0));
        }
        int yes = 0;
        for (int n = 0; n < 20000; n++) {
            int x = r.nextInt(8000) - 4000;
            int z = r.nextInt(8000) - 4000;
            int y = r.nextInt(200);
            Box b = new Box(x, y, z, x + 140, y + r.nextInt(100), z + 140);
            boolean is = !i.touching("w", b).isEmpty();
            assertEquals(is, i.anyIn("w", b));
            yes += is ? 1 : 0;
        }
        assertTrue("both answers happen: " + yes, yes > 1000 && yes < 19000);
    }

    private static YamlConfiguration disk(ClaimIndex i, Map<UUID, String> names) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(ClaimFile.write(i, names).saveToString());
        return y;
    }

    private static ClaimIndex load(YamlConfiguration y, Map<UUID, String> names) {
        ClaimIndex i = new ClaimIndex();
        ClaimFile.read(y, i, names, Logger.getAnonymousLogger());
        return i;
    }

    /** A is the offline UUID, C the one of the licence, B a friend. */
    private static ClaimIndex village(Map<UUID, String> names) {
        ClaimIndex i = new ClaimIndex();
        Claim house = new Claim("House", "w", new Box(0, 0, 0, 9, 9, 9), 7, new int[] {5, 5, 5}); // of a private block
        house.kind = "small";
        house.owner(A, true);
        house.member(B, true);
        i.add(house);
        Claim shared = claim("shared", new Box(20, 0, 0, 29, 9, 9), B, 0);
        shared.owner(A, true);
        i.add(shared);
        Claim guest = claim("guest", new Box(40, 0, 0, 49, 9, 9), B, 0);
        guest.member(A, true);
        i.add(guest);
        i.add(claim("other", new Box(60, 0, 0, 69, 9, 9), B, 0));
        Claim world = new Claim(ClaimsModule.GLOBAL, "w", null, 0, null);
        world.member(A, true);
        i.global(world);
        names.put(A, "Ann");
        names.put(B, "Bob");
        return i;
    }

    private static void moved(ClaimIndex i, Map<UUID, String> names) {
        assertEquals(Collections.singleton(C), i.byName("house").owners());
        assertEquals(Collections.singleton(B), i.byName("house").members());
        assertEquals("small", i.byName("house").kind);
        assertEquals(5, i.byName("house").block[0]);
        assertEquals(new HashSet<>(Arrays.asList(B, C)), i.byName("shared").owners());
        assertEquals(Collections.singleton(C), i.byName("guest").members());
        assertEquals(Collections.singleton(B), i.byName("other").owners());
        assertTrue(i.byName("other").members().isEmpty());
        assertEquals(Collections.singleton(C), i.global("w").members());
        assertTrue(i.allowed(Flag.BUILD, "w", 5, 5, 5, C, USUAL));
        assertFalse(i.allowed(Flag.BUILD, "w", 5, 5, 5, A, USUAL));
        assertEquals("Ann", names.get(C));
        assertFalse(names.containsKey(A));
    }

    @Test
    public void claimsFollowTheLicence() throws Exception {
        Map<UUID, String> names = new HashMap<>();
        ClaimIndex i = village(names);
        String before = ClaimFile.write(i, names).saveToString();
        assertTrue(ClaimFile.move(i, names, A, C));
        moved(i, names);
        String after = ClaimFile.write(i, names).saveToString();
        assertFalse("nothing of the old one is left on the disk", after.contains(A.toString()));
        Map<UUID, String> read = new HashMap<>();
        moved(load(disk(i, names), read), read);
        assertFalse("twice", ClaimFile.move(i, names, A, C));
        assertEquals(after, ClaimFile.write(i, names).saveToString());
        assertFalse("onto himself", ClaimFile.move(i, names, C, C));
        assertTrue("and back", ClaimFile.move(i, names, C, A));
        assertEquals(new java.util.TreeSet<>(Arrays.asList(before.split("\n"))), new java.util.TreeSet<>(Arrays.asList(ClaimFile.write(i, names).saveToString().split("\n"))));
    }

    @Test
    public void claimsFollowAfterACrash() throws Exception {
        Map<UUID, String> names = new HashMap<>();
        ClaimIndex i = village(names);
        YamlConfiguration old = disk(i, names);
        ClaimFile.move(i, names, A, C); // and the server dies before the file is written
        Map<UUID, String> read = new HashMap<>();
        ClaimIndex next = load(old, read);
        assertTrue(ClaimFile.move(next, read, A, C));
        moved(next, read);
        Map<UUID, String> again = new HashMap<>();
        ClaimIndex third = load(disk(next, read), again); // dies after the file, before the end of the move was noted
        assertFalse(ClaimFile.move(third, again, A, C));
        moved(third, again);
    }

    @Test
    public void claimsOfTheLicenceStay() {
        Map<UUID, String> names = new HashMap<>();
        ClaimIndex i = village(names);
        i.add(claim("mine", new Box(80, 0, 0, 89, 9, 9), C, 0));
        i.byName("house").member(C, true);
        i.byName("shared").member(C, true);
        i.byName("guest").owner(C, true);
        assertTrue(ClaimFile.move(i, names, A, C));
        assertEquals(Collections.singleton(C), i.byName("mine").owners());
        assertEquals(Collections.singleton(C), i.byName("house").owners());
        assertEquals("an owner is no member too", Collections.singleton(B), i.byName("house").members());
        assertTrue(i.byName("shared").members().isEmpty());
        assertEquals(new HashSet<>(Arrays.asList(B, C)), i.byName("guest").owners());
        assertTrue(i.byName("guest").members().isEmpty());
        ClaimIndex empty = new ClaimIndex();
        empty.add(claim("mine", new Box(0, 0, 0, 9, 9, 9), C, 0));
        assertFalse("the old one had nothing", ClaimFile.move(empty, names, A, C));
        assertEquals(Collections.singleton(C), empty.byName("mine").owners());
    }

    /** Others read while he moves: a stranger never gets in and the friend never loses his right. */
    @Test
    public void readersDuringAMove() throws Exception {
        ClaimIndex i = village(new HashMap<>());
        AtomicBoolean end = new AtomicBoolean();
        AtomicReference<String> bad = new AtomicReference<>();
        UUID stranger = new UUID(0, 9);
        Thread t = new Thread(() -> {
            while (!end.get()) {
                if (i.allowed(Flag.BUILD, "w", 5, 5, 5, stranger, USUAL) || !i.allowed(Flag.BUILD, "w", 5, 5, 5, B, USUAL)) {
                    bad.set("hole");
                }
            }
        });
        t.start();
        for (int n = 0; n < 20000; n++) {
            assertTrue(ClaimFile.move(i, new HashMap<>(), n % 2 == 0 ? A : C, n % 2 == 0 ? C : A));
        }
        end.set(true);
        t.join();
        assertNull(bad.get());
    }
}
