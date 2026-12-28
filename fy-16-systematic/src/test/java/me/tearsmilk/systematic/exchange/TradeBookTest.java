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
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Trades and their journal, with players whose inventory is saved at another time and a bank that is somewhere else. */
public class TradeBookTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);

    /** The server dies here. */
    private static final class Dead extends RuntimeException {}

    private static final class Money implements Bank {
        final Map<UUID, Double> all = new HashMap<>(Map.of(A, 1000D, B, 1000D));
        /** Dies in the call number so many. */
        int calls;
        int dieBefore = -1;
        int dieAfter = -1;
        boolean no;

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
            calls++;
            if (calls == dieBefore) {
                throw new Dead();
            }
            if (no || balance(p) + sum < 0) {
                return false;
            }
            all.merge(p, sum, Double::sum);
            if (calls == dieAfter) {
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
            return true;
        }
    }

    /** What the game keeps of a player, always together. */
    private static final class Data {
        final Map<String, Integer> things = new TreeMap<>();
        long number;

        Data copy() {
            Data d = new Data();
            d.things.putAll(things);
            d.number = number;
            return d;
        }

        void add(String item, int n) {
            things.merge(item, n, Integer::sum);
            things.values().removeIf(x -> x == 0);
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private Money money;
    private File file;
    private Ledger ledger;
    private Trades trades;
    private Map<UUID, Data> now;
    private Map<UUID, Data> saved;
    /** Dies after so many steps, a step is a line or a change of an inventory. */
    private int steps;

    @Before
    public void start() throws IOException {
        file = new File(tmp.newFolder(), "data/exchange.txt");
        money = new Money();
        now = new HashMap<>();
        saved = new HashMap<>();
        steps = Integer.MAX_VALUE;
        for (UUID p : List.of(A, B)) {
            Data d = new Data();
            d.add(p == A ? "sword" : "cake", 1);
            d.add("dirt", 64);
            now.put(p, d);
            saved.put(p, d.copy());
        }
        open();
    }

    private void open() throws IOException {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        ledger = new Ledger(file, quiet);
        trades = new Trades(ledger, id -> money, quiet);
    }

    private TradeBook book() {
        return ledger.trades();
    }

    private void step() {
        if (steps-- == 0) {
            throw new Dead();
        }
    }

    private void save(UUID p) {
        saved.put(p, now.get(p).copy());
    }

    // the steps in the order of the plugin

    private void put(long trade, UUID p, String item, int n, long into) throws IOException {
        save(p);
        step();
        long number = book().put(trade, p, item, n, into, now.get(p).number);
        step();
        now.get(p).add(item, -n);
        now.get(p).number = number;
        step();
        save(p);
        step();
    }

    private void get(long trade, UUID p, long entry, int n) throws IOException {
        String item = book().offer(trade, p).stream().filter(e -> e.id() == entry).findFirst().orElseThrow().item();
        long number = book().get(trade, p, entry, n, now.get(p).number);
        assertTrue(number > 0);
        step();
        now.get(p).add(item, n);
        now.get(p).number = number;
        step();
        save(p);
        step();
    }

    private void give(UUID p) throws IOException {
        List<TradeBook.Entry> all = book().box(p);
        if (all.isEmpty()) {
            return;
        }
        long number = book().give(p, now.get(p).number);
        step();
        all.forEach(e -> now.get(p).add(e.item(), e.n()));
        now.get(p).number = number;
        step();
        save(p);
        step();
    }

    /** A pays so much and gets the other, as the plugin does it. */
    private void swap(long trade, long coinsA, long coinsB) throws IOException {
        long net = coinsB - coinsA;
        UUID payer = net < 0 ? A : B;
        if (net != 0 && !trades.take(trade, payer, Math.abs(net) * 100)) {
            book().end(trade);
        } else {
            step();
            book().swap(trade, Math.max(0, net) * 100, Math.max(0, -net) * 100);
        }
        step();
        give(A);
        give(B);
        trades.payAll();
    }

    /** Players as they were saved last, the journal is whole. Then what the plugin does at the start and when they come. */
    private void dies() throws IOException {
        steps = Integer.MAX_VALUE;
        money.dieBefore = money.dieAfter = -1;
        open();
        now = new HashMap<>();
        saved.forEach((p, d) -> now.put(p, d.copy()));
        assertTrue(trades.recover());
        for (long t : book().open()) {
            book().end(t);
        }
        trades.payAll();
        for (UUID p : List.of(A, B)) {
            for (TradeBook.Op o : book().open(p, now.get(p).number)) {
                if (o.put()) {
                    o.things().forEach(e -> now.get(p).add(e.item(), -e.n()));
                    now.get(p).number = o.seq();
                    save(p);
                } else {
                    book().undo(p, o);
                }
            }
            give(p);
        }
    }

    private String state(UUID p) {
        return now.get(p).things + " " + Math.round(money.balance(p));
    }

    private Map<String, Integer> everything() {
        Map<String, Integer> out = new TreeMap<>(book().all());
        now.values().forEach(d -> d.things.forEach((k, v) -> out.merge(k, v, Integer::sum)));
        return out;
    }

    private static final String ALL = "{cake=1, dirt=128, sword=1}";

    private interface Run {
        void run() throws IOException;
    }

    /** @return whether it has died */
    private boolean until(int after, Run what) throws IOException {
        steps = after;
        try {
            what.run();
            steps = Integer.MAX_VALUE;
            return false;
        } catch (Dead e) {
            dies();
            return true;
        }
    }

    private void deal() throws IOException {
        long t = book().start(A, "Ann", B, "Bob");
        put(t, A, "sword", 1, 0);
        put(t, A, "dirt", 10, 0);
        put(t, A, "dirt", 5, book().offer(t, A).get(1).id());
        put(t, B, "cake", 1, 0);
        get(t, A, book().offer(t, A).get(1).id(), 3);
        swap(t, 700, 200);
    }

    // ----------------------------------------------------------------

    @Test
    public void aTrade() throws IOException {
        deal();
        assertEquals("{cake=1, dirt=52} 500", state(A));
        assertEquals("{dirt=76, sword=1} 1500", state(B));
        assertEquals(1, book().done(A) * book().done(B));
        assertEquals("{}", ledger.due().toString());
        assertEquals("[]", book().open().toString());
        dies();
        assertEquals("{cake=1, dirt=52} 500", state(A));
        assertEquals("{dirt=76, sword=1} 1500", state(B));
        assertEquals("counted once", 1, book().done(A));
    }

    /** Wherever the server dies in it: either everybody has his own, or both have what they wanted. Never in between. */
    @Test
    public void deathAnywhere() throws IOException {
        int before = 0;
        int after = 0;
        for (int i = 0; ; i++) {
            start();
            boolean died = until(i, this::deal);
            String both = state(A) + " | " + state(B);
            if (both.equals("{dirt=64, sword=1} 1000 | {cake=1, dirt=64} 1000")) {
                before++;
            } else {
                assertEquals("step " + i, "{cake=1, dirt=52} 500 | {dirt=76, sword=1} 1500", both);
                after++;
            }
            assertEquals(ALL, everything().toString());
            dies();
            assertEquals("a second crash changes nothing", both, state(A) + " | " + state(B));
            if (!died) {
                break;
            }
        }
        assertTrue(before + " " + after, before > 15 && after > 5);
    }

    /** And while the money moves, which is somewhere else. */
    @Test
    public void deathWhileTheMoneyMoves() throws IOException {
        for (int call = 1; call <= 2; call++) { // the one who pays, the one who gets it
            for (boolean moved : new boolean[] {false, true}) {
                start();
                if (moved) {
                    money.dieAfter = call;
                } else {
                    money.dieBefore = call;
                }
                assertTrue(until(Integer.MAX_VALUE, this::deal));
                assertEquals("call " + call + ", moved: " + moved, call == 1 ? "{dirt=64, sword=1} 1000 | {cake=1, dirt=64} 1000" : "{cake=1, dirt=52} 500 | {dirt=76, sword=1} 1500",
                        state(A) + " | " + state(B));
                assertEquals("{}", ledger.due().toString());
                dies();
                assertEquals(2000, money.balance(A) + money.balance(B), 0);
            }
        }
    }

    @Test
    public void everybodyGetsHisOwnBack() throws IOException {
        long t = book().start(A, "Ann", B, "Bob");
        put(t, A, "sword", 1, 0);
        put(t, B, "dirt", 64, 0);
        assertFalse("he does not have it", trades.take(t, A, 100_001));
        assertTrue(trades.take(t, A, 30_000));
        assertEquals(700, money.balance(A), 0);
        book().end(t);
        book().end(t);
        give(A);
        give(B);
        trades.payAll();
        assertEquals("{dirt=64, sword=1} 1000", state(A));
        assertEquals("{cake=1, dirt=64} 1000", state(B));
        assertEquals(0, book().done(A));
        assertEquals("it is over", 0, book().get(t, A, 2, 1, 0));
    }

    @Test
    public void theBankSaysNo() throws IOException {
        long t = book().start(A, "Ann", B, "Bob");
        put(t, A, "sword", 1, 0);
        money.no = true;
        assertFalse(trades.take(t, A, 100));
        money.no = false;
        assertTrue(trades.recover());
        book().end(t);
        trades.payAll();
        assertEquals("nothing was taken, nothing comes back", 1000, money.balance(A), 0);
        try {
            t = book().start(A, "Ann", B, "Bob");
            book().swap(t, 0, 500);
            throw new AssertionError("nobody has paid that");
        } catch (RuntimeException | IOException e) {
            assertEquals("[" + t + "]", book().open().toString());
        }
    }

    @Test
    public void nonsense() throws IOException {
        long t = book().start(A, "Ann", B, "Bob");
        put(t, A, "dirt", 10, 0);
        long entry = book().offer(t, A).get(0).id();
        assertEquals("of the other one", 0, book().get(t, B, entry, 1, 0));
        assertEquals("more than there is", 0, book().get(t, A, entry, 11, 0));
        assertEquals(0, book().get(t, A, entry, 0, 0));
        assertEquals(0, book().get(t, A, 99, 1, 0));
        assertEquals("[]", book().box(A).toString());
        assertEquals("somebody has deleted his file", "[]", book().open(A, 987).toString());
        ledger.close();
        Files.writeString(file.toPath(), "1\tTPUT\t50\t" + B + "\t0\t77\t50\t5\tdiamond\t.\n1\tTGET\t51\t" + A + "\t0\t" + t + "\t" + entry + "\t500\t.\n1\tTSWAP\t" + t + "\t100\t0\t.\n1\tTGIVE\t52\t" + A
                + "\t0\t.\n1\tTPAID\t9\t.\n1\tTUNDO\t" + A + "\t2\t.\n", StandardOpenOption.APPEND);
        open();
        assertEquals("lines without sense change nothing", 10, book().offer(t, A).get(0).n());
        assertEquals("[" + t + "]", book().open().toString());
        assertEquals("[]", book().box(B).toString());
    }

    /** What one has put away while the other one is saved much later, and a new crash in between. */
    @Test
    public void anythingAtAnyTime() throws IOException {
        Random random = new Random(21);
        int crashes = 0;
        for (int i = 0; i < 4000; i++) {
            boolean died = until(random.nextInt(3) == 0 ? random.nextInt(12) : Integer.MAX_VALUE, () -> {
                long t = book().open().isEmpty() ? book().start(A, "Ann", B, "Bob") : book().open().get(0);
                UUID p = random.nextBoolean() ? A : B;
                List<TradeBook.Entry> offer = book().offer(t, p);
                List<String> has = List.copyOf(now.get(p).things.keySet());
                switch (random.nextInt(6)) {
                    case 0, 1, 2 -> {
                        if (!has.isEmpty()) {
                            String item = has.get(random.nextInt(has.size()));
                            long into = random.nextBoolean() ? 0 : offer.stream().filter(e -> e.item().equals(item)).mapToLong(TradeBook.Entry::id).findFirst().orElse(0);
                            put(t, p, item, 1 + random.nextInt(now.get(p).things.get(item)), into);
                        }
                    }
                    case 3 -> {
                        if (!offer.isEmpty()) {
                            get(t, p, offer.get(0).id(), 1 + random.nextInt(offer.get(0).n()));
                        }
                    }
                    case 4 -> {
                        book().end(t);
                        step();
                        give(A);
                        give(B);
                    }
                    default -> swap(t, random.nextInt(50), random.nextInt(50));
                }
            });
            crashes += died ? 1 : 0;
            assertEquals("round " + i, ALL, everything().toString());
            assertEquals("round " + i, 2000, money.balance(A) + money.balance(B) + ledger.due().values().stream().mapToLong(x -> x).sum() / 100D, 0.001);
        }
        assertTrue("crashes: " + crashes, crashes > 300);
    }

    @Test
    public void whoWantsNoTrades() throws IOException {
        book().off(A, true);
        book().ignore(A, B, true);
        dies();
        assertTrue(book().off(A) && book().ignores(A, B) && !book().off(B) && !book().ignores(B, A));
        UUID c = new UUID(3, 3);
        assertTrue(ledger.move(B, c));
        assertTrue("he stays ignored under his new id", book().ignores(A, c));
        book().off(A, false);
        book().ignore(A, c, false);
        dies();
        assertFalse(book().off(A) || book().ignores(A, c));
    }

    @Test
    public void aLongFileKeepsWhatWaits() throws IOException {
        long t = book().start(A, "Ann", B, "Bob");
        put(t, A, "sword", 1, 0);
        put(t, B, "dirt", 7, 0);
        book().swap(t, 0, 0);
        for (int i = 0; i < 20_100; i++) {
            ledger.box(new UUID(9, 9), "X", 1, "x");
        }
        ledger.move(B, new UUID(4, 4));
        ledger.close();
        long size = file.length();
        open();
        assertTrue(file.length() < size / 100);
        assertEquals("dirt x7", book().box(A).get(0).item() + " x" + book().box(A).get(0).n());
        assertEquals("sword", book().box(new UUID(4, 4)).get(0).item());
        assertEquals(1, book().done(A));
        assertEquals("his file may still not know that he has put it away", 1, book().open(A, 0).size());
        give(A);
        assertEquals("{dirt=71} 1000", state(A));
    }
}
