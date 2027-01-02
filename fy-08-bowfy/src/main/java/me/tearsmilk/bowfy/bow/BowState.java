package me.tearsmilk.bowfy.bow;

import me.tearsmilk.bowfy.bow.BowType.Stat;

import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** What one particular bow remembers about itself. */
public final class BowState {

    public final BowType type;
    public final String unique;
    public final Set<String> modes = new LinkedHashSet<>();
    public String mode;
    /** Shots left; meaningless for bows without wear. */
    public int left;
    private final Map<Stat, Integer> levels = new EnumMap<>(Stat.class);

    public BowState(BowType type, String unique, Collection<String> modes, String mode, int left) {
        this.type = type;
        this.unique = unique;
        this.modes.addAll(modes);
        this.mode = mode;
        this.left = left;
    }

    /** Never above the maximum in the config, even when that was lowered later. */
    public int level(Stat stat) {
        return Math.max(0, Math.min(type.upgrades.get(stat).max, levels.getOrDefault(stat, 0)));
    }

    public void level(Stat stat, int level) {
        levels.put(stat, level);
    }

    int stored(Stat stat) {
        return levels.getOrDefault(stat, 0);
    }

    private double bonus(Stat stat) {
        return level(stat) * type.upgrades.get(stat).perLevel / 100D;
    }

    public double damage() {
        return type.damage * (1D + bonus(Stat.DAMAGE));
    }

    public double speed() {
        return type.speed * (1D + bonus(Stat.SPEED));
    }

    /** Multiplier of the cooldown: levels make it shorter, but it never gets negative. */
    public double cooldown() {
        return type.cooldown * Math.max(0D, 1D - bonus(Stat.COOLDOWN));
    }

    public boolean spent() {
        return type.wear != BowType.Wear.NONE && left <= 0;
    }
}
