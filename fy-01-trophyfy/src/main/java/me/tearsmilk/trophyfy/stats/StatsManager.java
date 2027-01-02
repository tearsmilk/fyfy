package me.tearsmilk.trophyfy.stats;

import org.bukkit.configuration.ConfigurationSection;
import me.tearsmilk.trophyfy.util.SafeFile;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** Holds and persists {@link PlayerStats}, and builds leaderboards. */
public final class StatsManager {

    public enum Category {
        EARNED, STEALS, HOLD;

        public static Category from(String s) {
            if (s == null) return EARNED;
            switch (s.toLowerCase(java.util.Locale.ROOT)) {
                case "steals":
                case "kills":
                    return STEALS;
                case "hold":
                case "time":
                    return HOLD;
                default:
                    return EARNED;
            }
        }
    }

    private final File file;
    private final Logger logger;
    private final Map<UUID, PlayerStats> stats = new ConcurrentHashMap<>();
    /** Entries whose id is no player id. They are written back as they were. */
    private final Map<String, Object> unread = new ConcurrentHashMap<>();

    public StatsManager(File dataFolder, Logger logger) {
        this.file = new File(dataFolder, "stats.yml");
        this.logger = logger;
        load();
    }

    public PlayerStats get(UUID uuid, String name) {
        return stats.computeIfAbsent(uuid, id -> new PlayerStats(id, name));
    }

    public PlayerStats peek(UUID uuid) {
        return stats.get(uuid);
    }

    public List<PlayerStats> top(Category category, int limit) {
        Comparator<PlayerStats> comparator;
        switch (category) {
            case STEALS:
                comparator = Comparator.comparingInt(PlayerStats::steals).reversed();
                break;
            case HOLD:
                comparator = Comparator.comparingLong(PlayerStats::longestHoldSeconds).reversed();
                break;
            case EARNED:
            default:
                comparator = Comparator.comparingDouble(PlayerStats::totalEarned).reversed();
                break;
        }
        return stats.values().stream()
                .sorted(comparator)
                .limit(Math.max(1, limit))
                .collect(Collectors.toList());
    }

    /** Clear per-round totals and return the player who earned most this round. */
    public PlayerStats endRoundAndGetWinner() {
        PlayerStats winner = null;
        for (PlayerStats s : stats.values()) {
            if (s.roundEarned() > 0D && (winner == null || s.roundEarned() > winner.roundEarned())) {
                winner = s;
            }
        }
        PlayerStats snapshotWinner = winner;
        for (PlayerStats s : stats.values()) {
            s.resetRound();
        }
        return snapshotWinner;
    }

    public void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = me.tearsmilk.trophyfy.util.YamlFiles.load(file, logger);
        ConfigurationSection root = yaml.getConfigurationSection("players");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                String base = "players." + key + ".";
                PlayerStats s = new PlayerStats(uuid, yaml.getString(base + "name", key));
                s.loadPersisted(
                        yaml.getDouble(base + "earned", 0D),
                        yaml.getInt(base + "steals", 0),
                        yaml.getInt(base + "times-bearer", 0),
                        yaml.getLong(base + "longest-hold", 0L));
                stats.put(uuid, s);
            } catch (IllegalArgumentException e) {
                unread.put(key, root.get(key));
                logger.warning("stats.yml: \"" + key + "\" is not a player id, the entry is not used and stays in the file.");
            }
        }
    }

    /** The player has a new id: his numbers are added to what is there. */
    public boolean move(UUID from, UUID to) {
        PlayerStats old = stats.remove(from);
        if (old == null) {
            return false;
        }
        get(to, old.name()).add(old);
        save();
        return true;
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        unread.forEach((id, value) -> yaml.set("players." + id, value));
        for (PlayerStats s : new ArrayList<>(stats.values())) {
            String base = "players." + s.uuid() + ".";
            yaml.set(base + "name", s.name());
            yaml.set(base + "earned", s.totalEarned());
            yaml.set(base + "steals", s.steals());
            yaml.set(base + "times-bearer", s.timesBearer());
            yaml.set(base + "longest-hold", s.longestHoldSeconds());
        }
        try {
            SafeFile.write(file, yaml.saveToString());
        } catch (IOException e) {
            logger.warning("Could not save stats.yml: " + e.getMessage());
        }
    }
}
