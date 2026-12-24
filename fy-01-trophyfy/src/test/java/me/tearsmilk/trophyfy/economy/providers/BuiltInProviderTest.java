package me.tearsmilk.trophyfy.economy.providers;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BuiltInProviderTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    private BuiltInProvider open() {
        return new BuiltInProvider(dir.getRoot(), Logger.getAnonymousLogger());
    }

    private void write(String text) throws IOException {
        Files.write(new File(dir.getRoot(), "balances.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private String text() throws IOException {
        return new String(Files.readAllBytes(new File(dir.getRoot(), "balances.yml").toPath()), StandardCharsets.UTF_8);
    }

    private File[] copies() {
        return dir.getRoot().listFiles((d, n) -> n.startsWith("balances-edited-"));
    }

    private void edited(String edit, boolean reload, int copies) throws Exception {
        for (File f : copies()) {
            assertTrue(f.delete());
        }
        write("balances:\n  " + first + ": 10.0\n  " + second + ": 1.0\n");
        BuiltInProvider e = open();
        write(edit);
        if (reload) {
            e.reload();
        }
        e.deposit(second, 1);
        e.save();
        assertEquals(copies, copies().length);
        if (copies > 0) {
            assertEquals(edit, new String(Files.readAllBytes(copies()[0].toPath()), StandardCharsets.UTF_8));
        }
        assertTrue(text(), text().contains(first + ": 10.0") && text().contains(second + ": 2.0"));
        e.deposit(second, 1);
        e.save(); // the own writing is no edit
        assertEquals(copies, copies().length);
    }

    @Test
    public void anEditOfTheRunningServerIsKeptAsACopy() throws Exception {
        String good = "balances:\n  " + first + ": 500.0\n  " + second + ": 1.0\n";
        edited(good, false, 1);
        edited(good, true, 1);
        edited(good + "  : : bad [\n", false, 1);
        edited(good + "  : : bad [\n", true, 1);
        edited("# a note\n" + good.replace("500.0", "10.0"), false, 0);
    }

    @Test
    public void moneySurvivesTheFile() {
        BuiltInProvider e = open();
        e.deposit(first, 12.5);
        e.save();
        assertEquals(12.5, open().balance(first), 1e-9);
    }

    @Test
    public void aBrokenFileIsNotOverwrittenAndTakenAfterTheRepair() throws Exception {
        String good = "balances:\n  " + first + ": 500.0\n";
        write(good + "  : : bad [\n");
        BuiltInProvider e = open();
        e.deposit(first, 5);
        e.save();
        assertEquals(good + "  : : bad [\n", text());
        write(good);
        e.reload();
        assertEquals("the old money and what was earned meanwhile", 505, e.balance(first), 1e-9);
        e.save();
        assertEquals(505, open().balance(first), 1e-9);
    }

    @Test
    public void anUnreadableEntryIsKeptAndACorrectionTaken() throws Exception {
        String was = "balances:\n  " + first + ": 5O0.0\n  " + second + ": 10.0\n";
        write(was);
        BuiltInProvider e = open();
        e.deposit(first, 5);
        e.deposit(second, 1);
        e.save();
        assertTrue(text(), text().contains(first + ": 5O0.0") && text().contains(second + ": 11.0"));
        write(text().replace("5O0", "500"));
        e.deposit(second, 1);
        e.save(); // the timer, before the admin gets to the reload
        assertEquals(505, e.balance(first), 1e-9);
        assertEquals(12, e.balance(second), 1e-9);
        assertTrue(text(), text().contains(first + ": 505.0") && text().contains(second + ": 12.0"));
    }
}
