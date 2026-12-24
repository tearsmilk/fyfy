package me.tearsmilk.chestfy.economy;

import org.bukkit.OfflinePlayer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BuiltInEconomyTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final UUID id = new UUID(4, 4);
    private final OfflinePlayer player = (OfflinePlayer) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {OfflinePlayer.class}, (proxy, method, args) -> id);

    private BuiltInEconomy open() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return new BuiltInEconomy(folder.getRoot(), logger);
    }

    @Test
    public void moneyIsTakenOnlyWhenThereAndSurvives() {
        BuiltInEconomy money = open();
        money.startBalance(10);
        assertEquals(10, money.balance(player), 0);
        assertFalse(money.withdraw(player, 10.01));
        assertFalse(money.withdraw(player, -1));
        assertFalse(money.withdraw(player, Double.NaN));
        assertTrue(money.deposit(player, 0.2));
        assertTrue(money.withdraw(player, 10.1));
        money.save();
        assertEquals(0.1, open().balance(player), 0);
    }

    @Test
    public void aDamagedFileIsNeverPaidFromNorWritten() throws Exception {
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        for (String text : new String[] {"balances: {", "balances:\n  " + id + ": '1000,5'\n"}) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            Files.write(file, bytes);
            BuiltInEconomy money = open();
            assertFalse(money.available());
            assertFalse(money.deposit(player, 5));
            money.save();
            assertArrayEquals(bytes, Files.readAllBytes(file));
        }
    }

    private String edited() throws Exception {
        String found = null;
        for (java.io.File f : folder.getRoot().listFiles((d, name) -> name.startsWith("balances-edited-"))) {
            assertEquals("more than one copy", null, found);
            found = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        return found;
    }

    @Test
    public void anEditOfTheRunningServerIsKeptAsACopy() throws Exception {
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        UUID other = new UUID(5, 5);
        String start = "balances:\n  " + id + ": 10.0\n  " + other + ": 1.0\n";
        for (String edit : new String[] {start.replace("10.0", "500.0"), start + "  : : bad [\n", start.replace("  " + other + ": 1.0\n", "")}) {
            for (boolean reload : new boolean[] {false, true}) {
                for (java.io.File f : folder.getRoot().listFiles()) {
                    assertTrue(f.delete());
                }
                Files.write(file, start.getBytes(StandardCharsets.UTF_8));
                BuiltInEconomy money = open();
                Files.write(file, edit.getBytes(StandardCharsets.UTF_8));
                if (reload) {
                    money.reload();
                } else {
                    assertTrue(money.deposit(player, 1));
                    money.save();
                }
                assertEquals(edit, edited());
                assertEquals(reload ? 10 : 11, open().balance(player), 0);
                assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains(other + ": 1.0"));
                assertTrue(money.deposit(player, 1)); // the own writing is no edit
                money.save();
                assertEquals(edit, edited());
            }
        }
    }

    @Test
    public void anEntryWithABadIdStays() throws Exception {
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        Files.write(file, ("balances:\n  Steve: 700.0\n  " + id + ": 1.0\n").getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy money = open();
        assertTrue(money.deposit(player, 1));
        money.save();
        String now = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(now, now.contains("Steve: 700.0") && now.contains(id + ": 2.0"));
        assertEquals(null, edited());
    }

    @Test
    public void whatIsNoListIsNeverWrittenOver() throws Exception {
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        for (String text : new String[] {"balances: 12\n", "balances:\n  " + id + ": 5.0\nopen:\n  " + id + ":\n    '7': 3.0\n  bad: 1\n"}) {
            Files.write(file, text.getBytes(StandardCharsets.UTF_8));
            BuiltInEconomy money = open();
            assertFalse(money.available());
            money.deposit(player, 5);
            money.settle(id, 0); // an open purchase that was read before the mistake
            money.save();
            assertEquals(text, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void aFileThatCannotBeReadIsWrittenLater() throws Exception {
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        BuiltInEconomy money = open();
        assertTrue(money.deposit(player, 5));
        Files.createDirectory(file);
        money.save();
        assertTrue(Files.isDirectory(file));
        Files.delete(file);
        money.save();
        assertEquals(5, open().balance(player), 0);
    }

    /** The player got the id of his licence. */
    @Test
    public void theMoneyFollowsToANewIdOnce() throws Exception {
        UUID old = new UUID(5, 5);
        Path file = folder.getRoot().toPath().resolve("balances.yml");
        byte[] before = ("balances:\n  " + old + ": 100.25\n  " + id + ": 7.5\n").getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < 2; i++) { // the second time as if the server had died before the write
            Files.write(file, before);
            BuiltInEconomy money = open();
            assertTrue(money.move(old, id));
            assertFalse(money.move(old, id));
            assertEquals(107.75, open().balance(player), 0);
        }
        BuiltInEconomy money = open();
        assertTrue(money.move(id, old));
        assertEquals(0, open().balance(player), 0);
        assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains(old + ": 107.75"));
    }
}
