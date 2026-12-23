package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.api.RunningRain;
import me.tearsmilk.rainfy.zone.Zone;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/** A rain that was announced or is falling. The clock belongs to {@link RainService}. */
public final class ActiveRain implements RunningRain {

    enum Phase { ANNOUNCED, RUNNING, ENDED }

    final Rain rain;
    final Zone zone;
    final int duration;
    /** The paid order this rain came from, or null. */
    final QueuedRain order;
    /** Who started it, may be null. */
    final String starter;

    volatile Phase phase = Phase.ANNOUNCED;
    /** Ticks: until the start while announced, since the start while running. */
    volatile int countdown;
    volatile int age;
    /** Indexes of on-phase blocks that have already run. Global thread only. */
    final Set<Integer> phasesDone = new HashSet<>();
    boolean startActionsDone;

    final Set<UUID> inside = ConcurrentHashMap.newKeySet();
    /** Who was inside at the end, for actions of on-end that run later. */
    volatile List<UUID> last = java.util.Collections.emptyList();
    /** Age when an on-player-wet or on-player-sheltered block last ran. Kept here: leaving and coming back does not start it anew. */
    final Map<UUID, Map<Block, Integer>> ran = new ConcurrentHashMap<>();
    /** Age when a player came in for the first time. */
    final Map<UUID, Integer> entered = new ConcurrentHashMap<>();
    final Set<Drop> drops = ConcurrentHashMap.newKeySet();
    final Map<UUID, AtomicInteger> dropsOf = new ConcurrentHashMap<>();
    final Map<UUID, AtomicInteger> pickups = new ConcurrentHashMap<>();
    final Map<UUID, Integer> scores = new ConcurrentHashMap<>();
    /** Names for the top: a player may have left. */
    final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** Uses and next allowed time of steps with "limit" and "cooldown". */
    private final Map<String, long[]> uses = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Object> data = new ConcurrentHashMap<>();
    private final String name;

    ActiveRain(Rain rain, Zone zone, int duration, int countdown, QueuedRain order, String starter) {
        this.rain = rain;
        this.zone = zone;
        this.duration = duration;
        this.countdown = countdown;
        this.order = order;
        this.starter = starter;
        this.name = Rains.name(rain);
    }

    public Rain rain() {
        return rain;
    }

    @Override
    public String id() {
        return rain.id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String rarity() {
        return rain.rarity.key();
    }

    @Override
    public String zone() {
        return zone.id;
    }

    @Override
    public String zoneName() {
        return zone.name;
    }

    @Override
    public boolean contains(Location location) {
        return zone.contains(location);
    }

    @Override
    public boolean running() {
        return phase == Phase.RUNNING;
    }

    @Override
    public boolean ended() {
        return phase == Phase.ENDED;
    }

    @Override
    public int secondsLeft() {
        int ticks = phase == Phase.ANNOUNCED ? countdown : phase == Phase.RUNNING ? duration - age : 0;
        return (Math.max(0, ticks) + 19) / 20;
    }

    @Override
    public int durationSeconds() {
        return duration / 20;
    }

    @Override
    public Collection<Player> players() {
        return online(inside);
    }

    /** The same, but after the end those who saw it. */
    public Collection<Player> crowd() {
        return online(ended() ? last : inside);
    }

    private static Collection<Player> online(Collection<UUID> ids) {
        List<Player> out = new ArrayList<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    @Override
    public boolean has(Player player) {
        return inside.contains(player.getUniqueId());
    }

    @Override
    public String buyer() {
        return order == null ? null : order.buyerName;
    }

    @Override
    public int score(UUID player) {
        return scores.getOrDefault(player, 0);
    }

    @Override
    public void addScore(UUID player, int points) {
        if (points != 0) {
            scores.merge(player, points, Integer::sum);
        }
    }

    @Override
    public ConcurrentMap<String, Object> data() {
        return data;
    }

    /** @return ids with a positive score, the best first */
    public List<UUID> top() {
        List<UUID> out = new ArrayList<>();
        Map<UUID, Integer> now = new java.util.HashMap<>(scores);
        for (Map.Entry<UUID, Integer> e : now.entrySet()) {
            if (e.getValue() > 0) {
                out.add(e.getKey());
            }
        }
        out.sort((a, b) -> now.get(a).equals(now.get(b)) ? a.compareTo(b) : now.get(b) - now.get(a));
        return out;
    }

    public String nameOf(UUID player) {
        return names.getOrDefault(player, "?");
    }

    int dropCount(UUID owner) {
        AtomicInteger n = dropsOf.get(owner);
        return n == null ? 0 : n.get();
    }

    /** Whether a step with a cooldown (ticks) or limit may run now for this key; counts the use. */
    public boolean permit(String key, int cooldown, int limit) {
        boolean[] ok = new boolean[1];
        long now = System.nanoTime();
        uses.compute(key, (k, old) -> {
            long[] u = old == null ? new long[] {0, now} : old;
            if ((limit <= 0 || u[0] < limit) && now - u[1] >= 0) {
                ok[0] = true;
                return new long[] {u[0] + 1, now + cooldown * 50_000_000L};
            }
            return u;
        });
        return ok[0];
    }
}
