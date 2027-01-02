package me.tearsmilk.startyfy.economy;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The built-in money: every change on the disk before it counts, a payment in one line. */
public class MoneyLogTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final Logger LOG = Logger.getLogger("test");

    private BuiltInEconomy open() {
        BuiltInEconomy e = new BuiltInEconomy(folder.getRoot(), LOG);
        e.startBalance(100);
        return e;
    }

    private String log() throws Exception {
        File f = new File(folder.getRoot(), "balances.log");
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    private void append(String text) throws Exception {
        try (FileOutputStream o = new FileOutputStream(new File(folder.getRoot(), "balances.log"), true)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void aKilledServerKeepsEveryChangeWithoutASave() {
        BuiltInEconomy e = open();
        assertTrue(e.add(A, 50, "give"));
        assertTrue(e.add(B, -30, "take"));
        assertTrue(e.transfer(A, B, 25.5));
        assertFalse("not enough", e.add(B, -1000, "take"));
        assertFalse("not enough", e.transfer(B, A, 1000));
        assertFalse(e.transfer(A, A, 1));
        assertTrue(e.set(new UUID(0, 3), 7));
        // no save, no close: as after kill -9
        BuiltInEconomy again = open();
        assertEquals(124.5, again.balance(A), 1e-9);
        assertEquals(95.5, again.balance(B), 1e-9);
        assertEquals(7, again.balance(new UUID(0, 3)), 1e-9);
    }

    @Test
    public void aPaymentIsOneLine() throws Exception {
        BuiltInEconomy e = open();
        assertTrue(e.transfer(A, B, 10));
        String[] lines = log().trim().split("\n");
        assertEquals(1, lines.length);
        assertTrue(lines[0], lines[0].contains(A + "\t90") && lines[0].contains(B + "\t110") && lines[0].endsWith("\t."));
    }

    @Test
    public void aTornLastLineHasNotHappenedBothSidesOfAPaymentStay() throws Exception {
        BuiltInEconomy e = open();
        assertTrue(e.add(A, 1, "give"));
        // the server died in the middle of the next payment: half of the line is on the disk
        append(System.currentTimeMillis() + "\tpay\t" + A + "\t0\t" + B);
        BuiltInEconomy again = open();
        assertEquals(101, again.balance(A), 1e-9);
        assertEquals(100, again.balance(B), 1e-9);
        assertFalse("the half line is cut away", log().contains("\t" + B));
        assertTrue(again.transfer(A, B, 1));
        BuiltInEconomy third = open();
        assertEquals(100, third.balance(A), 1e-9);
        assertEquals(101, third.balance(B), 1e-9);
    }

    @Test
    public void aWholeLineWithoutItsLineBreakCounts() throws Exception {
        open();
        append(System.currentTimeMillis() + "\tset\t" + A + "\t42\t.");
        BuiltInEconomy e = open();
        assertEquals(42, e.balance(A), 1e-9);
        assertTrue(e.add(B, 1, "give"));
        assertEquals(42, open().balance(A), 1e-9);
        assertEquals(101, open().balance(B), 1e-9);
    }

    @Test
    public void anOldBalancesFileIsReadAndTheSaveEmptiesTheLog() throws Exception {
        Files.write(new File(folder.getRoot(), "balances.yml").toPath(), ("balances:\n  " + A + ": 500.0\n  " + B + ": 3\n").getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = open();
        assertEquals(500, e.balance(A), 1e-9);
        assertTrue(e.transfer(A, B, 200));
        assertFalse(log().isEmpty());
        e.save();
        assertEquals("", log());
        BuiltInEconomy again = open();
        assertEquals(300, again.balance(A), 1e-9);
        assertEquals(203, again.balance(B), 1e-9);
        assertTrue(again.add(A, -300, "take"));
        assertEquals(0, open().balance(A), 1e-9);
    }

    @Test
    public void aMoveIsOneLineAndHappensOnce() throws Exception {
        BuiltInEconomy e = open();
        assertTrue(e.add(A, 20, "give"));
        assertTrue(e.add(B, 5, "give"));
        e.move(A, B);
        BuiltInEconomy again = open();
        assertEquals(225, again.balance(B), 1e-9);
        assertEquals("the old one has what a new one gets", 100, again.balance(A), 1e-9);
        again.move(A, B); // nothing is there any more
        assertEquals(225, open().balance(B), 1e-9);
    }

    @Test
    public void linesThatMakeNoSenseDoNotCount() throws Exception {
        open();
        append("garbage\t.\n" + System.currentTimeMillis() + "\tset\t" + A + "\t-5\t.\n" + System.currentTimeMillis() + "\tset\t" + A + "\t8\t.\n");
        assertEquals(8, open().balance(A), 1e-9);
        assertTrue(new File(folder.getRoot(), "balances.log.broken").exists());
    }
}
