package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/**
 * Pays through CMI's own economy by reflection. CMI also registers a Vault
 * economy, so this is mainly useful on servers that run CMI without Vault.
 * The API surface varies between CMI builds, so each step is best-effort.
 */
public final class CmiProvider implements EconomyProvider {

    private Object playerManager;
    private Method getUser;      // getUser(Player) -> CMIUser
    private Boolean resolved;

    @Override
    public String id() {
        return "cmi";
    }

    @Override
    public boolean isAvailable() {
        if (resolved != null) {
            return resolved;
        }
        if (Bukkit.getPluginManager().getPlugin("CMI") == null) {
            return resolved = false;
        }
        try {
            Class<?> cmiClass = Class.forName("com.Zrips.CMI.CMI");
            Object cmi = cmiClass.getMethod("getInstance").invoke(null);
            this.playerManager = cmi.getClass().getMethod("getPlayerManager").invoke(cmi);
            this.getUser = playerManager.getClass().getMethod("getUser", Player.class);
            return resolved = true;
        } catch (Throwable t) {
            return resolved = false;
        }
    }

    @Override
    public void deposit(Player player, double amount) {
        if (!isAvailable() || amount <= 0D) {
            return;
        }
        try {
            Object user = getUser.invoke(playerManager, player);
            if (user == null) {
                return;
            }
            // Preferred: a direct deposit(double) method.
            try {
                Method deposit = user.getClass().getMethod("deposit", double.class);
                deposit.invoke(user, amount);
                return;
            } catch (NoSuchMethodException ignored) {
                // fall through to balance get/set
            }
            Method getBalance = user.getClass().getMethod("getBalance");
            Method setBalance = user.getClass().getMethod("setBalance", double.class);
            double current = ((Number) getBalance.invoke(user)).doubleValue();
            setBalance.invoke(user, current + amount);
        } catch (Throwable ignored) {
            // CMI build without a recognised balance API; skip silently
        }
    }
}
