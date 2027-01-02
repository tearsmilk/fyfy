package me.tearsmilk.eventyfy.economy;

import org.bukkit.OfflinePlayer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NewIdTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[] {OfflinePlayer.class}, (p, m, a) -> id);
    }

    private BuiltInEconomy open() {
        return new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
    }

    private void file(String text) throws IOException {
        Files.write(new File(dir.getRoot(), "balances.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void theMoneyIsThereOnceAlsoAfterARestart() throws IOException {
        file("balances:\n  " + from + ": 700.5\n  " + to + ": 20\n");
        BuiltInEconomy e = open();
        assertTrue(e.move(from, to));
        for (BuiltInEconomy now : new BuiltInEconomy[] {e, open()}) {
            assertEquals(720.5, now.balance(player(to)), 0);
            assertEquals(0, now.balance(player(from)), 0);
            assertFalse(now.move(from, to));
        }
        e.deposit(player(to), 1);
        e.save();
        assertEquals(721.5, open().balance(player(to)), 0);
        assertEquals(0, open().balance(player(from)), 0);
    }

    @Test
    public void correctingAnotherEntryDoesNotBringTheOldMoneyBack() throws IOException {
        UUID bad = UUID.randomUUID();
        file("balances:\n  " + from + ": 700\n  " + bad + ": much\n");
        BuiltInEconomy e = open();
        assertTrue(e.move(from, to));
        e.reload();
        e.save();
        assertEquals(700, open().balance(player(to)), 0);
        assertEquals(0, open().balance(player(from)), 0);
        assertEquals("closed", open().problem(player(bad)));
    }

    @Test
    public void anUnreadableEntryIsNeitherMovedNorOverwritten() throws IOException {
        file("balances:\n  " + from + ": much\n  " + to + ": 5\n");
        assertFalse(open().move(from, to));
        assertEquals("closed", open().problem(player(from)));
        file("balances:\n  " + from + ": 5\n  " + to + ": much\n");
        assertFalse(open().move(from, to));
        assertEquals(5, open().balance(player(from)), 0);
    }

    @Test
    public void theSameIdKeepsItsMoney() throws IOException {
        file("balances:\n  " + from + ": 5\n");
        BuiltInEconomy e = open();
        assertFalse(e.move(from, from));
        assertEquals(5, e.balance(player(from)), 0);
    }

    /** Killed between the money and the statistics: the next join repeats the whole move. */
    @Test
    public void repeatedAfterACrashAndBackAgain() throws IOException {
        file("balances:\n  " + from + ": 100\n");
        assertTrue(open().move(from, to));
        assertFalse(open().move(from, to));
        assertTrue(open().move(to, from));
        assertEquals(100, open().balance(player(from)), 0);
        assertEquals(0, open().balance(player(to)), 0);
    }
}
