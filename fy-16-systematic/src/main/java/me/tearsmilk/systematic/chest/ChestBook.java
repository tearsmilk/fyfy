package me.tearsmilk.systematic.chest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Where the special chests stand, whose they are and how much lies in them. The mark in the block itself decides, this is the list of it. No Bukkit. */
public final class ChestBook {

    public record Spot(String world, int x, int y, int z) {}

    /** @param count pebbles in it when somebody closed it last */
    public record Entry(UUID owner, String name, int count) {}

    /** One line of the top. */
    public record Place(UUID owner, String name, int count) {}

    private final Map<Spot, Entry> all = new LinkedHashMap<>();
    private boolean changed;
    private List<Place> top;

    public synchronized void put(Spot at, Entry e) {
        if (!Objects.equals(all.put(at, e), e)) {
            touched();
        }
    }

    public synchronized void remove(Spot at) {
        if (all.remove(at) != null) {
            touched();
        }
    }

    private void touched() {
        changed = true;
        top = null;
    }

    public synchronized Entry get(Spot at) {
        return all.get(at);
    }

    /** Pebbles in it now. A chest nobody knows stays unknown. */
    public synchronized void count(Spot at, int n) {
        Entry e = all.get(at);
        if (e != null) {
            put(at, new Entry(e.owner, e.name, n));
        }
    }

    /** How many stand in this box, both corners included. */
    public synchronized int inside(String world, int[] min, int[] max) {
        return (int) all.keySet().stream().filter(s -> s.world.equals(world) && s.x >= min[0] && s.x <= max[0] && s.y >= min[1] && s.y <= max[1] && s.z >= min[2] && s.z <= max[2]).count();
    }

    /** Those of one chunk. */
    public synchronized List<Spot> chunk(String world, int x, int z) {
        return all.keySet().stream().filter(s -> s.world.equals(world) && s.x >> 4 == x && s.z >> 4 == z).toList();
    }

    /** Whoever has most is first; who has nothing is not in it. */
    public synchronized List<Place> top() {
        if (top == null) {
            Map<UUID, Place> sums = new HashMap<>();
            for (Entry e : all.values()) {
                if (e.count > 0) {
                    sums.merge(e.owner, new Place(e.owner, e.name, e.count), (a, b) -> new Place(a.owner, b.name, a.count + b.count));
                }
            }
            List<Place> out = new ArrayList<>(sums.values());
            out.sort(Comparator.comparingInt(Place::count).reversed().thenComparing(Place::name));
            top = List.copyOf(out);
        }
        return top;
    }

    public synchronized int size() {
        return all.size();
    }

    /** The owner has a new id. */
    public synchronized boolean move(UUID from, UUID to) {
        boolean[] any = new boolean[1];
        all.replaceAll((s, e) -> {
            if (!e.owner.equals(from)) {
                return e;
            }
            any[0] = true;
            return new Entry(to, e.name, e.count);
        });
        if (any[0]) {
            touched();
        }
        return any[0];
    }

    // ---------------------------------------------------------------- the file

    /** Null when it is on the disk already. */
    public synchronized String text() {
        if (!changed) {
            return null;
        }
        changed = false;
        StringBuilder b = new StringBuilder();
        all.forEach((s, e) -> b.append(s.world).append('\t').append(s.x).append('\t').append(s.y).append('\t').append(s.z).append('\t').append(e.owner).append('\t')
                .append(e.name.replaceAll("\\s", " ")).append('\t').append(e.count).append('\n'));
        return b.toString();
    }

    /** It could not be written. */
    public synchronized void again() {
        changed = true;
    }

    /** @return how many lines cannot be read; those chests come back when somebody is near them */
    public synchronized int load(Collection<String> lines) {
        int bad = 0;
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            try {
                if (!line.isEmpty()) {
                    all.put(new Spot(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3])), new Entry(UUID.fromString(f[4]), f[5], Math.max(0, Integer.parseInt(f[6]))));
                }
            } catch (RuntimeException e) {
                bad++;
            }
        }
        top = null;
        return bad;
    }
}
