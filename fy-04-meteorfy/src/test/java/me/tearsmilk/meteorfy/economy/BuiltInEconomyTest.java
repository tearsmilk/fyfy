package me.tearsmilk.meteorfy.economy;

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

public class BuiltInEconomyTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[] {OfflinePlayer.class}, (p, m, a) -> id);
    }

    @Test
    public void aBrokenFileIsNeverOverwritten() throws Exception {
        String text = "balances:\n  " + UUID.randomUUID() + ": 500.0\n  : : bad [\n";
        Files.write(new File(dir.getRoot(), "balances.yml").toPath(), text.getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        e.deposit(player(UUID.randomUUID()), 5);
        e.save();
        boolean kept = false;
        for (File f : dir.getRoot().listFiles()) {
            kept |= new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).equals(text);
        }
        assertTrue("the balances of all players are gone", kept);
    }

    @Test
    public void aBalanceThatIsNoNumberIsNotLost() throws Exception {
        UUID bad = UUID.randomUUID();
        UUID good = UUID.randomUUID();
        String text = "balances:\n  " + bad + ": 5O0.0\n  " + good + ": 500.0\n";
        File file = new File(dir.getRoot(), "balances.yml");
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        assertTrue(e.available());
        assertFalse("a reward must wait, not start from zero", e.deposit(player(bad), 5));
        assertFalse(e.withdraw(player(bad), 0));
        assertTrue(e.deposit(player(good), 5));
        e.save();
        assertTrue("the written value is gone", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains(bad + ": 5O0.0"));
        assertEquals(text, new String(Files.readAllBytes(new File(dir.getRoot(), "balances-broken.yml").toPath()), StandardCharsets.UTF_8));
        BuiltInEconomy again = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        assertEquals(505, again.balance(player(good)), 1e-9);
        assertTrue("an admin can set it", again.set(player(bad), 500));
        assertTrue(again.deposit(player(bad), 5));
        assertEquals(505, again.balance(player(bad)), 1e-9);
    }

    @Test
    public void balancesThatAreNoListAreNeverOverwritten() throws Exception {
        File file = new File(dir.getRoot(), "balances.yml");
        Files.write(file.toPath(), "balances: 12\n".getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        e.deposit(player(UUID.randomUUID()), 5);
        e.save();
        assertEquals("balances: 12\n", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void moneySurvivesTheFile() {
        UUID id = UUID.randomUUID();
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        assertTrue(e.deposit(player(id), 12.34));
        e.save();
        assertEquals(12.34, new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger()).balance(player(id)), 1e-9);
    }

    @Test
    public void aRepairedFileIsTakenByReload() throws Exception {
        UUID id = UUID.randomUUID();
        File file = new File(dir.getRoot(), "balances.yml");
        Files.write(file.toPath(), ("balances:\n  " + id + ": 500.0\n  : : bad [\n").getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        assertFalse(e.available());
        assertFalse(e.set(player(id), 5));
        e.reload();
        assertFalse(e.available());
        Files.write(file.toPath(), ("balances:\n  " + id + ": 500.0\n").getBytes(StandardCharsets.UTF_8));
        e.reload();
        assertTrue(e.available());
        assertTrue(e.deposit(player(id), 5));
        e.save();
        assertEquals(505, new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger()).balance(player(id)), 1e-9);
    }

    @Test
    public void aCorrectedEntryIsTakenAndNotOverwritten() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID good = UUID.randomUUID();
        File file = new File(dir.getRoot(), "balances.yml");
        String text = "balances:\n  " + first + ": 5O0.0\n  " + second + ": abc\n  " + good + ": 10.0\n";
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        BuiltInEconomy e = new BuiltInEconomy(dir.getRoot(), Logger.getAnonymousLogger());
        assertTrue(e.deposit(player(good), 1));
        Files.write(file.toPath(), text.replace("5O0", "500").getBytes(StandardCharsets.UTF_8));
        e.save(); // the minute timer, before the admin gets to the reload
        assertEquals(500, e.balance(player(first)), 1e-9);
        assertEquals(11, e.balance(player(good)), 1e-9);
        String now = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertTrue(now, now.contains(first + ": 500.0") && now.contains(second + ": abc") && now.contains(good + ": 11.0"));
        Files.write(file.toPath(), now.replace("abc", "7").getBytes(StandardCharsets.UTF_8));
        e.reload();
        assertTrue(e.deposit(player(second), 1));
        assertEquals(8, e.balance(player(second)), 1e-9);
        assertEquals("the file is older than the memory", 11, e.balance(player(good)), 1e-9);
    }
}
