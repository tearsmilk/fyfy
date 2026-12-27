package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The orders and their file, with a bank and with players whose inventory is saved at another time. */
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

    /** He has enough money for it. */
    private long order(UUID who, String name, int n, int price) {
        money.all.merge(who, (double) n * price, Double::sum);
        assertEquals(Trades.No.NONE, trades.order(who, name, n, price * 100L));
        return ledger.orders().stream().mapToLong(Ledger.Order::id).max().orElse(0);
    }

    @Test
    public void whoPaysMostFirst() throws IOException {
        long cheap = order(A, "Ann", 10, 200);
        long dear = order(B, "Bob", 5, 300);
        order(A, "Ann", 7, 200);
        assertEquals("Bob5x300 Ann10x200 Ann7x200", orders());
        assertEquals("all of it is held", 0, money.balance(A), 0);
        assertTrue(ledger.sell(C, "Cat", 2, dear, 0) > 0);
        assertTrue("a part", ledger.sell(C, "Cat", 3, cheap, 1) > 0);
        assertEquals("Bob3x300 Ann7x200 Ann7x200", orders());
        assertEquals("not more than he wants", 0, ledger.sell(C, "Cat", 4, dear, 2));
        assertEquals("not to himself", 0, ledger.sell(B, "Bob", 1, dear, 0));
        assertEquals("no such order", 0, ledger.sell(C, "Cat", 1, 99, 0));
        assertEquals(0, ledger.sell(C, "Cat", 0, dear, 0));
        assertEquals(2, ledger.box(B));
        assertEquals(3, ledger.box(A));
        again();
        assertEquals("Bob3x300 Ann7x200 Ann7x200", orders());
        trades.payAll();
        trades.payAll();
        assertEquals("2 for 300 and 3 for 200", 1200, money.balance(C), 0);
        assertEquals(5, ledger.stats(C).sold());
        assertEquals(120000, ledger.stats(C).earned());
        assertEquals(2, ledger.stats(B).bought());
        assertEquals(60000, ledger.stats(B).spent());
        assertEquals(2, ledger.stats(B).newBought());
        ledger.told(B);
        assertEquals(0, ledger.stats(B).newBought());
        ledger.sell(C, "Cat", 3, dear, 2);
        assertEquals("Ann7x200 Ann7x200", orders());
        again();
        assertEquals("{" + C + "=90000}", ledger.due().toString());
    }

    @Test
    public void heGetsTheRestBack() throws IOException {
        long id = order(A, "Ann", 10, 200);
        assertFalse("somebody else", ledger.cancel(id, B));
        ledger.sell(C, "Cat", 4, id, 0);
        assertTrue(ledger.cancel(id, A));
        assertFalse("twice", ledger.cancel(id, A));
        assertEquals("", orders());
        again();
        trades.payAll();
        trades.payAll();
        assertEquals(1200, money.balance(A), 0);
        assertEquals(800, money.balance(C), 0);
        assertEquals("the four are his", 4, ledger.box(A));
    }

    @Test
    public void nobodyWasInterested() throws IOException {
        order(A, "Ann", 5, 250);
        long now = System.currentTimeMillis();
        assertEquals("[]", ledger.expire(now - 1000).toString());
        assertEquals(List.of(A), ledger.expire(now + 1000));
        assertEquals("[]", ledger.expire(now + 1000).toString());
        again();
        trades.payAll();
        assertEquals("", orders());
        assertEquals(1250, money.balance(A), 0);
    }

    @Test
    public void whatItHasCost() throws IOException {
        long now = System.currentTimeMillis();
        assertEquals(0, ledger.average(now));
        ledger.sell(C, "Cat", 5, order(A, "Ann", 5, 100), 0);
        ledger.sell(C, "Cat", 3, order(A, "Ann", 5, 400), 1);
        again();
        now = System.currentTimeMillis();
        assertEquals("5 for 100 and 3 for 400", 21250, ledger.average(now));
        assertEquals(8, ledger.soldToday(now));
        assertEquals(40000, ledger.lastSales(1).get(0).unit());
        assertEquals(2, ledger.lastSales(5).size());
        assertEquals("tomorrow", 0, ledger.average(now + 86_400_001L));
        assertEquals(2, ledger.lastSales(5).size());
    }

    /** Wherever the server dies while money moves: it is either moved and written down, or neither. */
    @Test
    public void deathWhilePaying() throws IOException {
        money.all.put(A, 1000D);
        dies(1, () -> trades.order(A, "Ann", 4, 25000));
        assertEquals(1, ledger.holding().size());
        assertTrue(trades.recover());
        assertEquals("not paid", "", orders());
        assertEquals(1000, money.balance(A), 0);
        dies(2, () -> trades.order(A, "Ann", 3, 25000));
        assertTrue(trades.recover());
        assertEquals("paid", "Ann3x250", orders());
        assertEquals(250, money.balance(A), 0);
        assertTrue(trades.recover());
        again();
        assertEquals("once", "Ann3x250", orders());

        ledger.sell(C, "Cat", 3, ledger.orders().get(0).id(), 0);
        dies(1, () -> trades.payAll());
        assertEquals(0, money.balance(C), 0);
        dies(2, () -> trades.payAll());
        trades.payAll();
        trades.payAll();
        assertEquals("the seller got it exactly once", 750, money.balance(C), 0);
        assertEquals("{}", ledger.due().toString());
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

    @Test
    public void theBankSaysNo() throws IOException {
        money.all.put(A, 999D);
        assertEquals(Trades.No.MONEY, trades.order(A, "Ann", 4, 25000));
        money.all.put(A, 1000D);
        money.die = 3;
        assertEquals(Trades.No.MONEY, trades.order(A, "Ann", 4, 25000));
        assertEquals("", orders());
        assertEquals(0, ledger.holding().size());
        assertEquals(1000, money.balance(A), 0);
        assertEquals(Trades.No.NONE, trades.order(A, "Ann", 4, 25000));
        ledger.sell(C, "Cat", 4, ledger.orders().get(0).id(), 0);
        money.die = 3;
        trades.payAll();
        assertEquals("still owed", 100000L, (long) ledger.due().get(C));
    }

    @Test
    public void hugeSumsAndNonsense() {
        money.all.put(A, 1e17);
        assertEquals(Trades.No.FAILED, trades.order(A, "Ann", 0, 100));
        assertEquals(Trades.No.FAILED, trades.order(A, "Ann", -5, 100));
        assertEquals(Trades.No.FAILED, trades.order(A, "Ann", 2304, 1_000_000_000_000_00L));
        assertEquals("", orders());
        assertEquals(1e17, money.balance(A), 0);
        money.all.put(A, 30_000_000_000D);
        assertEquals("the biggest the settings allow", Trades.No.NONE, trades.order(A, "Ann", 2304, 1_000_000_000L));
        assertEquals("Ann2304x10000000", orders());
        assertEquals(30_000_000_000D - 23_040_000_000D, money.balance(A), 0);
    }

    /** A player whose file is written now and then, against the journal that is always right. */
    @Test
    public void inventoriesThatAreOlderThanTheJournal() throws IOException {
        Random random = new Random(11);
        long wants = order(A, "Ann", 100_000, 1);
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
                    number = ledger.sell(p, "P", 10, wants, number);
                    live -= 10;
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
            long before = live + ledger.box(p) + ledger.stats(p).sold() - given;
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
            assertEquals("round " + round, before, live + ledger.box(p) + ledger.stats(p).sold() - given);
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
        again(); // it died before the third was confirmed
        assertEquals("[" + three + "]", ledger.releaseAll().stream().map(Ledger.Held::id).toList().toString());
        assertEquals("[]", ledger.releaseAll().toString());
        assertEquals(13, ledger.box(A));
        assertFalse(ledger.release(three, true));
        again();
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
        long id = order(A, "Ann", 5, 250);
        money.all.put(B, 1000D);
        ledger.close();
        assertEquals(Trades.No.FAILED, trades.order(B, "Bob", 1, 25000));
        assertEquals(1000, money.balance(B), 0);
        try {
            ledger.sell(C, "Cat", 1, id, 0);
            throw new AssertionError();
        } catch (IOException e) {
            assertEquals("Ann5x250", orders());
            assertEquals(0, ledger.box(A));
            assertEquals("{}", ledger.due().toString());
        }
    }

    @Test
    public void aNewId() throws IOException {
        long id = order(A, "Ann", 5, 9);
        ledger.box(A, "Ann", 2, "x");
        ledger.box(C, "Ann", 3, "x");
        ledger.money(A, 500);
        ledger.found(A, "Ann", 4, "x");
        ledger.sell(A, "Ann", 1, order(B, "Bob", 1, 1), 0);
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
        long wants = order(A, "Ann", 50_000, 1);
        long number = 0;
        for (int i = 0; i < 7000; i++) {
            number = ledger.sell(B, "Bob", 2, wants, number);
            ledger.box(B, "Bob", 2, "x");
            number = ledger.out(B, 2, number);
        }
        ledger.found(A, "Ann", 3, "x");
        order(C, "Cat", 9, 100);
        int before = Files.readAllLines(file.toPath()).size();
        again();
        int after = Files.readAllLines(file.toPath()).size();
        assertTrue("only the sales of today stay: " + before + " " + after, before > 21_000 && after < 7_050);
        assertEquals("Cat9x100 Ann36000x1", orders());
        assertEquals(14000, ledger.box(A));
        assertEquals(1_400_000L, (long) ledger.due().get(B));
        assertEquals(3, ledger.stats(A).found());
        assertEquals(100, ledger.average(System.currentTimeMillis()));
        assertEquals(0, ledger.open(B, number).size());
        assertTrue("numbers go on", order(B, "Bob", 1, 5) > number);
        again();
        assertEquals("Cat9x100 Bob1x5 Ann36000x1", orders());
    }
}
