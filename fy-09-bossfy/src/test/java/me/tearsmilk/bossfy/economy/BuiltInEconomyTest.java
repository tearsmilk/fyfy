package me.tearsmilk.bossfy.economy;

import me.tearsmilk.bossfy.service.CatalogTest;
import org.bukkit.OfflinePlayer;
import org.junit.BeforeClass;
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

    @BeforeClass
    public static void server() throws Exception {
        CatalogTest.server();
    }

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
}
