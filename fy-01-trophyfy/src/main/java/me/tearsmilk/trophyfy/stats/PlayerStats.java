package me.tearsmilk.trophyfy.stats;

import java.util.UUID;

/** Per-player records. {@code roundEarned} is in-memory only (reset each round). */
public final class PlayerStats {

    private final UUID uuid;
    private String name;

    private double totalEarned;
    private int steals;
    private int timesBearer;
    private long longestHoldSeconds;

    private double roundEarned;

    public PlayerStats(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        if (name != null) {
            this.name = name;
        }
    }

    public double totalEarned() {
        return totalEarned;
    }

    public void addEarned(double amount) {
        this.totalEarned += amount;
        this.roundEarned += amount;
    }

    public int steals() {
        return steals;
    }

    public void addSteal() {
        this.steals++;
    }

    public int timesBearer() {
        return timesBearer;
    }

    public void addBearer() {
        this.timesBearer++;
    }

    public long longestHoldSeconds() {
        return longestHoldSeconds;
    }

    public void recordHold(long seconds) {
        if (seconds > longestHoldSeconds) {
            longestHoldSeconds = seconds;
        }
    }

    public double roundEarned() {
        return roundEarned;
    }

    public void resetRound() {
        this.roundEarned = 0D;
    }

    // --- persistence helpers ---

    public void loadPersisted(double totalEarned, int steals, int timesBearer, long longestHold) {
        this.totalEarned = totalEarned;
        this.steals = steals;
        this.timesBearer = timesBearer;
        this.longestHoldSeconds = longestHold;
    }

    /** The same player under his old id. */
    void add(PlayerStats old) {
        name(old.name);
        totalEarned += old.totalEarned;
        roundEarned += old.roundEarned;
        steals += old.steals;
        timesBearer += old.timesBearer;
        longestHoldSeconds = Math.max(longestHoldSeconds, old.longestHoldSeconds);
    }
}
