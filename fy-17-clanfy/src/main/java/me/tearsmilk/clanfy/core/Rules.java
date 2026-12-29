package me.tearsmilk.clanfy.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The numbers of config.yml.
 *
 * @param levels     what the next level costs, the first is for level 2
 * @param pointStep  a point costs so much more with every level
 * @param slots      members everybody can have
 * @param extraSlots how many more places can be opened
 * @param deputies   how many deputies a clan can have
 * @param rights     what a role may do besides the leader, who may do everything
 * @param spotHours  hours the leader has to play for each clan point
 */
public record Rules(int nameLeast, int nameMost, long price, List<Need> levels, long pointPrice, long pointStep, int slots, int extraSlots, long slotPrice, List<Double> spotHours,
                    int deputies, Map<Clan.Role, Set<Right>> rights) {

    /** What the leader can leave to others. Ending the clan, passing it on, choosing deputies and the colour are always his. */
    public enum Right { INVITE, KICK, POINTS, SPEND, WITHDRAW, PVP }

    /** What a level costs. */
    public record Need(long points, long coins) {}

    public Rules {
        levels = List.copyOf(levels);
        spotHours = List.copyOf(spotHours);
        rights = Map.copyOf(rights);
    }

    /** @param role null = none */
    public boolean may(Clan.Role role, Right what) {
        return role == Clan.Role.LEADER || role != null && rights.getOrDefault(role, Set.of()).contains(what);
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
