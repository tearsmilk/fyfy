package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.boss.BossType;

import java.util.UUID;

/** A wish to fight a boss. Exactly one of spawned() and failed() is called, unless the server dies first. */
public class FightRequest {

    public enum Source { SCHEDULE, COMMAND, CORE, API }

    /** Null: any boss by weight, chosen when the fight begins. */
    public final BossType boss;
    /** Null: any free arena. */
    public final String arena;
    public final Source source;
    public final UUID summoner;
    public final String summonerName;
    /** Seconds before the boss appears, below zero: as in config.yml. */
    public final int countdown;

    public FightRequest(BossType boss, String arena, Source source, UUID summoner, String summonerName, int countdown) {
        this.boss = boss;
        this.arena = arena;
        this.source = source;
        this.summoner = summoner;
        this.summonerName = summonerName;
        this.countdown = countdown;
    }

    /** The boss really stands in the arena. The moment to take a core for good. Thread of the arena. */
    public void spawned(Fight fight) {}

    /**
     * There will be no boss: give the core back. Any thread.
     *
     * @param reason key under "fail." in the messages: no-arena, no-boss, chunks, spawn, stopped, peaceful, error
     */
    public void failed(String reason) {}
}
