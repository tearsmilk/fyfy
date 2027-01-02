package me.tearsmilk.minesfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * The money of StartyFy (also of a build of it under another name) through its MoneyApi: on a server without Vault this
 * is the money /balance shows. By reflection, StartyFy is not needed to build or run.
 */
public final class StartyEconomy implements Economy {

    /** Kept apart so that a copy of the code does not change it. */
    static final String API = "me.tearsmilk.startyfy" + ".api.";

    @Override
    public String id() {
        return "startyfy";
    }

    private static Object money() throws ReflectiveOperationException {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy"); // a build under another name answers to this one too
        if (owner == null || !owner.isEnabled()) {
            throw new ClassNotFoundException("StartyFy");
        }
        return Class.forName(API + "StartyApi", true, owner.getClass().getClassLoader()).getMethod("money").invoke(null);
    }

    private static Object ask(String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Object money = money();
        return money.getClass().getClassLoader().loadClass(API + "MoneyApi").getMethod(method, types).invoke(money, args);
    }

    @Override
    public boolean available() {
        try {
            return (Boolean) ask("available", new Class<?>[0]);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false; // an older StartyFy has no money for others
        }
    }

    @Override
    public double balance(OfflinePlayer player) {
        try {
            return (Double) ask("balance", new Class<?>[] {UUID.class}, player.getUniqueId());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return Double.NaN;
        }
    }

    private static boolean change(String method, OfflinePlayer player, double amount) {
        try {
            return (Boolean) ask(method, new Class<?>[] {UUID.class, double.class, String.class}, player.getUniqueId(), amount, "MinesFy");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        return change("take", player, amount);
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        return change("give", player, amount);
    }

    @Override
    public boolean whole() {
        try {
            return (Boolean) ask("whole", new Class<?>[0]);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }
}
