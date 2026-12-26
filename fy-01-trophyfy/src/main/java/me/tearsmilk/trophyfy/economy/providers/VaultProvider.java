package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;

/** Pays through any Vault-registered economy (reflection, no compile dep). */
public final class VaultProvider implements EconomyProvider {

    private Object economy;       // net.milkbowl.vault.economy.Economy instance
    private Method depositPlayer; // depositPlayer(OfflinePlayer, double)

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public boolean isAvailable() {
        if (economy != null) {
            return true;
        }
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        try {
            Class<?> econClass = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(econClass);
            if (rsp == null || rsp.getProvider() == null) {
                return false;
            }
            Object provider = rsp.getProvider();
            Class<?> offlinePlayer = Class.forName("org.bukkit.OfflinePlayer");
            this.depositPlayer = provider.getClass().getMethod("depositPlayer", offlinePlayer, double.class);
            this.economy = provider;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void deposit(Player player, double amount) {
        if (!isAvailable() || amount <= 0D) {
            return;
        }
        try {
            depositPlayer.invoke(economy, player, amount);
        } catch (Throwable ignored) {
            // economy plugin threw; nothing we can safely do here
        }
    }
}
