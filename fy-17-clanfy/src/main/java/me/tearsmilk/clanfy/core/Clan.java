package me.tearsmilk.clanfy.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * A clan as it is at this moment; every change makes a new one. No Bukkit.
 *
 * @param members  without the leader, the oldest first
 * @param treasury whole coins
 * @param slots    places for members that were opened on top of those everybody has
 * @param color    the name of the colour in config.yml, "" = the first one
 * @param friendly whether members can hurt each other
 * @param spots    the clan points by their number, from 1
 * @param played   seconds the leader has played since the clan was made, see {@link Book#played}
 */
public record Clan(long id, String name, UUID leader, List<UUID> members, int level, long points, long treasury, int slots, String color, boolean friendly,
                   Map<Integer, Spot> spots, long played, long created) {

    /** A place in a world. */
    public record Spot(String world, double x, double y, double z, float yaw, float pitch) {}

    public Clan {
        members = List.copyOf(members);
        spots = Map.copyOf(spots);
    }

    public boolean has(UUID who) {
        return leader.equals(who) || members.contains(who);
    }

    /** The leader first. */
    public List<UUID> everybody() {
        List<UUID> out = new ArrayList<>(members.size() + 1);
        out.add(leader);
        out.addAll(members);
        return out;
    }

    /** The same clan with something else in it. */
    Clan with(Consumer<Edit> change) {
        Edit e = new Edit(this);
        change.accept(e);
        return new Clan(id, name, e.leader, e.members, e.level, e.points, e.treasury, e.slots, e.color, e.friendly, e.spots, e.played, created);
    }

    static final class Edit {
        UUID leader;
        final List<UUID> members;
        int level;
        long points;
        long treasury;
        int slots;
        String color;
        boolean friendly;
        final Map<Integer, Spot> spots;
        long played;

        private Edit(Clan c) {
            leader = c.leader;
            members = new ArrayList<>(c.members);
            level = c.level;
            points = c.points;
            treasury = c.treasury;
            slots = c.slots;
            color = c.color;
            friendly = c.friendly;
            spots = new TreeMap<>(c.spots);
            played = c.played;
        }
    }
}
