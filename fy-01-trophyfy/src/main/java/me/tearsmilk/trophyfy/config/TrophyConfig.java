package me.tearsmilk.trophyfy.config;

import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Typed, validated snapshot of config.yml. Rebuilt on reload. */
public final class TrophyConfig {

    public enum WorldsMode { WHITELIST, BLACKLIST }
    public enum KillMode { STEAL, BOUNTY }
    public enum RewardType { MONEY, POINTS, EXP }
    public enum ExpMode { POINTS, LEVELS }
    public enum LogoutPolicy { KEEP, DROP }

    // settings
    public final String language;
    public final int saveIntervalSeconds;

    // hunt
    public final boolean autoStart;
    public final int minPlayers;
    public final int trophies;
    public final int trophiesPerPlayers;
    public final int maxTrophies;
    public final int respawnDelaySeconds;
    public final int roundDurationSeconds;
    public final int restartDelaySeconds;

    // eligibility
    public final WorldsMode worldsMode;
    public final Set<String> worlds;
    public final Set<GameMode> allowGamemodes;
    public final int reselectCooldownSeconds;

    // income
    public final int incomeIntervalSeconds;
    public final double baseAmount;
    public final boolean streakEnabled;
    public final double streakPerInterval;
    public final double streakMaxMultiplier;

    // kill
    public final KillMode killMode;
    public final double rewardOnSteal;
    public final double bountyAmount;

    // reward
    public final RewardType rewardType;
    public final String currencyName;
    public final ExpMode expMode;

    // economy
    public final String economyProvider;

    // logout
    public final LogoutPolicy logoutPolicy;
    public final int logoutGraceSeconds;

    // visual
    public final boolean glow;
    public final boolean bossbarEnabled;
    public final String bossbarColor;
    public final String bossbarStyle;
    public final boolean compassTracking;

    // announce
    public final boolean announceNewBearer;
    public final boolean announceSteal;
    public final boolean announceIncomeActionbar;
    public final boolean announceTitles;

    // sound
    public final boolean soundEnabled;
    public final String soundNewBearer;
    public final String soundSteal;

    public TrophyConfig(FileConfiguration c) {
        this.language = c.getString("settings.language", "ru_ru").toLowerCase(Locale.ROOT).trim();
        this.saveIntervalSeconds = Math.max(30, c.getInt("settings.save-interval-seconds", 300));

        this.autoStart = c.getBoolean("hunt.auto-start", true);
        this.minPlayers = Math.max(1, c.getInt("hunt.min-players", 2));
        this.trophies = Math.max(1, c.getInt("hunt.trophies", 1));
        this.trophiesPerPlayers = Math.max(0, c.getInt("hunt.trophies-per-players", 10));
        this.maxTrophies = Math.max(1, c.getInt("hunt.max-trophies", 5));
        this.respawnDelaySeconds = Math.max(0, c.getInt("hunt.respawn-delay-seconds", 10));
        this.roundDurationSeconds = Math.max(0, c.getInt("hunt.round-duration-seconds", 0));
        this.restartDelaySeconds = Math.max(0, c.getInt("hunt.restart-delay-seconds", 30));

        this.worldsMode = enumOr(WorldsMode.class, c.getString("eligibility.worlds-mode"), WorldsMode.BLACKLIST);
        this.worlds = new java.util.HashSet<>(c.getStringList("eligibility.worlds"));
        this.allowGamemodes = parseGamemodes(c.getStringList("eligibility.allow-gamemodes"));
        this.reselectCooldownSeconds = Math.max(0, c.getInt("eligibility.reselect-cooldown-seconds", 120));

        this.incomeIntervalSeconds = Math.max(1, c.getInt("income.interval-seconds", 15));
        this.baseAmount = Math.max(0D, c.getDouble("income.base-amount", 25.0));
        this.streakEnabled = c.getBoolean("income.streak.enabled", true);
        this.streakPerInterval = Math.max(0D, c.getDouble("income.streak.per-interval-bonus", 0.1));
        this.streakMaxMultiplier = Math.max(1D, c.getDouble("income.streak.max-multiplier", 3.0));

        this.killMode = enumOr(KillMode.class, c.getString("kill.mode"), KillMode.STEAL);
        this.rewardOnSteal = Math.max(0D, c.getDouble("kill.reward-on-steal", 100.0));
        this.bountyAmount = Math.max(0D, c.getDouble("kill.bounty-amount", 150.0));

        this.rewardType = enumOr(RewardType.class, c.getString("reward.type"), RewardType.MONEY);
        this.currencyName = c.getString("reward.currency-name", "$");
        this.expMode = enumOr(ExpMode.class, c.getString("reward.exp-mode"), ExpMode.POINTS);

        this.economyProvider = c.getString("economy.provider", "auto").toLowerCase(Locale.ROOT).trim();

        this.logoutPolicy = enumOr(LogoutPolicy.class, c.getString("logout.on-bearer-logout"), LogoutPolicy.DROP);
        this.logoutGraceSeconds = Math.max(0, c.getInt("logout.grace-seconds", 0));

        this.glow = c.getBoolean("visual.glow", true);
        this.bossbarEnabled = c.getBoolean("visual.bossbar.enabled", true);
        this.bossbarColor = c.getString("visual.bossbar.color", "YELLOW");
        this.bossbarStyle = c.getString("visual.bossbar.style", "SOLID");
        this.compassTracking = c.getBoolean("visual.compass-tracking", true);

        this.announceNewBearer = c.getBoolean("announce.new-bearer", true);
        this.announceSteal = c.getBoolean("announce.steal", true);
        this.announceIncomeActionbar = c.getBoolean("announce.income-actionbar", true);
        this.announceTitles = c.getBoolean("announce.titles", true);

        this.soundEnabled = c.getBoolean("sound.enabled", true);
        this.soundNewBearer = c.getString("sound.new-bearer", "ENTITY_PLAYER_LEVELUP");
        this.soundSteal = c.getString("sound.steal", "ENTITY_ENDER_DRAGON_GROWL");
    }

    public long incomeIntervalTicks() {
        return incomeIntervalSeconds * 20L;
    }

    private static Set<GameMode> parseGamemodes(List<String> names) {
        List<GameMode> list = new ArrayList<>();
        for (String name : names) {
            try {
                list.add(GameMode.valueOf(name.toUpperCase(Locale.ROOT).trim()));
            } catch (IllegalArgumentException ignored) {
                // skip unknown game-mode name
            }
        }
        if (list.isEmpty()) {
            list.add(GameMode.SURVIVAL);
            list.add(GameMode.ADVENTURE);
        }
        return EnumSet.copyOf(list);
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, String value, E fallback) {
        if (value == null) return fallback;
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT).trim());
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }
}
