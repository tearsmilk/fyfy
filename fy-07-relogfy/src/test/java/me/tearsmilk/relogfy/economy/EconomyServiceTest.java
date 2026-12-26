package me.tearsmilk.relogfy.economy;

import org.bukkit.OfflinePlayer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EconomyServiceTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(EconomyServiceTest.class.getClassLoader(), new Class<?>[] {OfflinePlayer.class},
                (proxy, method, args) -> method.getName().equals("getUniqueId") ? id : null);
    }

    @Test
    public void builtInMoneyCannotBeInventedOrLost() {
        OfflinePlayer p = player(UUID.randomUUID());
        BuiltInEconomy eco = new BuiltInEconomy(folder.getRoot(), Logger.getAnonymousLogger());
        eco.startBalance(10);
        assertFalse(eco.withdraw(p, 10.01));
        assertFalse(eco.withdraw(p, -5));
        assertFalse(eco.deposit(p, -5));
        assertFalse(eco.deposit(p, Double.NaN));
        assertFalse(eco.set(p, Double.POSITIVE_INFINITY));
        assertEquals(10, eco.balance(p), 0);
        assertTrue(eco.deposit(p, 2.5));
        assertTrue(eco.withdraw(p, 12));
        eco.save();
        assertEquals(0.5, new BuiltInEconomy(folder.getRoot(), Logger.getAnonymousLogger()).balance(p), 0);
    }

    @Test
    public void names() {
        EconomyService s = new EconomyService(folder.getRoot(), Logger.getAnonymousLogger());
        s.configure("builtin", 0);
        assertEquals("builtin", s.resolve("default").id());
        assertEquals("builtin", s.resolve(null).id());
        assertTrue(s.knows("PlayerPoints") && s.knows("auto") && s.knows(null) && s.knows("default"));
        assertFalse(s.knows("valut"));
        assertNull("a named economy never turns into another one", s.resolve("valut"));
    }
}
