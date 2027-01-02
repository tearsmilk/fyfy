package me.tearsmilk.trophyfy.economy.providers;

import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.economy.EconomyProvider;
import org.bukkit.entity.Player;

/** Pays experience — the universal fallback that needs no other plugin. */
public final class ExpProvider implements EconomyProvider {

    private final TrophyConfig.ExpMode mode;

    public ExpProvider(TrophyConfig.ExpMode mode) {
        this.mode = mode;
    }

    @Override
    public String id() {
        return "exp";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void deposit(Player player, double amount) {
        int value = (int) Math.round(amount);
        if (value <= 0) {
            return;
        }
        if (mode == TrophyConfig.ExpMode.LEVELS) {
            player.giveExpLevels(value);
        } else {
            player.giveExp(value);
        }
    }

    @Override
    public String label() {
        return mode == TrophyConfig.ExpMode.LEVELS ? " lvl" : " xp";
    }
}
