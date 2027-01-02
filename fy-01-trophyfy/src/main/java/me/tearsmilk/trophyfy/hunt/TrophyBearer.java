package me.tearsmilk.trophyfy.hunt;

import org.bukkit.boss.BossBar;

import java.util.UUID;

/** Live state for one player currently carrying a trophy. */
public final class TrophyBearer {

    private final UUID uuid;
    private final String name;
    private final long acquiredAtMillis;
    private int intervalsHeld;
    private BossBar bossBar;

    public TrophyBearer(UUID uuid, String name, long acquiredAtMillis) {
        this.uuid = uuid;
        this.name = name;
        this.acquiredAtMillis = acquiredAtMillis;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public long heldSeconds() {
        return (System.currentTimeMillis() - acquiredAtMillis) / 1000L;
    }

    public int intervalsHeld() {
        return intervalsHeld;
    }

    public void tickInterval() {
        this.intervalsHeld++;
    }

    public BossBar bossBar() {
        return bossBar;
    }

    public void bossBar(BossBar bossBar) {
        this.bossBar = bossBar;
    }
}
