package me.tearsmilk.systematic.money;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;

/** Any economy that is registered in Vault. Looked up every time: it may register late. */
public final class VaultBank implements Bank {

    private static Object provider() throws ClassNotFoundException {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return null;
        }
        RegisteredServiceProvider<?> found = Bukkit.getServicesManager().getRegistration(Class.forName("net.milkbowl.vault.economy.Economy"));
        return found == null ? null : found.getProvider();
    }

    private static Object ask(String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        return Class.forName("net.milkbowl.vault.economy.Economy").getMethod(method, types).invoke(provider(), args);
    }

    private static boolean change(String method, UUID player, double sum) {
        try {
            Object answer = ask(method, new Class<?>[] {OfflinePlayer.class, double.class}, Bukkit.getOfflinePlayer(player), sum);
            return (Boolean) answer.getClass().getMethod("transactionSuccess").invoke(answer);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public boolean available() {
        try {
            return provider() != null;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    @Override
    public double balance(UUID player) {
        try {
            return (Double) ask("getBalance", new Class<?>[] {OfflinePlayer.class}, Bukkit.getOfflinePlayer(player));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return Double.NaN;
        }
    }

    @Override
    public boolean take(UUID player, double sum) {
        return balance(player) >= sum && change("withdrawPlayer", player, sum);
    }

    @Override
    public boolean give(UUID player, double sum) {
        return change("depositPlayer", player, sum);
    }

    @Override
    public boolean whole() {
        try {
            return (Integer) ask("fractionalDigits", new Class<?>[0]) == 0;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }
}
