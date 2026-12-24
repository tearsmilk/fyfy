package me.tearsmilk.buyerfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

/** PlayerPoints. */
public final class PointsEconomy implements Economy {

    @Override
    public String id() {
        return "playerpoints";
    }

    private Object api() {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlayerPoints")) {
            return null;
        }
        try {
            Object instance = Class.forName("org.black_ixx.playerpoints.PlayerPoints").getMethod("getInstance").invoke(null);
            return instance.getClass().getMethod("getAPI").invoke(instance);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public boolean available() {
        return api() != null;
    }

    @Override
    public double balance(OfflinePlayer player) {
        try {
            Object api = api();
            return (Integer) api.getClass().getMethod("look", UUID.class).invoke(api, player.getUniqueId());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Double.NaN; // unknown is not the same as nothing
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        int points = (int) Math.ceil(amount);
        return balance(player) >= points && change("take", player, points);
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        return change("give", player, (int) Math.floor(amount));
    }

    private boolean change(String method, OfflinePlayer player, int points) {
        try {
            Object api = api();
            return (Boolean) api.getClass().getMethod(method, UUID.class, int.class).invoke(api, player.getUniqueId(), points);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean whole() {
        return true;
    }
}
