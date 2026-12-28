package me.tearsmilk.clanfy.core;

import java.util.List;

/**
 * The numbers of config.yml.
 *
 * @param levels     what the next level costs, the first is for level 2
 * @param pointStep  a point costs so much more with every level
 * @param slots      members everybody can have
 * @param extraSlots how many more places can be opened
 * @param spotHours  hours the leader has to play for each clan point
 */
public record Rules(int nameLeast, int nameMost, long price, List<Need> levels, long pointPrice, long pointStep, int slots, int extraSlots, long slotPrice, List<Double> spotHours) {

    /** What a level costs. */
    public record Need(long points, long coins) {}

    public Rules {
        levels = List.copyOf(levels);
        spotHours = List.copyOf(spotHours);
    }

    /** Null when there is no higher one. */
    public Need next(int level) {
        return level < 1 || level > levels.size() ? null : levels.get(level - 1);
    }

    public long point(int level) {
        return pointPrice + pointStep * (level - 1);
    }

    /** Places for members, without the leader. */
    public int places(Clan c) {
        return slots + Math.min(extraSlots, c.slots());
    }

    /** Seconds until this clan point can be used; 0 = now. */
    public long wait(int n, long played) {
        return n < 1 || n > spotHours.size() ? Long.MAX_VALUE : Math.max(0, Math.round(spotHours.get(n - 1) * 3600) - played);
    }

    /** After so many seconds nothing is locked any more. */
    public long enough() {
        return Math.round(spotHours.stream().mapToDouble(d -> d).max().orElse(0) * 3600);
    }
}
