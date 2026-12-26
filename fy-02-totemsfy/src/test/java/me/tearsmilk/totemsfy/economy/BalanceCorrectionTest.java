package me.tearsmilk.totemsfy.economy;

import org.bukkit.OfflinePlayer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The admin corrects balances.yml while the server runs. */
public class BalanceCorrectionTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();
    private static final Logger LOG = Logger.getAnonymousLogger();

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[] {OfflinePlayer.class}, (p, m, a) -> id);
    }

    private File write(String text) throws Exception {
        File f = new File(dir.getRoot(), "balances.yml");
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    @Test
    public void aCorrectionMadeWhileRunningIsKept() throws Exception {
        UUID bad = UUID.randomUUID();
        UUID good = UUID.randomUUID();
        String text = "balances:\n  " + bad + ": 5O0.0\n  " + good + ": 1.0\n";
        write(text);
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        File f = write(text.replace("5O0", "500"));
        assertTrue(e.deposit(player(good), 1));
        e.save();
        String now = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertTrue(now, now.contains(bad + ": 500.0") && now.contains(good + ": 2.0"));
        assertEquals(500, e.balance(player(bad)), 1e-9);
        assertEquals("a corrected entry needs no copy", 0, copies().length);
    }

    @Test
    public void reloadOpensARepairedFile() throws Exception {
        UUID id = UUID.randomUUID();
        write("balances:\n  " + id + ": 500.0\n  : : bad [\n");
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertFalse(e.available());
        write("balances:\n  " + id + ": 500.0\n");
        e.reload();
        assertTrue(e.available());
        assertTrue(e.withdraw(player(id), 100));
        assertEquals(400, e.balance(player(id)), 1e-9);
    }

    private File[] copies() {
        return dir.getRoot().listFiles((d, n) -> n.startsWith("balances-edited-"));
    }

    private String text(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private void edited(String edit, boolean reload, int copies) throws Exception {
        UUID a = new UUID(1, 1);
        UUID b = new UUID(2, 2);
        for (File f : copies()) {
            assertTrue(f.delete());
        }
        write("balances:\n  " + a + ": 10.0\n  " + b + ": 1.0\n");
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        File f = write(edit);
        if (reload) {
            e.reload();
        } else {
            assertTrue(e.deposit(player(b), 0));
        }
        e.save();
        assertEquals(copies, copies().length);
        if (copies > 0) {
            assertEquals(edit, text(copies()[0]));
        }
        assertTrue(text(f), text(f).contains(a + ": 10.0") && text(f).contains(b + ": 1.0"));
        assertTrue(e.deposit(player(b), 1));
        e.save(); // the own writing is no edit
        assertEquals(copies, copies().length);
    }

    @Test
    public void anEditThatIsReplacedIsKeptAsACopy() throws Exception {
        String good = "balances:\n  " + new UUID(1, 1) + ": 500.0\n  " + new UUID(2, 2) + ": 1.0\n";
        edited(good, false, 1);
        edited(good, true, 1);
        edited(good + "  : : bad [\n", false, 1);
        edited(good + "  : : bad [\n", true, 1);
        edited("balances:\n  " + new UUID(1, 1) + ": 10.0\n", false, 1);
        edited("# a note\nbalances:\n  " + new UUID(1, 1) + ": 10.0\n  " + new UUID(2, 2) + ": 1.0\n", false, 0);
    }

    @Test
    public void balancesThatCannotBeReadAreNotWrittenOver() throws Exception {
        UUID a = new UUID(1, 1);
        File f = write("balances:\n  " + a + ": 10.0\n");
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        File away = new File(dir.getRoot(), "away");
        assertTrue(f.renameTo(away) && f.mkdir());
        assertTrue(e.deposit(player(a), 1));
        e.save();
        assertTrue(f.isDirectory() && f.delete() && away.renameTo(f));
        e.save();
        assertTrue(text(f), text(f).contains(a + ": 11.0"));
    }

    /** The player got the id of his licence. */
    @Test
    public void theMoneyFollowsToANewIdOnce() throws Exception {
        UUID old = UUID.randomUUID();
        UUID now = UUID.randomUUID();
        String before = "balances:\n  " + old + ": 100.25\n  " + now + ": 7.5\n";
        File f = write(before);
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertTrue(e.move(old, now));
        assertFalse("nothing is left to move", e.move(old, now));
        assertEquals(107.75, new BuiltInEconomy(dir.getRoot(), LOG).balance(player(now)), 1e-9);
        assertFalse(text(f), text(f).contains(old.toString()));
        write(before); // the server died before the file was written: the same again gives the same
        e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertTrue(e.move(old, now));
        assertEquals(107.75, e.balance(player(now)), 1e-9);
        assertTrue("and back", e.move(now, old));
        e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertEquals(107.75, e.balance(player(old)), 1e-9);
        assertEquals(0, e.balance(player(now)), 1e-9);
    }

    @Test
    public void aMoveThatCannotBeWrittenIsNotUndoneByTheOldFile() throws Exception {
        UUID old = UUID.randomUUID();
        UUID now = UUID.randomUUID();
        write("balances:\n  " + old + ": 100.0\n");
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        File tmp = new File(dir.getRoot(), "balances.yml.tmp");
        assertTrue(tmp.mkdir()); // the write fails
        e.move(old, now);
        e.save();
        assertTrue(tmp.delete());
        write("balances:\n  " + old + ": 100.0\n# seen by the admin\n");
        e.save();
        e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertEquals(100, e.balance(player(now)), 1e-9);
        assertEquals(0, e.balance(player(old)), 1e-9);
    }

    @Test
    public void nothingMovesOntoAnEntryThatCannotBeRead() throws Exception {
        UUID old = UUID.randomUUID();
        UUID now = UUID.randomUUID();
        write("balances:\n  " + old + ": 100.0\n  " + now + ": 5O0.0\n");
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), LOG);
        assertFalse(e.move(old, now));
        assertEquals(100, e.balance(player(old)), 1e-9);
        assertFalse("the other way round neither", e.move(now, old));
    }
}
