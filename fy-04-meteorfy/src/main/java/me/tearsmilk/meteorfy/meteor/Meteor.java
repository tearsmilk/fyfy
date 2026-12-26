package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Location;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One event from the search of a place to the restored terrain. */
public final class Meteor {

    public enum State { SEARCHING, COUNTDOWN, FALLING, LANDED, RESTORING, OVER }

    public final long created = System.currentTimeMillis();
    public final String id = Long.toString(created, 36);
    public final MeteorType type;
    /** From the queue, or null for a scheduled or commanded one. */
    public final Order order;
    private volatile State state = State.SEARCHING;
    public volatile Site site;
    public volatile Journal journal;
    volatile Landing landing;
    public volatile int secondsLeft;
    public volatile long hotUntil;
    public volatile long fallDeadline;
    /** Blocks that can still be mined, by {@link Cell#key()}. */
    public final Map<Long, Cell.Kind> blocks = new ConcurrentHashMap<>();
    public volatile int total;
    private final Map<UUID, Integer> miners = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private boolean closing;

    public Meteor(MeteorType type, Order order) {
        this.type = type;
        this.order = order;
    }

    public State state() {
        return state;
    }

    /** The only way to change the state, so that two threads cannot both do the next step. */
    public synchronized boolean move(State from, State to) {
        if (state != from) {
            return false;
        }
        state = to;
        return true;
    }

    /** @return the state it was in */
    public synchronized State end() {
        State was = state;
        state = State.OVER;
        return was;
    }

    public boolean hot() {
        return state == State.LANDED && System.currentTimeMillis() < hotUntil;
    }

    /** Whether terrain rules apply: from the announcement until the ground is back. */
    public boolean guards() {
        State s = state;
        return site != null && s != State.SEARCHING && s != State.OVER;
    }

    /** Whether the crater is (being) placed, so neighbour updates must not touch it. */
    public boolean frozen() {
        State s = state;
        return s == State.FALLING || s == State.LANDED || s == State.RESTORING;
    }

    public Location where() {
        Site s = site;
        return s == null ? null : s.at(1);
    }

    public synchronized void mined(UUID player, String name) {
        miners.merge(player, 1, Integer::sum);
        names.put(player, name);
    }

    /** {name, blocks} of the best miner, or null. */
    public synchronized String[] best() {
        return miners.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(e -> new String[] {names.get(e.getKey()), String.valueOf(e.getValue())}).orElse(null);
    }

    /** True once: when everything is mined the remaining time is cut. */
    public synchronized boolean closeOnce() {
        boolean first = !closing;
        closing = true;
        return first;
    }
}
