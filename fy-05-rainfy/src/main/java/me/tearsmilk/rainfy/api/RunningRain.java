package me.tearsmilk.rainfy.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.UUID;

/** One rain that was announced or is falling. Safe to read from any thread. */
public interface RunningRain {

    /** File name in rains/ without .yml. */
    String id();

    /** Coloured name. */
    String name();

    /** "common", "rare", "epic", "mythic", "legendary". */
    String rarity();

    /** The zone as it was written: global, world:x, region:x or an id from zones.yml. */
    String zone();

    /** Name of the zone for people. */
    String zoneName();

    boolean contains(Location location);

    /** False during the countdown and after the end. */
    boolean running();

    boolean ended();

    /** Seconds until the start while announced, until the end while running. */
    int secondsLeft();

    int durationSeconds();

    /** Players the rain works for right now. */
    Collection<Player> players();

    boolean has(Player player);

    /** Name of the player who bought it, or null. */
    String buyer();

    int score(UUID player);

    void addScore(UUID player, int points);

    /** A place for effects to keep their own numbers and objects until the end of this rain. */
    java.util.concurrent.ConcurrentMap<String, Object> data();
}
