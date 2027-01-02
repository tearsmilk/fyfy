package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.ItemSpec;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** A kind of rain, loaded from rains/id.yml. Immutable after loading. */
public final class Rain {

    public String id;
    /** Raw text; coloured by Rains.name(rain). */
    public String name;
    public List<String> description;
    public Rarity rarity;
    /** Weight among the rains of the same rarity. 0 = never chosen by itself. */
    public double weight;
    /** Range in ticks as written, for example 2m-4m. */
    int minDuration;
    int maxDuration;
    /** Zones it may start in by itself; empty = default-zone of config.yml. */
    public List<String> zones;
    public int minPlayers;
    /** Texts that replace those of the language file: announce, start, end, enter, leave. Missing = default, "" = off. */
    Map<String, String> texts;
    /** Names of registered RainEffects. */
    List<String> effects;

    // what is seen
    /** rain, clear or none */
    String weather;
    /** Ticks of the day, or -1. */
    long time;
    Visual visual;
    BarColor barColor;
    BarStyle barStyle;

    Protection protection;

    // drops
    double rate;
    double radius;
    double height;
    int maxPerPlayer;
    int maxDrops;
    int pickupLimit;
    List<DropType> drops;
    double dropWeight;

    final Map<Trigger, List<Block>> triggers = new EnumMap<>(Trigger.class);

    // shop
    public boolean sold;
    public double price;
    /** default, vault, cmi, playerpoints or builtin. Also used by the money action. */
    public String currency;
    public ItemSpec icon;

    /** Particles around each player under open sky, seen only by that player. */
    static final class Visual {
        org.bukkit.Particle particle;
        int[] color;
        int count;
        double radius;
    }

    public List<Block> blocks(Trigger trigger) {
        List<Block> found = triggers.get(trigger);
        return found == null ? Collections.<Block>emptyList() : found;
    }

    public List<DropType> drops() {
        return drops;
    }

    public int rollDuration() {
        return minDuration >= maxDuration ? minDuration : ThreadLocalRandom.current().nextInt(minDuration, maxDuration + 1);
    }

    public int minDurationSeconds() {
        return minDuration / 20;
    }

    public int maxDurationSeconds() {
        return maxDuration / 20;
    }

    DropType rollDrop() {
        double at = ThreadLocalRandom.current().nextDouble() * dropWeight;
        for (DropType d : drops) {
            at -= d.weight;
            if (at < 0) {
                return d;
            }
        }
        return drops.isEmpty() ? null : drops.get(drops.size() - 1);
    }
}
