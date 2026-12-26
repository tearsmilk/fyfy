package me.tearsmilk.startyfy.identity;

import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** data/identity.txt: which moves were begun and which are complete, and how far each part of the plugin has followed them. */
final class MoveLog {

    /** Seconds: with a deleted or older list a new move must not get the number, and the backup, of an old one. */
    LongSupplier clock = () -> System.currentTimeMillis() / 1000;
    private final LineStore store;
    private final TreeMap<Long, Move> moves = new TreeMap<>();
    private final Map<String, Long> marks = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> next = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> before = new ConcurrentHashMap<>();
    /** The names whose last complete move was a link, with the UUID they have. */
    private final Map<String, UUID> linked = new ConcurrentHashMap<>();
    /** The names with a move that is not complete. */
    private final Map<String, Move> open = new ConcurrentHashMap<>();

    /** Steps outside of our own files that wait for their turn, by the number of the move. */
    private final Map<Long, Set<String>> later = new ConcurrentHashMap<>();
    /** How far the money in other plugins is. */
    private final Map<String, Purses.State> money = new ConcurrentHashMap<>();

    MoveLog(File file) throws IOException {
        store = new LineStore(file);
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            String[] f = e.getValue();
            try {
                if (e.getKey().equals("parts")) {
                    for (String part : f) {
                        marks.put(part.substring(0, part.indexOf('=')), Long.parseLong(part.substring(part.indexOf('=') + 1)));
                    }
                } else if (e.getKey().startsWith("later ")) {
                    later.put(Long.parseLong(e.getKey().substring(6)), new TreeSet<>(Arrays.asList(f)));
                } else if (!e.getKey().startsWith("money ")) {
                    Move m = new Move(Long.parseLong(e.getKey()), f[1], UUID.fromString(f[2]), UUID.fromString(f[3]), f[4].equals("unlink"), f[5], f[0].equals("done"));
                    moves.put(m.number, m);
                } else {
                    money.put(e.getKey(), new Purses.State(Double.parseDouble(f[0]), f[1], Double.parseDouble(f[2])));
                }
            } catch (RuntimeException x) { // rather no login than a player with the wrong things
                throw new IOException(file.getName() + ": the record \"" + e.getKey() + "\" is damaged", x);
            }
        }
        moves.values().forEach(this::learn);
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private void learn(Move m) {
        if (!m.done) {
            open.put(key(m.name), m);
            return;
        }
        open.remove(key(m.name));
        next.put(m.from, m.to);
        next.remove(m.to);
        before.values().removeIf(m.to::equals); // somebody who has left this UUID
        before.put(m.to, m.from);
        before.remove(m.from);
        if (m.unlink) {
            linked.remove(key(m.name));
        } else {
            linked.put(key(m.name), m.to);
        }
    }

    private void write(Move m) throws IOException {
        store.put(String.valueOf(m.number), m.done ? "done" : "open", m.name, m.from.toString(), m.to.toString(), m.unlink ? "unlink" : "link", m.licenceName);
    }

    /** On the disk when it returns. The move that was begun before under this name goes on instead when it is the same. */
    synchronized Move begin(String name, UUID from, UUID to, boolean unlink, String licenceName) throws IOException {
        Move old = open.get(key(name));
        if (old != null) {
            if (old.from.equals(from) && old.to.equals(to)) {
                return old;
            }
            throw new IOException("the last move of " + name + " is not complete");
        }
        Move m = new Move(Math.max(moves.isEmpty() ? 1 : moves.lastKey() + 1, clock.getAsLong()), name, from, to, unlink, licenceName, false);
        write(m);
        moves.put(m.number, m);
        learn(m);
        return m;
    }

    synchronized void done(Move m) throws IOException {
        Move d = m.done();
        write(d);
        moves.put(d.number, d);
        learn(d);
    }

    /** Parts without a mark have followed nothing yet. */
    long mark(String part) {
        return marks.getOrDefault(part, 0L);
    }

    synchronized void mark(Collection<String> parts, long number) throws IOException {
        boolean change = false;
        for (String p : parts) {
            change |= mark(p) < number;
            marks.merge(p, number, Math::max);
        }
        if (change) {
            store.put("parts", marks.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toArray(String[]::new));
        }
    }

    /** The complete moves after this number, in order. */
    synchronized List<Move> after(long number) {
        List<Move> out = new ArrayList<>();
        for (Move m : moves.tailMap(number, false).values()) {
            if (m.done) {
                out.add(m);
            }
        }
        return out;
    }

    /** The highest number up to which every move is complete. */
    synchronized long complete() {
        long n = moves.isEmpty() ? 0 : moves.lastKey();
        for (Move m : open.values()) {
            n = Math.min(n, m.number - 1);
        }
        return n;
    }

    /** All bound names as they are written, with their UUID. */
    synchronized Map<String, UUID> links() {
        Map<String, UUID> out = new java.util.HashMap<>();
        for (Move m : moves.values()) {
            if (m.done && !m.unlink && m.to.equals(linked(m.name))) {
                out.put(m.name, m.to);
            }
        }
        return out;
    }

    Collection<Move> open() {
        return open.values();
    }

    Move open(String name) {
        return open.get(key(name));
    }

    /** The UUID a bound name must have, or null. */
    UUID linked(String name) {
        return linked.get(key(name));
    }

    UUID previous(UUID id) {
        UUID was = before.get(id);
        return was != null && current(was).equals(id) ? was : null; // never one that is somebody else by now
    }

    UUID current(UUID id) {
        UUID now = id;
        for (int i = 0; i < 10 && next.containsKey(now); i++) { // left again for another one
            now = next.get(now);
        }
        return now;
    }

    boolean any() {
        return !next.isEmpty();
    }

    Purses.State money(Move m, String economy) {
        return money.get("money " + economy + " " + m.number);
    }

    synchronized void money(Move m, String economy, Purses.State s) throws IOException {
        store.put("money " + economy + " " + m.number, String.valueOf(s.sum), s.stage, String.valueOf(s.before));
        money.put("money " + economy + " " + m.number, s);
    }

    /** What of this move is still to be done in the server and in other plugins. */
    Set<String> later(Move m) {
        return new TreeSet<>(later.getOrDefault(m.number, Collections.emptySet()));
    }

    synchronized void later(Move m, Set<String> steps) throws IOException {
        if (steps.isEmpty()) {
            store.remove("later " + m.number);
            later.remove(m.number);
        } else {
            store.put("later " + m.number, steps.toArray(new String[0]));
            later.put(m.number, new TreeSet<>(steps));
        }
    }

    /** Not complete in every step and about the same name or one of the same UUIDs: their rest would take what the next move brings. */
    synchronized List<Move> inTheWay(String name, UUID from, UUID to) {
        List<Move> all = later();
        all.addAll(open.values());
        all.removeIf(m -> !key(m.name).equals(key(name)) && !m.from.equals(from) && !m.from.equals(to) && !m.to.equals(from) && !m.to.equals(to));
        return all;
    }

    /** The moves with such steps, the oldest first. */
    synchronized List<Move> later() {
        List<Move> out = new ArrayList<>();
        for (Long n : new TreeSet<>(later.keySet())) {
            if (moves.containsKey(n)) {
                out.add(moves.get(n));
            }
        }
        return out;
    }
}
