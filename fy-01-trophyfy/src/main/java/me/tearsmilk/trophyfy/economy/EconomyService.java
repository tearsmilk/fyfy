package me.tearsmilk.trophyfy.economy;

import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.economy.providers.BuiltInProvider;
import me.tearsmilk.trophyfy.economy.providers.CmiProvider;
import me.tearsmilk.trophyfy.economy.providers.ExpProvider;
import me.tearsmilk.trophyfy.economy.providers.PlayerPointsProvider;
import me.tearsmilk.trophyfy.economy.providers.VaultProvider;
import me.tearsmilk.trophyfy.scheduler.SchedulerAdapter;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Locale;
import java.util.logging.Logger;

/** Chooses the active payout backend and routes rewards through it. */
public final class EconomyService {

    private final SchedulerAdapter scheduler;
    private final TrophyConfig config;

    private final VaultProvider vault = new VaultProvider();
    private final CmiProvider cmi = new CmiProvider();
    private final PlayerPointsProvider playerPoints = new PlayerPointsProvider();
    private final BuiltInProvider builtIn;
    private final ExpProvider exp;

    private final Logger logger;
    private volatile EconomyProvider active;
    private boolean usedFallback;

    public EconomyService(TrophyConfig config, SchedulerAdapter scheduler, File dataFolder, Logger logger) {
        this.config = config;
        this.logger = logger;
        this.scheduler = scheduler;
        this.builtIn = new BuiltInProvider(dataFolder, logger);
        this.exp = new ExpProvider(config.expMode);
        this.active = select();
        logger.info("Economy backend: " + active.id()
                + (usedFallback ? " (fell back from a missing economy to experience)" : ""));
    }

    /** Looks for the economy again once all plugins are enabled. */
    public void refresh() {
        usedFallback = false;
        EconomyProvider now = select();
        if (now != active) {
            active = now;
            logger.info("Economy backend: " + active.id());
        }
    }

    private EconomyProvider select() {
        switch (config.rewardType) {
            case EXP:
                return exp;
            case POINTS:
                return playerPoints.isAvailable() ? playerPoints : fallback();
            case MONEY:
            default:
                switch (config.economyProvider) {
                    case "exp":
                        return exp;
                    case "builtin":
                        return builtIn;
                    case "vault":
                        return vault.isAvailable() ? vault : fallback();
                    case "cmi":
                        return cmi.isAvailable() ? cmi : fallback();
                    case "playerpoints":
                        return playerPoints.isAvailable() ? playerPoints : fallback();
                    case "auto":
                    default:
                        if (vault.isAvailable()) return vault;
                        if (cmi.isAvailable()) return cmi;
                        if (playerPoints.isAvailable()) return playerPoints;
                        return builtIn;
                }
        }
    }

    private EconomyProvider fallback() {
        usedFallback = true;
        return exp;
    }

    /** Pay a player, always on the correct thread for the server type. */
    public void reward(Player player, double amount) {
        if (amount <= 0D) {
            return;
        }
        scheduler.runAtEntity(player, () -> active.deposit(player, amount));
    }

    public boolean usedFallback() {
        return usedFallback;
    }

    public String activeId() {
        return active.id();
    }

    public boolean builtInActive() {
        return active == builtIn;
    }

    public BuiltInProvider builtIn() {
        return builtIn;
    }

    /** Suffix shown after amounts in messages ({currency}). */
    public String currencyLabel() {
        if (active == exp) {
            return exp.label();
        }
        if (active == playerPoints) {
            return playerPoints.label();
        }
        return config.currencyName;
    }

    /** Format an amount for display (integer for points/xp, trimmed for money). */
    public String format(double amount) {
        if (active == exp || active == playerPoints) {
            return String.valueOf(Math.round(amount));
        }
        if (amount == Math.rint(amount) && !Double.isInfinite(amount)) {
            return String.format(Locale.US, "%.0f", amount);
        }
        return String.format(Locale.US, "%.2f", amount);
    }
}
