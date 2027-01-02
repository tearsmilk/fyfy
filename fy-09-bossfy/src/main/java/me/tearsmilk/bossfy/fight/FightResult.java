package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.DamageLedger;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** How a fight ended. Immutable, made exactly once per fight. */
public final class FightResult {

    public enum Outcome {
        KILLED,
        /** The time ran out, or nobody was in the arena for too long. */
        LEFT,
        /** By an admin, a reload of the server or an error. */
        STOPPED
    }

    /** Unique for every fight ever; use it as the key of payouts. */
    public final String fightId;
    public final Outcome outcome;
    public final BossType boss;
    public final String arena;
    /** Everybody who dealt damage, the biggest first; parts add up to 1. Includes those who left. */
    public final List<DamageLedger.Share> ranking;
    /** Who dealt the last hit, or null when the boss was not killed. */
    public final UUID lastHit;
    public final double maxHealth;
    public final long seconds;
    public final long endedAt;
    public final UUID summoner;

    FightResult(String fightId, Outcome outcome, BossType boss, String arena, List<DamageLedger.Share> ranking, UUID lastHit,
                double maxHealth, long seconds, UUID summoner) {
        this.fightId = fightId;
        this.outcome = outcome;
        this.boss = boss;
        this.arena = arena;
        this.ranking = Collections.unmodifiableList(ranking);
        this.lastHit = lastHit;
        this.maxHealth = maxHealth;
        this.seconds = seconds;
        this.endedAt = System.currentTimeMillis();
        this.summoner = summoner;
    }
}
