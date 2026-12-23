package me.tearsmilk.trophyfy.combat;

import me.tearsmilk.trophyfy.config.TrophyConfig;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Tracks who is "in combat" for the anti-relog system. Lazy expiry, no tasks. */
public final class CombatTagService {

    private volatile TrophyConfig config;
    private final Map<UUID, Long> taggedUntil = new ConcurrentHashMap<>();

    public CombatTagService(TrophyConfig config) {
        this.config = config;
    }

    public void updateConfig(TrophyConfig config) {
        this.config = config;
    }

    public boolean enabled() {
        return config.combatEnabled;
    }

    /** Put a player into combat (or refresh the timer). */
    public void tag(UUID uuid) {
        if (!config.combatEnabled) {
            return;
        }
        taggedUntil.put(uuid, System.currentTimeMillis() + config.combatTagSeconds * 1000L);
    }

    public boolean isTagged(UUID uuid) {
        if (!config.combatEnabled) {
            return false;
        }
        Long until = taggedUntil.get(uuid);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            taggedUntil.remove(uuid);
            return false;
        }
        return true;
    }

    public long remainingSeconds(UUID uuid) {
        Long until = taggedUntil.get(uuid);
        if (until == null) {
            return 0L;
        }
        long ms = until - System.currentTimeMillis();
        return ms <= 0 ? 0L : (ms + 999L) / 1000L;
    }

    public void clear(UUID uuid) {
        taggedUntil.remove(uuid);
    }

    public boolean isBlockedCommand(String rootCommand) {
        return config.combatDenyCommands && config.combatBlockedCommands.contains(rootCommand.toLowerCase(java.util.Locale.ROOT));
    }
}
