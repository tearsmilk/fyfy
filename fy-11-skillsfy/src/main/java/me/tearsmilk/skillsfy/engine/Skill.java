package me.tearsmilk.skillsfy.engine;

import java.util.List;
import java.util.Map;

/** A skill of skills.yml. Never changes; after a reload there are new ones. */
public final class Skill {

    public final String id;
    /** Raw text with colours as in the file. */
    public final String name;
    public final List<String> description;
    /** A line for util.Items. */
    public final String icon;
    /** "#RRGGBB" */
    public final String color;
    public final String colorTo;
    public final int maxLevel;
    /** Points come with every such level. */
    public final int pointsEvery;
    public final int points;
    final Map<Source.Type, List<Source>> sources;
    /** XP of all the levels up to this one: total[0] = 0. */
    private final double[] total;

    Skill(String id, String name, List<String> description, String icon, String color, String colorTo, int pointsEvery, int points,
          Map<Source.Type, List<Source>> sources, double[] steps) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.color = color;
        this.colorTo = colorTo;
        this.maxLevel = steps.length;
        this.pointsEvery = pointsEvery;
        this.points = points;
        this.sources = sources;
        this.total = new double[steps.length + 1];
        for (int i = 0; i < steps.length; i++) {
            total[i + 1] = total[i] + steps[i];
        }
    }

    /** The level this much XP makes. */
    public int level(double xp) {
        int low = 0;
        int high = maxLevel;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (total[mid] <= xp + 1e-6) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }

    /** All the XP needed for a level. */
    public double total(int level) {
        return total[Math.max(0, Math.min(maxLevel, level))];
    }

    /** XP of the level he is in now. */
    public double inLevel(double xp) {
        return Math.max(0, xp - total(level(xp)));
    }

    /** XP from this level to the next one, 0 at the last. */
    public double needed(int level) {
        return level >= maxLevel ? 0 : total[level + 1] - total[level];
    }

    /** From 0 to 1: how full the bar is; 1 at the last level. */
    public double progress(double xp) {
        double needed = needed(level(xp));
        return needed <= 0 ? 1 : Math.min(1, inLevel(xp) / needed);
    }

    /** Points for the levels after "from" up to "to". */
    public int points(int from, int to) {
        return pointsEvery <= 0 || to <= from ? 0 : (to / pointsEvery - from / pointsEvery) * points;
    }
}
