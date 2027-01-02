package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The file, with a bank, with the orders of older versions, and with players whose inventory is saved at another time. */
public class LedgerTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);

    /** The server dies here. */
    private static final class Dead extends RuntimeException {}

    private static final class Money implements Bank {
        final Map<UUID, Double> all = new HashMap<>();
        /** 1 = before the next change, 2 = right after it, 3 = it says no. */
        int die;
        boolean whole;

        @Override
        public String id() {
            return "test";
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public double balance(UUID p) {
            return all.getOrDefault(p, 0D);
        }

        private boolean change(UUID p, double sum) {
            int how = die;
            die = 0;
            if (how == 1) {
                throw new Dead();
            }
            if (how == 3 || balance(p) + sum < 0) {
                return false;
            }
            all.merge(p, sum, Double::sum);
            if (how == 2) {
                throw new Dead();
            }
            return true;
        }

        @Override
        public boolean take(UUID p, double sum) {
            return change(p, -sum);
        }

        @Override
        public boolean give(UUID p, double sum) {
            return change(p, sum);
        }

        @Override
        public boolean whole() {
            return whole;
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final Money money = new Money();
    private File file;
    private Ledger ledger;
    private Trades trades;
    /** Numbers of the lines that an older version wrote. */
    private long number;

    @Before
    public void start() throws IOException {
        file = new File(tmp.getRoot(), "data/exchange.txt");
        open();
    }

    private void open() throws IOException {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        ledger = new Ledger(file, quiet);
        trades = new Trades(ledger, id -> money, quiet);
    }

    private void again() throws IOException {
        ledger.close();
        open();
    }

    private String orders() {
        StringBuilder b = new StringBuilder();
        ledger.orders().forEach(o -> b.append(ledger.name(o.buyer())).append(o.left()).append('x').append(o.unit() / 100).append(' '));
        return b.toString().trim();
    }

    /** What an older version has written: nothing in this one can do that any more. */
    private void old(Object... fields) throws IOException {
        ledger.close();
        StringBuilder b = new StringBuilder().append(System.currentTimeMillis());
        for (Object f : fields) {
            b.append('\t').append(f);
        }
        Files.writeString(file.toPath(), b.append("\t.\n"), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        open();
    }

    /** The money for it is taken already. */
    private long order(UUID who, String name, int n, int price) throws IOException {
        long id = ++number;
        old("HOLD", id, who, name, n, price * 100L, n * price * 100L, "test", 1e6);
        old("ORDER", id);
        return id;
    }

    /** @param prev the number the seller carried */
    private long sold(UUID who, String name, int n, long prev, long order) throws IOException {
        long id = ++number;
        old("SOLD", id, who, name, n, prev, order);
        return id;
    }

    @Test
    public void ordersEndAndTheMoneyGoesBackOnce() throws IOException {
        long one = order(A, "Ann", 10, 200);
        order(A, "Ann", 1, 50);
        order(B, "Bob", 5, 300);
        sold(C, "Cat", 4, 0, one);
        assertEquals("Ann6x200 Ann1x50 Bob5x300", orders());
        assertEquals("nobody has got anything yet", 0, money.balance(A), 0);
        trades.closeOrders();
        trades.closeOrders();
        assertEquals("", orders());
        again();
        for (int i = 0; i < 3; i++) {
            trades.closeOrders();
            trades.payAll();
            again();
        }
        assertEquals("6 for 200 and 1 for 50", 1250, money.balance(A), 0);
        assertEquals(1500, money.balance(B), 0);
        assertEquals("the seller too", 800, money.balance(C), 0);
        assertEquals("what was bought still waits for him", 4, ledger.box(A));
        assertEquals(4, ledger.stats(A).newBought());
        assertEquals("{}", ledger.due().toString());
    }

    /** Wherever the server dies while the money goes back: everybody gets it exactly once. */
    @Test
    public void deathWhileTheMoneyGoesBack() throws IOException {
        for (int how = 1; how <= 2; how++) {
            money.all.clear();
            order(A, "Ann", 3, 250);
            order(B, "Bob", 2, 100);
            trades.closeOrders();
            open(); // it died before anything was paid
            dies(how, () -> trades.payAll());
            assertEquals(1, ledger.paying().size());
            trades.closeOrders();
            trades.payAll();
            trades.payAll();
            assertEquals("way " + how, 750, money.balance(A), 0);
            assertEquals("way " + how, 200, money.balance(B), 0);
            assertEquals("{}", ledger.due().toString());
        }
    }

    /** The older version has died while somebody was paying for a new order. */
    @Test
    public void anOrderThatWasNotFinished() throws IOException {
        money.all.put(A, 1000D);
        old("HOLD", 1, A, "Ann", 3, 25000, 75000, "test", 1000.0);
        assertEquals(1, ledger.holding().size());
        trades.closeOrders();
        trades.payAll();
        assertEquals("he had not paid", 1000, money.balance(A), 0);
        money.all.put(A, 250D);
        old("HOLD", 2, A, "Ann", 3, 25000, 75000, "test", 1000.0);
        trades.closeOrders();
        trades.payAll();
        trades.payAll();
        assertEquals("he had, and gets it back", 1000, money.balance(A), 0);
        assertEquals("", orders());
    }

    @Test
    public void theBankSaysNoOrIsNotThere() throws IOException {
        order(A, "Ann", 4, 250);
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        Trades poor = new Trades(ledger, id -> null, quiet);
        poor.closeOrders();
        poor.payAll();
        assertEquals("no economy: it stays owed", 100000L, (long) ledger.due().get(A));
        money.die = 3;
        trades.payAll();
        assertEquals("refused: still owed", 100000L, (long) ledger.due().get(A));
        long lines = file.length();
        trades.payAll();
        assertEquals("not again at once", lines, file.length());
        again();
        trades.payAll();
        assertEquals(1000, money.balance(A), 0);
        money.whole = true;
        old("=DUE", B, 150);
        trades.payAll();
        assertEquals("only whole coins", 1, money.balance(B), 0);
        assertEquals("{" + B + "=50}", ledger.due().toString());
    }

    private void dies(int how, Runnable what) throws IOException {
        money.die = how;
        try {
            what.run();
            throw new AssertionError("alive");
        } catch (Dead e) {
            open();
        }
    }

    /** A player whose file is written now and then, against the journal that is always right. */
    @Test
    public void inventoriesThatAreOlderThanTheJournal() throws IOException {
        Random random = new Random(11);
        int older = 0;
        for (int round = 0; round < 400; round++) {
            int live = 100;
            long number = 0;
            int saved = 100;
            long savedNumber = 0;
            int given = 0;
            UUID p = new UUID(9, round);
            for (int i = 0; i < 6; i++) {
                int what = random.nextInt(4);
                if (what == 0 && live >= 10) {
                    number = ledger.hold(p, "P", 10, number, "x");
                    ledger.release(number, true);
                    live -= 10;
                    given -= 10;
                } else if (what == 1 && live >= 5) {
                    number = ledger.hand(false, p, "P", 5, number, "x");
                    live -= 5;
                    given -= 5;
                } else if (what == 2) {
                    number = ledger.hand(true, p, "P", 7, number, "x");
                    live += 7;
                    given += 7;
                } else {
                    ledger.box(p, "P", 4, "x");
                    int n = Math.min(3, ledger.box(p));
                    number = ledger.out(p, n, number);
                    live += n;
                }
                if (i < 4 || random.nextBoolean()) { // the server may die before the last ones are saved
                    saved = live;
                    savedNumber = number;
                }
            }
            long before = live + ledger.box(p) - given;
            assertTrue(before >= 100);
            again();
            older += saved == live ? 0 : 1;
            live = saved; // he comes back with what was saved
            number = savedNumber;
            for (Ledger.Op op : ledger.open(p, number)) {
                if (op.delta() > 0) {
                    ledger.back(p, op);
                } else {
                    live += op.delta();
                    number = op.seq();
                }
            }
            assertEquals("round " + round, before, live + ledger.box(p) - given);
            assertEquals("asked again nothing is left", 0, ledger.open(p, number).size());
        }
        assertTrue("it has happened often: " + older, older > 100);
        assertEquals("somebody has deleted his file or taken an old one", 0, ledger.open(new UUID(9, 1), 987654321).size());
    }

    @Test
    public void aPurchaseInTwoSteps() throws IOException {
        long one = ledger.hold(A, "Ann", 5, 0, "x");
        long two = ledger.hold(A, "Ann", 6, one, "x");
        long three = ledger.hold(A, "Ann", 7, two, "x");
        assertTrue(ledger.release(one, true));
        assertFalse("not twice", ledger.release(one, true));
        assertFalse("nor back afterwards", ledger.release(one, false));
        assertTrue(ledger.release(two, false));
        assertFalse(ledger.release(two, true));
        assertEquals("only the second came back", 6, ledger.box(A));
        assertTrue(ledger.spent(one) && !ledger.spent(two) && !ledger.spent(three));
        again(); // it died before the third was confirmed
        assertEquals("[" + three + "]", ledger.releaseAll().stream().map(Ledger.Held::id).toList().toString());
        assertEquals("[]", ledger.releaseAll().toString());
        assertEquals(13, ledger.box(A));
        assertFalse(ledger.release(three, true));
        again();
        assertTrue("known also after a crash", ledger.spent(one) && !ledger.spent(two) && !ledger.spent(three));
        assertEquals("[]", ledger.releaseAll().toString());
        assertEquals(13, ledger.box(A));
        assertEquals("his file may not know that they were taken", 3, ledger.open(A, 0).size());
        ledger.hold(A, "Ann", 1, three, "x");
        ledger.move(A, C);
        ledger.releaseAll();
        assertEquals("he has a new id meanwhile", 14, ledger.box(C));
    }

    @Test
    public void damage() throws IOException {
        order(A, "Ann", 5, 2);
        ledger.box(B, "Bob\tby\n", 3, "why");
        ledger.close();
        String good = Files.readString(file.toPath());
        String t = "" + System.currentTimeMillis();
        Files.writeString(file.toPath(), good + t + "\tBOX\t" + B + "\tBob\t9");
        open();
        assertEquals("half a line has not happened", 3, ledger.box(B));
        assertEquals(good, Files.readString(file.toPath()));
        ledger.close();
        Files.writeString(file.toPath(), good + "nonsense\n" + t + "\tBOX\t" + B + "\tBob\t-9\twhy\t.\n" + t + "\tOUT\t9\t" + B + "\t50\t0\t.\n" + t + "\tCANCEL\t77\t.\n"
                + t + "\tSOLD\t9\t" + C + "\tCat\t6\t0\t1\t.\n" + t + "\tORDER\t1\t.\n");
        open();
        assertEquals(3, ledger.box(B));
        assertEquals("Ann5x2", orders());
        assertEquals("{}", ledger.due().toString());
        assertTrue(new File(file.getPath() + ".broken").exists());
        ledger.close();
        Files.writeString(file.toPath(), good.substring(0, good.length() - 1));
        open();
        assertEquals("only the line break was missing", 3, ledger.box(B));
        ledger.box(B, "Bob", 1, "x");
        again();
        assertEquals(4, ledger.box(B));
    }

    @Test
    public void aClosedFileChangesNothing() throws IOException {
        order(A, "Ann", 5, 250);
        ledger.close();
        trades.closeOrders();
        assertEquals("Ann5x250", orders());
        assertEquals("{}", ledger.due().toString());
        open();
        trades.closeOrders();
        ledger.close();
        trades.payAll();
        assertEquals("nothing is paid that is not written down", 0, money.balance(A), 0);
    }

    @Test
    public void theStoreOfAnAuction() throws IOException {
        long one = ledger.hold(A, "Ann", 10, 0, "auction: lot 1");
        assertFalse("a store needs a name", ledger.store(one, "Auction House"));
        assertTrue(ledger.store(one, "auction"));
        assertFalse("a hold ends once", ledger.store(one, "auction"));
        assertFalse(ledger.release(one, false));
        assertTrue("for the other plugin after a crash: it was confirmed", ledger.spent(one));
        assertEquals(10, ledger.stored("auction"));
        assertEquals(0, ledger.stored("other"));
        assertFalse("never more than lies there", ledger.deliver("lot-1:buyer", B, "Bob", 11, "auction", "x"));
        assertFalse("not from another store", ledger.deliver("lot-1:buyer", B, "Bob", 1, "other", "x"));
        assertFalse("a key without spaces", ledger.deliver("lot 1", B, "Bob", 1, "auction", "x"));
        assertTrue(ledger.deliver("lot-1:buyer", B, "Bob", 7, "auction", "bought"));
        assertTrue("the same key again: true, and nothing more", ledger.deliver("lot-1:buyer", B, "Bob", 7, "auction", "bought"));
        assertEquals(7, ledger.box(B));
        assertEquals(3, ledger.stored("auction"));
        long two = ledger.hold(A, "Ann", 2, one, "auction: lot 2");
        again();
        assertEquals("written before it counted", 3, ledger.stored("auction"));
        assertTrue(ledger.delivered("lot-1:buyer"));
        assertTrue(ledger.deliver("lot-1:buyer", B, "Bob", 7, "auction", "bought"));
        assertEquals(7, ledger.box(B));
        assertEquals("the open hold goes back at the start, the store keeps its own", 1, ledger.releaseAll().size());
        assertFalse(ledger.spent(two));
        assertEquals(2, ledger.box(A));
        assertTrue(ledger.deliver("lot-3:seller", A, "Ann", 3, "auction", "expired"));
        assertEquals(0, ledger.stored("auction"));
        assertEquals(5, ledger.box(A));
        assertFalse("empty now", ledger.deliver("lot-4:seller", A, "Ann", 1, "auction", "x"));
    }

    @Test
    public void unclaimedOnesAreDiscarded() throws IOException {
        assertTrue(ledger.store(ledger.hold(A, "Ann", 5, 0, "lot"), "auction"));
        assertFalse("never more than lies there", ledger.discard("lot-5:gone", 6, "auction", "3 h"));
        assertFalse("a key without spaces", ledger.discard("lot 5", 1, "auction", "3 h"));
        assertTrue(ledger.discard("lot-5:gone", 4, "auction", "3 h unclaimed"));
        assertTrue("the same key again: true, nothing more", ledger.discard("lot-5:gone", 4, "auction", "3 h unclaimed"));
        assertEquals(1, ledger.stored("auction"));
        assertTrue("one list of keys with deliveries", ledger.delivered("lot-5:gone"));
        assertTrue(ledger.deliver("lot-5:gone", B, "Bob", 1, "auction", "x"));
        assertEquals("a used key gives nothing", 0, ledger.box(B));
        again();
        assertEquals("written before it counted", 1, ledger.stored("auction"));
        assertTrue(ledger.discard("lot-5:gone", 4, "auction", "again"));
        assertEquals(1, ledger.stored("auction"));
        assertEquals("nobody got them", 0, ledger.box(A) + ledger.box(B));
    }

    @Test
    public void credits() throws IOException {
        assertEquals(0, ledger.credits(A));
        assertEquals(5, ledger.credits(A, "Ann", 5, "test"));
        assertEquals(12, ledger.credits(A, "Ann", 7, "test"));
        assertEquals("never below 0, nothing changes", -1, ledger.credits(A, "Ann", -13, "test"));
        assertEquals(2, ledger.credits(A, "Ann", -10, "test"));
        assertEquals(-1, ledger.credits(B, "Bob", -1, "test"));
        again();
        assertEquals("written before it counted: all of it is there after a restart", 2, ledger.credits(A));
        assertEquals("Ann", ledger.name(A));
        ledger.close();
        java.nio.file.Files.writeString(file.toPath(), "1\tCREDITS\t" + A + "\tAnn\t2\t50\tcut off", java.nio.file.StandardOpenOption.APPEND);
        again();
        assertEquals("a line the server did not finish never was", 2, ledger.credits(A));
        assertEquals(3, ledger.credits(A, "Ann", 1, "after"));
        assertTrue(ledger.move(A, C));
        again();
        assertEquals(0, ledger.credits(A));
        assertEquals("they go with the new id", 3, ledger.credits(C));
    }

    @Test
    public void aNewId() throws IOException {
        long id = order(A, "Ann", 5, 9);
        ledger.box(A, "Ann", 2, "x");
        ledger.box(C, "Ann", 3, "x");
        ledger.money(A, 500);
        ledger.found(A, "Ann", 4, "x");
        sold(A, "Ann", 1, 0, order(B, "Bob", 1, 1));
        assertTrue(ledger.move(A, C));
        assertFalse(ledger.move(A, C));
        again();
        assertEquals("[" + id + "]", ledger.orders().stream().filter(o -> o.buyer().equals(C)).map(Ledger.Order::id).toList().toString());
        assertEquals(5, ledger.box(C));
        assertEquals(500, ledger.money(C));
        assertEquals(4, ledger.stats(C).found());
        assertEquals("what he is owed", "{" + C + "=100}", ledger.due().toString());
        assertEquals("his inventory goes with him", 1, ledger.open(C, 0).size());
    }

    @Test
    public void aLongFileBecomesShort() throws IOException {
        long carried = sold(B, "Bob", 2, 0, order(A, "Ann", 50, 1));
        old("=SALE", 5, 2, 100);
        for (int i = 0; i < 10_100; i++) {
            ledger.box(B, "Bob", 2, "x");
            carried = ledger.out(B, 2, carried);
        }
        long paid = ledger.hold(B, "Bob", 1, carried, "x");
        ledger.release(paid, true);
        carried = paid;
        ledger.found(A, "Ann", 3, "x");
        long auction = ledger.hold(A, "Ann", 5, 0, "auction");
        assertTrue(ledger.store(auction, "auction"));
        assertTrue(ledger.deliver("lot-1", C, "Cid", 1, "auction", "x"));
        int before = Files.readAllLines(file.toPath()).size();
        again();
        int after = Files.readAllLines(file.toPath()).size();
        assertTrue(before + " " + after, before > 20_000 && after < 30);
        assertEquals("Ann48x1", orders());
        assertEquals(2, ledger.box(A));
        assertEquals(1, ledger.box(C));
        assertEquals(200L, (long) ledger.due().get(B));
        assertEquals(3, ledger.stats(A).found());
        assertEquals(0, ledger.open(B, carried).size());
        assertTrue(ledger.spent(paid));
        assertEquals("the store survives a short file", 4, ledger.stored("auction"));
        assertTrue(ledger.delivered("lot-1"));
        assertTrue("numbers go on", ledger.hand(true, B, "Bob", 1, 0, "x") > carried);
        trades.closeOrders();
        again();
        trades.payAll();
        assertEquals(48, money.balance(A), 0);
    }
}
