package me.tearsmilk.startyfy.rubies;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PurseTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(2, 2);

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final StringBuilder said = new StringBuilder();
    private final Logger logger = Logger.getAnonymousLogger();
    private File file;

    @Before
    public void start() {
        file = new File(dir.getRoot(), "data/rubies.txt");
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                said.append(r.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
    }

    private Purse open() throws IOException {
        return new Purse(file, logger);
    }

    private String text() throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void giveTakeSet() throws IOException {
        Purse p = open();
        assertEquals(0, p.get(A));
        assertEquals(100, p.add(A, "Ann", 100, "Console", "shop order 7"));
        assertEquals(70, p.add(A, null, -30, "plugin", "kit"));
        assertEquals("not enough: nothing happens", -1, p.add(A, null, -71, "plugin", "kit"));
        assertEquals(70, p.get(A));
        assertEquals(-1, p.set(A, null, -1, "x", ""));
        assertEquals(-1, p.add(A, null, Purse.MOST, "x", ""));
        assertEquals(-1, p.add(A, null, Long.MAX_VALUE, "x", ""));
        assertEquals(-1, p.add(A, null, Long.MIN_VALUE, "x", ""));
        assertEquals(5, p.set(A, null, 5, "Console", "tab\tand\nline"));
        assertEquals(3, text().split("\n").length);
        assertTrue(text(), text().contains("Console\tshop order 7\t" + A + "\tAnn\t100\t100\t."));
        assertTrue(text(), text().contains("tab and line\t" + A + "\tAnn\t-65\t5\t."));
    }

    /** The server is killed: nothing is closed. */
    @Test
    public void everyChangeIsThereAfterAKill() throws IOException {
        Purse p = open();
        for (int i = 1; i <= 50; i++) {
            p.add(A, "Ann", i, "x", "");
            assertEquals(p.get(A), open().get(A));
        }
        p.pay(A, "Ann", B, "Bob", 75);
        Purse after = open();
        assertEquals(1200, after.get(A));
        assertEquals(75, after.get(B));
        assertEquals("Bob", after.name(B));
        assertEquals("", said.toString());
    }

    /** Wherever a payment is cut off: both sides or none. */
    @Test
    public void halfAPayment() throws IOException {
        Purse p = open();
        p.add(A, "Ann", 100, "x", "");
        int before = text().length();
        assertTrue(p.pay(A, "Ann", B, "Bob", 40));
        p.close();
        byte[] whole = Files.readAllBytes(file.toPath());
        for (int cut = before; cut <= whole.length; cut++) {
            Files.write(file.toPath(), java.util.Arrays.copyOf(whole, cut));
            Purse after = open();
            boolean done = cut >= whole.length - 1; // only the line break is missing
            assertEquals(done ? 60 : 100, after.get(A));
            assertEquals(done ? 40 : 0, after.get(B));
            after.add(B, "Bob", 1, "x", "");
            after.close();
            assertEquals("the next line stands by itself", done ? 41 : 1, open().get(B));
        }
        assertEquals("a cut off line is no damage", "", said.toString());
    }

    @Test
    public void payOnlyWhatIsThere() throws IOException {
        Purse p = open();
        p.add(A, "Ann", 10, "x", "");
        assertFalse(p.pay(A, "Ann", B, "Bob", 11));
        assertFalse(p.pay(A, "Ann", A, "Ann", 5));
        assertFalse(p.pay(A, "Ann", B, "Bob", 0));
        assertFalse(p.pay(A, "Ann", B, "Bob", -5));
        assertEquals(10, p.get(A));
        assertEquals(0, p.get(B));
    }

    @Test
    public void anotherUuid() throws IOException {
        Purse p = open();
        p.add(A, "Ann", 100, "x", "");
        p.add(B, null, 7, "x", "");
        p.move(A, B);
        p.move(A, B);
        p.move(B, B);
        assertEquals(107, p.get(B));
        assertEquals(0, p.get(A));
        assertEquals("Ann", p.name(B));
        assertEquals(107, open().get(B));
        assertEquals(0, open().get(A));
    }

    @Test
    public void aDamagedLine() throws IOException {
        Purse p = open();
        p.add(A, "Ann", 100, "x", "");
        p.add(B, "Bob", 5, "x", "");
        p.close();
        Files.write(file.toPath(), (text().replace("\t5\t5\t.", "\t5\tfive\t.") + "nonsense\n" + "1\tx\t\t" + A + "\tAnn\t1\t-9\t.\n").getBytes(StandardCharsets.UTF_8));
        Purse after = open();
        assertEquals(100, after.get(A));
        assertEquals(0, after.get(B));
        assertTrue(said.toString(), said.toString().contains("3 lines"));
        assertTrue(new File(file.getPath() + ".broken").exists());
    }

    @Test
    public void aFileNobodyCanRead() throws IOException {
        assertTrue(file.mkdirs());
        try {
            open();
            fail();
        } catch (IOException e) {
            assertTrue(file.isDirectory());
        }
    }

    @Test
    public void closedMeansNothingHappens() throws IOException {
        Purse p = open();
        p.add(A, "Ann", 3, "x", "");
        p.close();
        try {
            p.add(A, "Ann", 3, "x", "");
            fail();
        } catch (IOException e) {
            assertEquals(3, p.get(A));
        }
    }

    @Test
    public void aLongJournalBeginsAnew() throws IOException {
        Purse p = open();
        p.add(B, "Bob", 9, "x", "");
        for (int i = 0; i < 20_100; i++) {
            p.add(A, "Ann", 1, "x", "");
        }
        p.close();
        Purse after = open();
        assertEquals(20_100, after.get(A));
        assertEquals(2, text().split("\n").length);
        assertEquals("the old one is kept", 1, new File(file.getParentFile(), "rubies-old").list().length);
        after.close();
        Purse again = open();
        assertEquals(20_100, again.get(A));
        assertEquals(9, again.get(B));
        assertEquals("Bob", again.name(B));
        assertNull(again.name(new UUID(5, 5)));
    }

    /** Two regions at once. */
    @Test
    public void manyThreads() throws Exception {
        Purse p = open();
        p.add(A, "Ann", 1000, "x", "");
        CountDownLatch ready = new CountDownLatch(1);
        int[] ok = new int[8];
        Thread[] all = new Thread[8];
        for (int t = 0; t < 8; t++) {
            int n = t;
            all[t] = new Thread(() -> {
                try {
                    ready.await();
                    for (int i = 0; i < 300; i++) {
                        ok[n] += p.add(A, null, -1, "x", "") >= 0 ? 1 : 0;
                    }
                } catch (Exception e) {
                    ok[n] = -99999;
                }
            });
            all[t].start();
        }
        ready.countDown();
        int sum = 0;
        for (int t = 0; t < 8; t++) {
            all[t].join();
            sum += ok[t];
        }
        assertEquals(1000, sum);
        assertEquals(0, p.get(A));
        assertEquals(0, open().get(A));
    }

    @Test
    public void whatPeopleType() {
        assertEquals(10, RubiesModule.sum("10"));
        for (String bad : new String[] {"-1", "1.5", "x", "", "99999999999999", "1e3", " 1"}) {
            assertEquals(bad, -1, RubiesModule.sum(bad));
        }
    }
}
