package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.money.Bank;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The market and its file, with a bank and with players whose inventory is saved at another time. */
public class LedgerTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);
    private static final UUID C = new UUID(3, 3);
    private static final long ALL = Long.MAX_VALUE;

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

    private String offers() {
        StringBuilder b = new StringBuilder();
        ledger.offers().forEach(o -> b.append(ledger.name(o.seller())).append(o.left()).append('x').append(o.unit() / 100).append(' '));
        return b.toString().trim();
    }

    private Trades.No cheapest(UUID who, String name, int n) {
        return trades.buy(who, name, ledger.cheapest(who, n), ALL).no();
    }

    private long offer(UUID who, String name, int n, int price) throws IOException {
        return ledger.offer(who, name, n, price * 100L, 0, 0);
    }

    @Test
    public void theCheapestFirstAndNeverHisOwn() throws IOException {
        offer(A, "Ann", 5, 300);
        offer(B, "Bob", 10, 200);
        offer(A, "Ann", 7, 200);
        money.all.put(C, 10000D);
        assertEquals("Bob10x200 Ann7x200 Ann5x300", offers());
        assertEquals(20000, ledger.lowest());
        List<Ledger.Fill> quote = ledger.cheapest(C, 19);
        assertEquals("[10, 7, 2]", quote.stream().map(Ledger.Fill::n).toList().toString());
        assertEquals(17 * 20000 + 2 * 30000, trades.cost(quote));
        assertEquals("he has agreed to less", Trades.No.CHANGED, trades.buy(C, "Cat", quote, 399999).no());
        assertEquals(Trades.No.NONE, trades.buy(C, "Cat", quote, 400000).no());
        assertEquals("Ann3x300", offers());
        assertEquals(6000, money.balance(C), 0);
        assertEquals(19, ledger.box(C));
        assertEquals(Map.of(A, 200000L, B, 200000L), ledger.due());
        assertEquals("not his own", 0, ledger.forSale(A));
        assertEquals(Trades.No.CHANGED, cheapest(A, "Ann", 1));
        assertEquals("nor by its number", Trades.No.CHANGED, trades.buy(A, "Ann", List.of(new Ledger.Fill(ledger.offers().get(0).id(), 1)), ALL).no());
        again();
        assertEquals("Ann3x300", offers());
        List<String> told = new ArrayList<>();
        trades.payAll((who, cents) -> told.add(ledger.name(who) + cents));
        trades.payAll((who, cents) -> told.add("twice"));
        told.sort(null);
        assertEquals("[Ann200000, Bob200000]", told.toString());
        assertEquals("away or not", 2000, money.balance(A), 0);
        assertEquals(9, ledger.stats(A).sold());
        assertEquals(9, ledger.stats(A).newSold());
        assertEquals(19, ledger.stats(C).bought());
        assertEquals(400000, ledger.stats(C).spent());
        again();
        assertEquals("{}", ledger.due().toString());
    }

    @Test
    public void oneOfferAndAPartOfIt() throws IOException {
        offer(A, "Ann", 5, 100);
        long dear = offer(B, "Bob", 5, 900);
        money.all.put(C, 2000D);
        assertEquals(Trades.No.NONE, trades.buy(C, "Cat", List.of(new Ledger.Fill(dear, 2)), 180000).no());
        assertEquals("Ann5x100 Bob3x900", offers());
        assertEquals(Trades.No.CHANGED, trades.buy(C, "Cat", List.of(new Ledger.Fill(77, 2)), ALL).no());
        money.all.put(C, 99999D);
        assertEquals("more than there are", Trades.No.CHANGED, trades.buy(C, "Cat", List.of(new Ledger.Fill(dear, 4)), ALL).no());
        assertEquals("the same twice", Trades.No.CHANGED, trades.buy(C, "Cat", List.of(new Ledger.Fill(dear, 2), new Ledger.Fill(dear, 2)), ALL).no());
        assertEquals(99999, money.balance(C), 0);
        money.all.put(C, 1D);
        assertEquals(Trades.No.MONEY, cheapest(C, "Cat", 1));
    }

    @Test
    public void whatItHasCost() throws IOException {
        long now = System.currentTimeMillis();
        assertEquals(0, ledger.average(now));
        offer(A, "Ann", 5, 100);
        offer(A, "Ann", 5, 400);
        money.all.put(C, 9000D);
        cheapest(C, "Cat", 8);
        again();
        now = System.currentTimeMillis();
        assertEquals("5 for 100 and 3 for 400", 21250, ledger.average(now));
        assertEquals(8, ledger.soldToday(now));
        assertEquals(40000, ledger.lastSales(1).get(0).unit());
        assertEquals(2, ledger.lastSales(5).size());
        assertEquals("tomorrow", 0, ledger.average(now + 86_400_001L));
        assertEquals(2, ledger.lastSales(5).size());
    }

    @Test
    public void takeAnOfferBack() throws IOException {
        long id = offer(A, "Ann", 5, 250);
        assertFalse("somebody else", ledger.cancel(id, B));
        money.all.put(B, 1000D);
        cheapest(B, "Bob", 2);
        assertTrue(ledger.cancel(id, A));
        assertFalse("twice", ledger.cancel(id, A));
        assertEquals(3, ledger.box(A));
        assertEquals("", offers());
        again();
        assertEquals(3, ledger.box(A));
        assertEquals(2, ledger.box(B));
    }

    @Test
    public void nobodyWantedThem() throws IOException {
        offer(A, "Ann", 5, 250);
        long now = System.currentTimeMillis();
        assertEquals("[]", ledger.expire(now - 1000).toString());
        assertEquals(List.of(A), ledger.expire(now + 1000));
        assertEquals("[]", ledger.expire(now + 1000).toString());
        again();
        assertEquals("", offers());
        assertEquals(5, ledger.box(A));
    }

    /** Wherever the server dies while somebody pays: money and pebbles are either both moved or both not. */
    @Test
    public void deathWhilePaying() throws IOException {
        money.all.put(B, 1000D);
        offer(A, "Ann", 10, 250);
        dies(1, () -> cheapest(B, "Bob", 3));
        assertEquals(1, ledger.buying().size());
        assertTrue(trades.recover());
        assertEquals("not paid", 0, ledger.box(B));
        assertEquals(1000, money.balance(B), 0);
        assertEquals("Ann10x250", offers());
        dies(2, () -> cheapest(B, "Bob", 3));
        assertTrue(trades.recover());
        assertEquals("paid", 3, ledger.box(B));
        assertEquals(250, money.balance(B), 0);
        assertEquals("Ann7x250", offers());
        assertTrue(trades.recover());
        assertEquals("once", 3, ledger.box(B));

        dies(1, () -> trades.payAll((who, cents) -> { }));
        assertEquals(0, money.balance(A), 0);
        dies(2, () -> trades.payAll((who, cents) -> { }));
        trades.payAll((who, cents) -> { });
        trades.payAll((who, cents) -> { });
        assertEquals("the seller got it exactly once", 750, money.balance(A), 0);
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
    public void theFee() throws IOException {
        money.all.put(A, 100D);
        assertEquals("10 percent of 2000", Trades.No.MONEY, trades.sell(A, "Ann", 10, 20000, 10, 0).no());
        assertEquals("", offers());
        Trades.Result r = trades.sell(A, "Ann", 4, 20000, 10, 0);
        assertEquals(Trades.No.NONE, r.no());
        assertEquals(20, money.balance(A), 0);
        assertEquals("Ann4x200", offers());
        assertEquals(0, ledger.fees().size());
        money.die = 3;
        assertEquals(Trades.No.MONEY, trades.sell(A, "Ann", 1, 10000, 10, r.id()).no());
        dies(1, () -> trades.sell(A, "Ann", 1, 10000, 10, r.id()));
        trades.payAll((who, cents) -> { });
        assertEquals("he has not paid and gets nothing", 20, money.balance(A), 0);
        dies(2, () -> trades.sell(A, "Ann", 1, 10000, 10, r.id()));
        assertEquals(10, money.balance(A), 0);
        trades.payAll((who, cents) -> { });
        trades.payAll((who, cents) -> { });
        assertEquals("paid and not for sale: he gets it back once", 20, money.balance(A), 0);
        assertEquals("Ann4x200", offers());
        assertEquals("free", 0, trades.fee(5, 20000, 0));
    }

    @Test
    public void theBankSaysNo() throws IOException {
        money.all.put(B, 1000D);
        offer(A, "Ann", 10, 250);
        money.die = 3;
        assertEquals(Trades.No.MONEY, cheapest(B, "Bob", 3));
        assertEquals("Ann10x250", offers());
        assertEquals(0, ledger.box(B));
        assertEquals(Trades.No.NONE, cheapest(B, "Bob", 3));
        money.die = 3;
        trades.payAll((who, cents) -> {
            throw new AssertionError();
        });
        assertEquals("still owed", 75000L, (long) ledger.due().get(A));
    }

    @Test
    public void moneyWithoutFractions() throws IOException {
        ledger.offer(A, "Ann", 3, 150, 0, 0);
        money.whole = true;
        money.all.put(B, 10D);
        assertEquals("4.50 is 5", 500, trades.cost(ledger.cheapest(B, 3)));
        assertEquals(Trades.No.NONE, cheapest(B, "Bob", 3));
        assertEquals(5, money.balance(B), 0);
        trades.payAll((who, cents) -> { });
        assertEquals("the half waits", 4, money.balance(A), 0);
        assertEquals(50L, (long) ledger.due().get(A));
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
            UUID p = new UUID(9, round);
            for (int i = 0; i < 6; i++) {
                if (random.nextBoolean() && live >= 10) {
                    number = ledger.offer(p, "P", 10, 100, number, 0);
                    live -= 10;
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
            int before = live + ledger.box(p) + up(p);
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
            assertEquals("round " + round, before, live + ledger.box(p) + up(p));
            assertEquals("asked again nothing is left", 0, ledger.open(p, number).size());
        }
        assertTrue("it has happened often: " + older, older > 100);
    }

    private int up(UUID p) {
        return ledger.offers().stream().filter(o -> o.seller().equals(p)).mapToInt(Ledger.Offer::left).sum();
    }

    @Test
    public void heDoesNotHaveThemAnyMore() throws IOException {
        long id = offer(A, "Ann", 8, 1);
        ledger.missing(A, ledger.open(A, 0).get(0), 3); // after the crash he had only 5
        assertEquals("Ann5x1", offers());
        assertEquals(-5, ledger.open(A, 0).get(0).delta());
        again();
        assertEquals("Ann5x1", offers());
        assertEquals(-5, ledger.open(A, 0).get(0).delta());
        assertEquals("saved", 0, ledger.open(A, id).size());
        assertEquals("somebody has deleted his file or taken an old one", 0, ledger.open(A, 77).size());
        ledger.missing(A, ledger.open(A, 0).get(0), 5);
        assertEquals("", offers());
    }

    @Test
    public void damage() throws IOException {
        offer(A, "Ann", 5, 2);
        ledger.box(B, "Bob\tby\n", 3, "why");
        ledger.close();
        String good = Files.readString(file.toPath());
        String t = "" + System.currentTimeMillis();
        Files.writeString(file.toPath(), good + t + "\tBOX\t" + B + "\tBob\t9");
        open();
        assertEquals("half a line has not happened", 3, ledger.box(B));
        assertEquals(good, Files.readString(file.toPath()));
        ledger.close();
        Files.writeString(file.toPath(), good + "nonsense\n" + t + "\tBOX\t" + B + "\tBob\t-9\twhy\t.\n" + t + "\tOUT\t9\t" + B + "\t50\t0\t.\n" + t + "\tCANCEL\t77\t.\n" + t + "\tBOUGHT\t5\t.\n");
        open();
        assertEquals(3, ledger.box(B));
        assertEquals("Ann5x2", offers());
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
        offer(A, "Ann", 5, 250);
        money.all.put(B, 1000D);
        ledger.close();
        assertEquals(Trades.No.FAILED, cheapest(B, "Bob", 1));
        assertEquals(1000, money.balance(B), 0);
        assertEquals("Ann5x250", offers());
        try {
            ledger.box(A, "Ann", 1, "x");
            throw new AssertionError();
        } catch (IOException e) {
            assertEquals(0, ledger.box(A));
        }
    }

    @Test
    public void aNewId() throws IOException {
        long first = offer(A, "Ann", 5, 9);
        ledger.box(A, "Ann", 2, "x");
        ledger.box(C, "Ann", 3, "x");
        ledger.money(A, 500);
        ledger.found(A, "Ann", 4, "x");
        assertTrue(ledger.move(A, C));
        assertFalse(ledger.move(A, C));
        again();
        assertEquals(C, ledger.offers().get(0).seller());
        assertEquals("it keeps its place", first, ledger.offers().get(0).id());
        assertEquals(900, ledger.offers().get(0).unit());
        assertEquals(5, ledger.box(C));
        assertEquals(500, ledger.money(C));
        assertEquals(4, ledger.stats(C).found());
        assertEquals("his inventory goes with him", 1, ledger.open(C, 0).size());
    }

    @Test
    public void aLongFileBecomesShort() throws IOException {
        long number = 0;
        for (int i = 0; i < 7000; i++) {
            number = ledger.offer(A, "Ann", 2, 100, number, 0);
            ledger.cancel(number, A);
            number = ledger.out(A, 2, number);
        }
        number = ledger.offer(A, "Ann", 9, 10000, number, 0);
        ledger.box(A, "Ann", 1, "x");
        ledger.found(A, "Ann", 3, "x");
        money.all.put(B, 1000D);
        cheapest(B, "Bob", 4);
        again();
        assertTrue(Files.readAllLines(file.toPath()).size() < 30);
        assertEquals("Ann5x100", offers());
        assertEquals(1, ledger.box(A));
        assertEquals(4, ledger.box(B));
        assertEquals(40000L, (long) ledger.due().get(A));
        assertEquals(3, ledger.stats(A).found());
        assertEquals(10000, ledger.average(System.currentTimeMillis()));
        assertEquals(0, ledger.open(A, number).size());
        assertTrue("numbers go on", offer(B, "Bob", 1, 5) > number);
        again();
        assertEquals("Bob1x5 Ann5x100", offers());
    }
}
