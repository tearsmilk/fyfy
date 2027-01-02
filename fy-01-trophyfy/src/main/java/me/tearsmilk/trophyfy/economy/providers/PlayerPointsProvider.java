package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.economy.EconomyProvider;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/** Pays PlayerPoints (integer points) via its API, by reflection. */
public final class PlayerPointsProvider implements EconomyProvider {

    private Object api;    // org.black_ixx.playerpoints.PlayerPointsAPI
    private Method give;   // give(UUID, int)

    @Override
    public String id() {
        return "playerpoints";
    }

    @Override
    public boolean isAvailable() {
        if (api != null) {
            return true;
        }
        if (Bukkit.getPluginManager().getPlugin("PlayerPoints") == null) {
            return false;
        }
        try {
            Class<?> ppClass = Class.forName("org.black_ixx.playerpoints.PlayerPoints");
            Object instance = ppClass.getMethod("getInstance").invoke(null);
            if (instance == null) {
                return false;
            }
            Object apiObject = instance.getClass().getMethod("getAPI").invoke(instance);
            this.give = apiObject.getClass().getMethod("give", java.util.UUID.class, int.class);
            this.api = apiObject;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void deposit(Player player, double amount) {
        int points = (int) Math.round(amount);
        if (!isAvailable() || points <= 0) {
            return;
        }
        try {
            give.invoke(api, player.getUniqueId(), points);
        } catch (Throwable ignored) {
            // ignore API failure
        }
    }

    @Override
    public String label() {
        return " pts";
    }
}
