package me.tearsmilk.trophyfy.hunt;

import me.tearsmilk.trophyfy.config.TrophyConfig;
import me.tearsmilk.trophyfy.region.RegionService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** Decides who may be chosen as a trophy bearer and picks random candidates. */
public final class EligibilityService {

    public static final String PERMISSION = "trophyfy.eligible";

    private TrophyConfig config;
    private final Predicate<UUID> isBearer;
    private final RegionService region;
    private final Map<UUID, Long> reselectCooldown = new ConcurrentHashMap<>();

    public EligibilityService(TrophyConfig config, Predicate<UUID> isBearer, RegionService region) {
        this.config = config;
        this.isBearer = isBearer;
        this.region = region;
    }

    public void updateConfig(TrophyConfig config) {
        this.config = config;
    }

    public boolean isEligible(Player player) {
        if (player == null || !player.isOnline() || player.isDead()) {
            return false;
        }
        if (!player.hasPermission(PERMISSION)) {
            return false;
        }
        if (!config.allowGamemodes.contains(player.getGameMode())) {
            return false;
        }
        if (!isWorldAllowed(player.getWorld().getName())) {
            return false;
        }
        if (isOnCooldown(player.getUniqueId())) {
            return false;
        }
        if (region.enabled() && !region.isInside(player.getLocation())) {
            return false;
        }
        return !isBearer.test(player.getUniqueId());
    }

    public boolean isWorldAllowed(String worldName) {
        boolean listed = config.worlds.contains(worldName);
        return config.worldsMode == TrophyConfig.WorldsMode.WHITELIST ? listed : !listed;
    }

    public List<Player> eligiblePlayers() {
        List<Player> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isEligible(p)) {
                out.add(p);
            }
        }
        return out;
    }

    /** Pick up to {@code count} distinct eligible players at random. */
    public List<Player> pickRandom(int count) {
        List<Player> pool = eligiblePlayers();
        Collections.shuffle(pool);
        if (pool.size() > count) {
            return new ArrayList<>(pool.subList(0, count));
        }
        return pool;
    }

    public void markReselectCooldown(UUID uuid) {
        if (config.reselectCooldownSeconds <= 0) {
            return;
        }
        reselectCooldown.put(uuid, System.currentTimeMillis() + config.reselectCooldownSeconds * 1000L);
    }

    public void clearCooldowns() {
        reselectCooldown.clear();
    }

    /** The player has a new id. */
    public void move(UUID from, UUID to) {
        Long until = reselectCooldown.remove(from);
        if (until != null) {
            reselectCooldown.merge(to, until, Math::max);
        }
    }

    public boolean isOnCooldown(UUID uuid) {
        Long until = reselectCooldown.get(uuid);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            reselectCooldown.remove(uuid);
            return false;
        }
        return true;
    }
}
