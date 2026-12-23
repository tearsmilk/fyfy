package me.tearsmilk.volcanofy.economy;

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
}
