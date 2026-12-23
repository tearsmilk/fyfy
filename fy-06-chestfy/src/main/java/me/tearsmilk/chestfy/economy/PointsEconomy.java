package me.tearsmilk.chestfy.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.InvocationTargetException;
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
            return 0D;
        }
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        double points = Math.ceil(amount);
        return points <= Integer.MAX_VALUE && balance(player) >= points && change("take", player, (int) points);
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        try {
            return change("give", player, (int) Math.floor(amount));
        } catch (UnknownPaymentException e) {
            return false;
        }
    }

    private boolean change(String method, OfflinePlayer player, int points) {
        try {
            Object api = api();
            return (Boolean) api.getClass().getMethod(method, UUID.class, int.class).invoke(api, player.getUniqueId(), points);
        } catch (InvocationTargetException e) {
            throw new UnknownPaymentException(e);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public boolean whole() {
        return true;
    }
}
