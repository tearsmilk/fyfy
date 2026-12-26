package me.tearsmilk.chestfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;

/** Any economy registered in Vault. The provider is looked up per call: it may register late. */
public final class VaultEconomy implements Economy {

    private volatile Class<?> type; // set last: the methods below are ready when it is
    private Method balance;
    private Method withdraw;
    private Method deposit;
    private Method success;

    @Override
    public String id() {
        return "vault";
    }

    private Object provider() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return null;
        }
        try {
            if (type == null) {
                Class<?> found = Class.forName("net.milkbowl.vault.economy.Economy");
                balance = found.getMethod("getBalance", OfflinePlayer.class);
                withdraw = found.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
                deposit = found.getMethod("depositPlayer", OfflinePlayer.class, double.class);
                success = withdraw.getReturnType().getMethod("transactionSuccess");
                type = found;
            }
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(type);
            return rsp == null ? null : rsp.getProvider();
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    @Override
    public boolean available() {
        return provider() != null;
    }

    @Override
    public double balance(OfflinePlayer player) {
        try {
            return (Double) balance.invoke(provider(), player);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0D;
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        return available() && balance(player) >= amount && run(withdraw, player, amount);
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        try {
            return available() && run(deposit, player, amount);
        } catch (UnknownPaymentException e) {
            return false;
        }
    }

    private boolean run(Method method, OfflinePlayer player, double amount) {
        try {
            return (Boolean) success.invoke(method.invoke(provider(), player, amount));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Bukkit.getLogger().warning("[ChestFy] The economy plugin failed on " + method.getName() + " " + amount + " for "
                    + player.getName() + ", check the balance: " + (e.getCause() == null ? e : e.getCause()));
            throw new UnknownPaymentException(e);
        }
    }
}
