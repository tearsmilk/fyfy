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
}
