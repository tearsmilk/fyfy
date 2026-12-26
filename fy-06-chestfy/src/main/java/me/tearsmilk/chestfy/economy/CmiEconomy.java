package me.tearsmilk.chestfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;

/**
 * CMI's own economy, for servers that run CMI without Vault. The result of a
 * payment is always verified through the balance, because method signatures and
 * return types differ between CMI builds.
 */
public final class CmiEconomy implements Economy {

    @Override
    public String id() {
        return "cmi";
    }

    private Object user(OfflinePlayer player) throws ReflectiveOperationException {
        Object cmi = Class.forName("com.Zrips.CMI.CMI").getMethod("getInstance").invoke(null);
        Object players = cmi.getClass().getMethod("getPlayerManager").invoke(cmi);
        return players.getClass().getMethod("getUser", UUID.class).invoke(players, player.getUniqueId());
    }

    private static Method method(Object user, String name) throws NoSuchMethodException {
        for (Class<?> arg : new Class<?>[] {double.class, Double.class}) {
            try {
                return user.getClass().getMethod(name, arg);
            } catch (NoSuchMethodException ignored) {
                // try the boxed variant
            }
        }
        throw new NoSuchMethodException(name);
    }

    @Override
    public boolean available() {
        if (!Bukkit.getPluginManager().isPluginEnabled("CMI")) {
            return false;
        }
        try {
            Class<?> user = Class.forName("com.Zrips.CMI.Containers.CMIUser");
            user.getMethod("getBalance");
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    @Override
    public double balance(OfflinePlayer player) {
        try {
            Object user = user(player);
            return ((Number) user.getClass().getMethod("getBalance").invoke(user)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0D;
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        return balance(player) >= amount && change("withdraw", player, amount);
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        try {
            return change("deposit", player, amount);
        } catch (UnknownPaymentException e) {
            return false;
        }
    }

    private boolean change(String name, OfflinePlayer player, double amount) {
        try {
            double before = balance(player);
            Object user = user(player);
            Method change = method(user, name);
            try {
                change.invoke(user, amount);
            } catch (InvocationTargetException e) {
                throw new UnknownPaymentException(e);
            }
            return Math.abs(Math.abs(before - balance(player)) - amount) < 0.011;
        } catch (UnknownPaymentException e) {
            throw e;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
