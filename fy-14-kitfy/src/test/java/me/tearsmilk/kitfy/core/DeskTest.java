package me.tearsmilk.kitfy.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DeskTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final long T = 1_700_000_000_000L;
    private static final long HOUR = 3_600_000L;

    private final List<String> lines = new ArrayList<>();
    private boolean full;
    private final Desk desk = new Desk(line -> {
        if (full) {
            throw new IOException("disk full");
        }
        lines.add(line);
    });
    private int ids;

    private static Rules every(long hours) {
        return new Rules("hero", hours * HOUR, false, 0, 0);
    }

    private Claim claim(Rules r, long now) throws IOException {
        Desk.Answer a = desk.reserve(A, "Ann", "c" + ids++, r, "kit", false, now);
        assertNull(a.no);
        desk.written(a.claim, 0, "", 0);
        return a.claim;
    }

    private Delivery give(Claim c, long now, Part... parts) throws IOException {
        Delivery d = desk.delivery(A, "Ann", "kit", "hero", c.id, now);
        d.inventory.addAll(Arrays.asList(parts));
        desk.give(d, c);
        return d;
    }

    /** What a new server knows from the log alone. */
    private Desk again(YamlConfiguration snapshot, List<String> log) {
        Desk out = new Desk(l -> { });
        if (snapshot != null) {
            assertEquals(new ArrayList<String>(), out.load(snapshot));
        }
        log.forEach(l -> out.replay(l.split("\t", -1)));
        return out;
    }

    private static YamlConfiguration copy(YamlConfiguration y) throws Exception {
        YamlConfiguration out = new YamlConfiguration();
        out.loadFromString(y.saveToString());
        return out;
    }

    @Test
    public void cooldown() throws IOException {
        give(claim(every(16), T), T);
        Desk.Answer a = desk.look(A, every(16), T + HOUR);
        assertEquals(Desk.No.COOLDOWN, a.no);
        assertEquals(15 * HOUR, a.wait);
        assertNull(desk.look(A, every(16), T + 16 * HOUR).no);
        assertNull("a shorter cooldown counts at once", desk.look(A, every(1), T + HOUR).no);
        assertNull(desk.look(B, every(16), T).no);
        assertEquals("a clock that was wrong", 16 * HOUR, desk.look(A, every(16), T - 1000 * HOUR).wait);
    }

    @Test
    public void onceAndLimit() throws IOException {
        Rules once = new Rules("hero", 0, true, 0, 0);
        give(claim(once, T), T);
        assertEquals(Desk.No.ONCE, desk.look(A, once, T + 9999 * HOUR).no);
        desk.reset(A, "hero");
        assertNull(desk.look(A, once, T).no);
        Rules two = new Rules("hero", 0, false, 2, 24 * HOUR);
        give(claim(two, T), T);
        give(claim(two, T + HOUR), T + HOUR);
        Desk.Answer a = desk.look(A, two, T + 2 * HOUR);
        assertEquals(Desk.No.LIMIT, a.no);
        assertEquals(22 * HOUR, a.wait);
        give(claim(two, T + 24 * HOUR), T + 24 * HOUR);
        assertNull("a new period begins", desk.look(A, two, T + 25 * HOUR).no);
    }

    /** The log alone has to know which period a claim belonged to. */
    @Test
    public void periodsAfterACrash() throws IOException {
        Rules two = new Rules("hero", 0, false, 2, 24 * HOUR);
        give(claim(two, T), T);
        give(claim(two, T + HOUR), T + HOUR);
        give(claim(two, T + 30 * HOUR), T + 30 * HOUR);
        Desk after = again(null, lines);
        assertNull(after.look(A, two, T + 31 * HOUR).no);
        assertNotNull(after.reserve(A, "Ann", "n", two, "kit", false, T + 31 * HOUR).claim);
        assertEquals(23 * HOUR - HOUR, after.look(A, two, T + 32 * HOUR).wait);
    }

    @Test
    public void theFirstJoinIsDueUntilItIsDone() throws Exception {
        desk.firstDue(A);
        assertTrue(again(null, lines).due(A));
        assertTrue(again(copy(desk.snapshot(() -> "x")), new ArrayList<>()).due(A));
        desk.firstDone(A);
        assertFalse(again(null, lines).due(A));
        desk.firstDue(A);
        assertFalse("not a second time", desk.due(A));
    }

    @Test
    public void twoClicksAtOnce() {
        assertNotNull(desk.reserve(A, "Ann", "x", every(16), "kit", false, T).claim);
        assertEquals(Desk.No.COOLDOWN, desk.reserve(A, "Ann", "y", every(16), "kit", false, T).no);
    }

    @Test
    public void cancelledIsAsBefore() throws IOException {
        give(claim(every(1), T), T);
        Claim c = claim(every(1), T + 2 * HOUR);
        desk.cancel(c);
        desk.cancel(c);
        assertEquals(T, desk.claimed(A, "hero"));
        assertEquals(1, lines.stream().filter(l -> l.startsWith("X")).count());
        assertEquals(T, again(null, lines).claimed(A, "hero"));
    }

    @Test
    public void cancelDoesNotTouchALaterOne() throws IOException {
        Claim first = claim(every(0), T);
        give(claim(every(0), T + 5), T + 5);
        desk.cancel(first);
        assertEquals(T + 5, desk.claimed(A, "hero"));
    }

    @Test
    public void theDiskIsFull() throws IOException {
        Claim c = claim(every(16), T);
        full = true;
        try {
            give(c, T, Part.item("h", 0, 1));
            fail();
        } catch (IOException e) {
            desk.cancel(c);
        }
        assertNull(desk.look(A, every(16), T).no);
        assertTrue(desk.fresh().isEmpty());
        assertNotNull("nothing is open any more", desk.snapshot(() -> "x"));
    }

    @Test
    public void theBoxGivesEveryPieceOnce() throws IOException {
        Delivery d = desk.delivery(A, "Ann", "admin", "hero", "g1", T);
        d.box.add(Part.item("h", 0, 64));
        d.box.add(Part.bundle("hero|id|||sig"));
        desk.give(d, null);
        assertEquals(65, desk.waiting(A));
        Delivery out = desk.delivery(A, "Ann", "box", "", "g2", T);
        assertTrue("later than the one before", out.time > d.time);
        out.inventory.add(Part.item("h", 0, 40));
        desk.give(out, null);
        assertEquals(25, desk.waiting(A));
        assertEquals(25, again(null, lines).waiting(A));
        assertEquals(desk.box(A).toString(), again(null, lines).box(A).toString());
    }

    @Test
    public void aBundleOpensOnce() throws IOException {
        assertTrue(desk.use("id1"));
        assertFalse(desk.use("id1"));
        desk.unuse("id1");
        assertTrue(desk.use("id1"));
        assertTrue("only a line of the log makes it last", desk.usedFresh().isEmpty());
        assertFalse(again(null, lines).used("id1"));
        desk.give(desk.delivery(A, "Ann", "bundle", "id1", "g", T), null);
        assertEquals(Arrays.asList("id1"), desk.usedFresh());
        assertTrue(again(null, lines).used("id1"));
        assertEquals("for the file as well", Arrays.asList("id1"), again(null, lines).usedFresh());
    }

    @Test
    public void killedBetweenMoneyAndItems() throws IOException {
        Desk.Answer a = desk.reserve(A, "Ann", "c1", every(16), "kit", false, T);
        desk.written(a.claim, 50, "vault", 200);
        Desk after = again(null, lines);
        assertEquals(1, after.unsure().size());
        assertEquals(50, after.unsure().get(0).price, 0);
        assertEquals(200, after.unsure().get(0).before, 0);
        assertEquals(Desk.No.COOLDOWN, after.look(A, every(16), T).no);
        after.dropped(after.unsure().get(0));
        assertNull(after.look(A, every(16), T).no);
        give(a.claim, T);
        assertTrue(again(null, lines).unsure().isEmpty());
    }

    /** Two starts after the crash: the payment is still open in the snapshot. */
    @Test
    public void anOpenPaymentInTheSnapshot() throws Exception {
        give(claim(every(0), T - 5), T - 5);
        desk.written(desk.reserve(A, "Ann", "c9", every(0), "kit", false, T).claim, 50, "", 200);
        Desk after = again(copy(again(null, lines).snapshot(() -> "x")), new ArrayList<>());
        assertEquals(1, after.unsure().size());
        assertEquals(200, after.unsure().get(0).before, 0);
        after.dropped(after.unsure().get(0));
        assertEquals("the claim before it counts again", T - 5, after.claimed(A, "hero"));
    }

    @Test
    public void snapshotAndLogMeet() throws Exception {
        Claim open = claim(every(16), T);
        assertNull("not while a claim is open", desk.snapshot(() -> "x"));
        Delivery d = desk.delivery(A, "Ann", "kit", "hero", open.id, T);
        d.box.add(Part.item("h", 3, 5));
        d.commands = "hero";
        desk.give(d, open);
        desk.firstDone(A);
        YamlConfiguration y = copy(desk.snapshot(() -> "2026-01-01 77"));
        assertEquals("2026-01-01 77", y.getString("log"));
        int from = lines.size();
        desk.ran(open.id);
        desk.move(A, B);
        Desk after = again(y, lines.subList(from, lines.size()));
        assertEquals(desk.describe(B, T), after.describe(B, T));
        assertEquals(5, after.waiting(B));
        assertTrue(after.describe(B, T).contains("first=true"));
        assertEquals(0, after.waiting(A));
        assertTrue(after.same(B, A));
        assertFalse(after.same(A, B));
        assertTrue(after.lostCommands().isEmpty());
        assertEquals(1, again(y, new ArrayList<>()).lostCommands().size());
    }

    @Test
    public void whatACrashMayHaveTaken() throws IOException {
        give(claim(every(0), T), T, Part.item("h", 0, 1));
        give(claim(every(0), T + 1), T + 1, Part.item("h", 1, 1));
        Desk after = new Desk(l -> { });
        lines.forEach(l -> after.doubt(l.split("\t", -1)));
        assertEquals(2, after.doubtful(A).size());
        Delivery again = desk.delivery(A, "Ann", "again", "", "g9", T + 2);
        again.inventory.add(Part.item("h", 1, 1));
        after.doubt(again.line().split("\t", -1));
        assertEquals("it stands for the others", 1, after.doubtful(A).size());
        after.doubt(new String[] {"L", A.toString()});
        assertTrue(after.doubtful(A).isEmpty());
    }

    @Test
    public void importedOnlyWhenNewer() {
        assertTrue(desk.imported(A, "hero", T));
        assertFalse(desk.imported(A, "hero", T - 5));
        assertEquals(T, again(null, lines).claimed(A, "hero"));
    }

    @Test
    public void damagedLinesOfTheSnapshotAreNamed() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("players." + A, "Ann\tnonsense");
        y.set("players." + B, "Bob\t5\t1\thero=7\t\t");
        assertEquals(Arrays.asList("players: " + A), desk.load(y));
        assertEquals(7, desk.claimed(B, "hero"));
    }
}
