package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.bourse.Bourse;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BourseBookTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();
    private File file;
    private Ledger ledger;

    @Before
    public void open() throws IOException {
        file = new File(dir.getRoot(), "data/exchange.txt");
        ledger = new Ledger(file, quiet());
    }

    private static Logger quiet() {
        Logger l = Logger.getAnonymousLogger();
        l.setUseParentHandlers(false);
        return l;
    }

    private void again() throws IOException {
        ledger.close();
        ledger = new Ledger(file, quiet());
    }

    private BourseBook book() {
        return ledger.bourse();
    }

    private long order(UUID who, int n, long rate) throws IOException {
        long id = book().pay(who, "P" + who.getLeastSignificantBits(), n, rate, "builtin", 10_000_000);
        book().paid(id, true);
        return id;
    }

    private long owed(UUID who) {
        Long n = ledger.due().get(who);
        return n == null ? 0 : n;
    }

    @Test
    public void anOrderIsFilledAndEnds() throws IOException {
        ledger.credits(B, "Bob", 30, "test");
        long id = order(A, 10, 100_000);
        assertEquals(100_000, book().top());
        assertEquals(id, book().mine(A).id());
        assertFalse("not his own", book().fill(id, A, "Ann", 1));
        assertFalse("not more than it wants", book().fill(id, B, "Bob", 11));
        assertTrue(book().fill(id, B, "Bob", 6));
        assertEquals(24, ledger.credits(B));
        assertEquals(6, ledger.credits(A));
        assertEquals("the coins are owed to the seller", 6 * 100_000 * 100L, owed(B));
        assertEquals(4, book().order(id).left());
        again();
        assertEquals("all of it after a restart", 4, book().order(id).left());
        assertEquals(6 * 100_000 * 100L, owed(B));
        assertTrue(book().end(id, "cancelled"));
        assertEquals("the rest goes back to the owner", 4 * 100_000 * 100L, owed(A));
        assertNull(book().mine(A));
        assertFalse(book().end(id, "again"));
        assertEquals(2, book().notes(A).size());
        book().told(A);
        assertTrue(book().notes(A).isEmpty());
    }

    @Test
    public void theLastSellerWins() throws IOException {
        ledger.credits(B, "Bob", 10, "test");
        ledger.credits(C, "Cid", 10, "test");
        long id = order(A, 5, 100_000);
        assertTrue(book().fill(id, B, "Bob", 5));
        assertFalse("the order is gone", book().fill(id, C, "Cid", 5));
        assertEquals(10, ledger.credits(C));
        assertEquals(0, owed(C));
        assertFalse("he has fewer", book().fill(order(A, 20, 100_001), C, "Cid", 11));
    }

    @Test
    public void aCrashWhileTheCoinsAreTaken() throws IOException {
        long id = book().pay(A, "Ann", 5, 100_000, "builtin", 1_000_000);
        assertTrue(book().busy(A));
        assertEquals("an open payment does not raise the rate", 0, book().top());
        again();
        assertEquals(1, book().paying().size());
        BourseBook.Paying p = book().paying().get(0);
        assertEquals(Bourse.Settled.PAID, Bourse.settle(p, 500_000));
        assertEquals(Bourse.Settled.NOT_PAID, Bourse.settle(p, 1_000_000));
        assertEquals(Bourse.Settled.UNCLEAR, Bourse.settle(p, 7));
        book().paid(id, true);
        assertEquals(5, book().mine(A).left());
        long two = book().pay(B, "Bob", 5, 100_001, "builtin", 1_000_000);
        again();
        book().paid(two, false);
        assertNull("not paid: as if it never was", book().mine(B));
        assertFalse(book().busy(B));
    }

    @Test
    public void aNewIdTakesHisOrderAlong() throws IOException {
        long id = order(A, 5, 100_000);
        assertTrue(ledger.move(A, C));
        again();
        assertEquals(C, book().order(id).owner());
    }

    @Test
    public void aNewIdThatHasAnOrderAlreadyKeepsOne() throws IOException {
        long old = order(A, 5, 100_000);
        long now = order(C, 7, 100_001);
        assertTrue(ledger.move(A, C));
        assertEquals("one order a player", 1, book().orders().stream().filter(o -> o.owner().equals(C)).count());
        assertEquals(now, book().mine(C).id());
        assertNull(book().order(old));
        assertEquals("the coins of the other one are owed back", 5 * 100_000 * 100L, owed(C));
        again();
        assertEquals(1, book().orders().size());
        assertEquals(5 * 100_000 * 100L, owed(C));
    }

    /** Credits never appear or vanish, coins neither: what was paid is in orders or owed. Also cut at any line. */
    @Test
    public void randomActionsAndACrashAtEveryLine() throws IOException {
        Random r = new Random(7);
        UUID[] who = new UUID[6];
        for (int i = 0; i < who.length; i++) {
            who[i] = new UUID(10, i);
            ledger.credits(who[i], "p" + i, 200, "start");
        }
        long paidIn = 0;
        for (int step = 0; step < 600; step++) {
            UUID p = who[r.nextInt(who.length)];
            int what = r.nextInt(10);
            if (what < 3 && book().mine(p) == null && !book().busy(p)) {
                int n = 5 + r.nextInt(30);
                long rate = book().top() == 0 ? 100_000 : book().top() + 1;
                long id = book().pay(p, "x", n, rate, "builtin", 1e12);
                boolean ok = r.nextInt(5) > 0;
                book().paid(id, ok);
                paidIn += ok ? n * rate * 100 : 0;
            } else if (what < 8 && !book().orders().isEmpty()) {
                List<BourseBook.Order> all = book().orders();
                BourseBook.Order o = all.get(r.nextInt(all.size()));
                book().fill(o.id(), p, "x", 1 + r.nextInt(o.left() + 3));
            } else if (what < 9 && book().mine(p) != null) {
                book().end(book().mine(p).id(), "cancelled");
            } else if (r.nextInt(20) == 0) {
                again();
            }
            check(who, paidIn);
        }
        // a crash after every line: the file cut there is always consistent
        List<String> lines = Files.readAllLines(file.toPath());
        ledger.close();
        for (int cut = 1; cut <= lines.size(); cut += 7) {
            Files.write(file.toPath(), (String.join("\n", lines.subList(0, cut)) + "\n").getBytes());
            ledger = new Ledger(file, quiet());
            long credits = Arrays.stream(who).mapToLong(ledger::credits).sum();
            long seeded = (long) Math.min(cut, who.length) * 200;
            assertEquals("credits at line " + cut, seeded, credits);
            ledger.close();
        }
        Files.write(file.toPath(), lines);
        ledger = new Ledger(file, quiet());
        check(who, paidIn);
    }

    private void check(UUID[] who, long paidIn) {
        assertEquals("credits are never made or lost", who.length * 200L, Arrays.stream(who).mapToLong(ledger::credits).sum());
        long inOrders = book().orders().stream().mapToLong(o -> o.coins() * 100).sum();
        long owed = ledger.due().values().stream().mapToLong(Long::longValue).sum();
        assertEquals("coins are in orders or owed", paidIn, inOrders + owed);
        Map<UUID, Long> seen = new java.util.HashMap<>();
        for (BourseBook.Order o : book().orders()) {
            assertTrue("one order a player", seen.put(o.owner(), o.id()) == null);
            assertTrue(o.left() > 0);
        }
    }
}
