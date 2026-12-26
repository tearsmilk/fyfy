package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds the claims at a place, on any thread without waiting: the world is cut into columns of 32x32 blocks and each
 * knows the claims that touch it. Changes come from one place at a time.
 */
public final class ClaimIndex {

    private static final Claim[] NONE = new Claim[0];
    /** A claim over more columns than this is kept in a list that is asked everywhere. */
    private static final long WIDE = 4096;
    private static final Comparator<Claim> STRONGEST = Comparator.<Claim>comparingInt(c -> -c.priority)
            .thenComparingLong(c -> c.box.volume()).thenComparingLong(c -> -c.made).thenComparing(c -> c.name);

    private static final class Land {
        final Map<Long, Claim[]> cells = new ConcurrentHashMap<>();
        volatile Claim[] wide = NONE;
        volatile Claim global;
    }

    private final Map<String, Land> worlds = new ConcurrentHashMap<>();
    private final Map<String, Claim> names = new ConcurrentHashMap<>();

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    private static long columns(Box b) {
        return ((b.x2 >> 5) - (b.x1 >> 5) + 1L) * ((b.z2 >> 5) - (b.z1 >> 5) + 1L);
    }

    public Claim byName(String name) {
        return names.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Claim> all() {
        return names.values();
    }

    /** Settings of a world, or null when there are none. */
    public Claim global(String world) {
        Land l = worlds.get(world);
        return l == null ? null : l.global;
    }

    public synchronized void global(Claim c) {
        worlds.computeIfAbsent(c.world, w -> new Land()).global = c;
    }

    public Collection<Claim> globals() {
        List<Claim> out = new ArrayList<>();
        for (Land l : worlds.values()) {
            if (l.global != null) {
                out.add(l.global);
            }
        }
        return out;
    }

    /** @return false when the name is taken */
    public synchronized boolean add(Claim c) {
        if (names.putIfAbsent(c.name.toLowerCase(Locale.ROOT), c) != null) {
            return false;
        }
        Land l = worlds.computeIfAbsent(c.world, w -> new Land());
        if (columns(c.box) > WIDE) {
            l.wide = with(l.wide, c);
        } else {
            for (int cx = c.box.x1 >> 5; cx <= c.box.x2 >> 5; cx++) {
                for (int cz = c.box.z1 >> 5; cz <= c.box.z2 >> 5; cz++) {
                    l.cells.compute(key(cx, cz), (k, old) -> with(old == null ? NONE : old, c));
                }
            }
        }
        return true;
    }

    public synchronized boolean remove(Claim c) {
        if (!names.remove(c.name.toLowerCase(Locale.ROOT), c)) {
            return false;
        }
        Land l = worlds.get(c.world);
        if (columns(c.box) > WIDE) {
            l.wide = without(l.wide, c);
        } else {
            for (int cx = c.box.x1 >> 5; cx <= c.box.x2 >> 5; cx++) {
                for (int cz = c.box.z1 >> 5; cz <= c.box.z2 >> 5; cz++) {
                    l.cells.computeIfPresent(key(cx, cz), (k, old) -> {
                        Claim[] now = without(old, c);
                        return now.length == 0 ? null : now;
                    });
                }
            }
        }
        return true;
    }

    /** One for the other, with no moment in which the place is free. @return false when the new name is taken */
    public synchronized boolean replace(Claim old, Claim now) {
        boolean sameName = old.name.equalsIgnoreCase(now.name);
        if (byName(old.name) != old || !sameName && byName(now.name) != null) {
            return false;
        }
        Claim shadow = sameName ? now.moved("\u0000" + now.name, now.box) : null;
        if (shadow != null) { // holds the place while the name changes hands
            shadow.priority = now.priority;
            add(shadow);
        } else {
            add(now);
        }
        remove(old);
        if (shadow != null) {
            add(now);
            remove(shadow);
        }
        return true;
    }

    private static Claim[] with(Claim[] old, Claim c) {
        Claim[] next = java.util.Arrays.copyOf(old, old.length + 1);
        next[old.length] = c;
        return next;
    }

    private static Claim[] without(Claim[] old, Claim c) {
        List<Claim> next = new ArrayList<>();
        for (Claim o : old) {
            if (o != c) {
                next.add(o);
            }
        }
        return next.toArray(NONE);
    }

    /** The claim that decides at this place, or null. */
    public Claim at(String world, int x, int y, int z) {
        Land l = worlds.get(world);
        if (l == null) {
            return null;
        }
        Claim best = null;
        Claim[] here = l.cells.get(key(x >> 5, z >> 5));
        if (here != null) {
            for (Claim c : here) {
                if (c.box.contains(x, y, z) && (best == null || STRONGEST.compare(c, best) < 0)) {
                    best = c;
                }
            }
        }
        for (Claim c : l.wide) {
            if (c.box.contains(x, y, z) && (best == null || STRONGEST.compare(c, best) < 0)) {
                best = c;
            }
        }
        return best;
    }

    /** All claims at this place, the deciding one first. */
    public List<Claim> allAt(String world, int x, int y, int z) {
        return touching(world, new Box(x, y, z, x, y, z));
    }

    /** Whether a claim has a block in this box. */
    public boolean anyIn(String world, Box box) {
        Land l = worlds.get(world);
        if (l == null) {
            return false;
        }
        if (columns(box) > Math.max(WIDE, l.cells.size())) {
            for (Claim c : names.values()) {
                if (c.world.equals(world) && c.box.touches(box)) {
                    return true;
                }
            }
            return false;
        }
        for (Claim c : l.wide) {
            if (c.box.touches(box)) {
                return true;
            }
        }
        for (int cx = box.x1 >> 5; cx <= box.x2 >> 5; cx++) {
            for (int cz = box.z1 >> 5; cz <= box.z2 >> 5; cz++) {
                for (Claim c : l.cells.getOrDefault(key(cx, cz), NONE)) {
                    if (c.box.touches(box)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** All claims that have a block in this box, the strongest first. */
    public List<Claim> touching(String world, Box box) {
        Land l = worlds.get(world);
        if (l == null) {
            return new ArrayList<>();
        }
        Set<Claim> out = new LinkedHashSet<>();
        if (columns(box) > Math.max(WIDE, l.cells.size())) {
            for (Claim c : names.values()) {
                if (c.world.equals(world) && c.box.touches(box)) {
                    out.add(c);
                }
            }
        } else {
            for (int cx = box.x1 >> 5; cx <= box.x2 >> 5; cx++) {
                for (int cz = box.z1 >> 5; cz <= box.z2 >> 5; cz++) {
                    for (Claim c : l.cells.getOrDefault(key(cx, cz), NONE)) {
                        if (c.box.touches(box)) {
                            out.add(c);
                        }
                    }
                }
            }
            for (Claim c : l.wide) {
                if (c.box.touches(box)) {
                    out.add(c);
                }
            }
        }
        List<Claim> list = new ArrayList<>(out);
        list.sort(STRONGEST);
        return list;
    }

    /**
     * Whether something is allowed at a place to somebody.
     * The deciding claim is asked first, then the ones below it, then the settings, then what is usual.
     * Free land follows the settings of its world, else everything is allowed.
     */
    public boolean allowed(Flag f, String world, int x, int y, int z, java.util.UUID who, Map<Flag, Boolean> usual) {
        Claim c = at(world, x, y, z);
        if (c == null) {
            Claim g = global(world);
            String v = g == null ? null : g.flag(f);
            return v == null || !v.equals("deny") || f.strangers && who != null && g.has(who);
        }
        if (f.strangers && who != null && c.has(who)) {
            return true;
        }
        String v = c.flag(f);
        if (v == null) {
            for (Claim below : allAt(world, x, y, z)) {
                if (below != c && (v = below.flag(f)) != null) {
                    break;
                }
            }
        }
        return v != null ? !v.equals("deny") : usual.getOrDefault(f, f.byDefault);
    }

    /**
     * Whether something that starts at one place (water, a piston, a hopper, a dispenser, a growing tree) may reach another.
     * It may stay within a claim and between claims of one owner, and it may leave a claim, but never come in from outside.
     */
    public boolean mayReach(String world, int fx, int fy, int fz, int tx, int ty, int tz) {
        Claim to = at(world, tx, ty, tz);
        if (to == null) {
            return true;
        }
        Claim from = at(world, fx, fy, fz);
        return from != null && to.sameOwner(from);
    }
}
