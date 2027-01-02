package me.tearsmilk.systematic.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Trades between two players, in the same journal as everything else. What somebody puts into the window leaves his
 * inventory and lies here. A trade ends in one line: either both get their things back, or both get those of the other one
 * and the coins. Then the things wait in the box of their owner until his inventory has them. No Bukkit: an item is a text.
 *
 * <p>Every change of an inventory has a number and the player carries his last one, saved in the same file. After a crash
 * {@link #open} tells which changes that file does not know. What he has put away is still in that file and has to go once
 * more; what he has got is not in it and waits in his box again, see {@link #undo}.
 */
public final class TradeBook {

    /**
     * Things in the window or in a box.
     *
     * @param item one of them, as a text
     */
    public record Entry(long id, String item, int n) {}

    /** @param put they left his inventory, otherwise they came into it */
    public record Op(long seq, long prev, boolean put, List<Entry> things) {}

    /** Money that is on its way out of the pocket of a player. */
    public record Coin(long id, long trade, UUID who, long cents, String bank, double before) {}

    private static final class Open {
        final UUID a;
        final UUID b;
        final Map<UUID, Map<Long, Entry>> offers = new HashMap<>();
        /** Taken from somebody for this trade, hundredths. */
        final Map<UUID, Long> paid = new HashMap<>();

        Open(UUID a, UUID b) {
            this.a = a;
            this.b = b;
            offers.put(a, new LinkedHashMap<>());
            offers.put(b, new LinkedHashMap<>());
        }
    }

    /** He is saved after each change, so more are never unknown at once. */
    private static final int OPS = 8;
    private final Ledger ledger;
    private final Map<Long, Open> open = new LinkedHashMap<>();
    private final Map<UUID, Map<Long, Entry>> box = new HashMap<>();
    private final Map<UUID, List<Op>> ops = new HashMap<>();
    private final Map<Long, Coin> coins = new LinkedHashMap<>();
    private final Map<UUID, Integer> done = new HashMap<>();
    private final Set<UUID> off = new HashSet<>();
    private final Map<UUID, Set<UUID>> ignored = new HashMap<>();

    TradeBook(Ledger ledger) {
        this.ledger = ledger;
    }

    // ---------------------------------------------------------------- lines, see Ledger

    private static UUID id(String text) {
        return UUID.fromString(text);
    }

    private static int amount(String text) {
        int n = Integer.parseInt(text);
        if (n < 1) {
            throw new IllegalArgumentException(text);
        }
        return n;
    }

    /** @throws RuntimeException when it makes no sense; then nothing has changed */
    void apply(String[] f) {
        switch (f[1]) {
            case "TOPEN" -> { // trade a name b name
                long trade = Long.parseLong(f[2]);
                open.put(trade, new Open(id(f[3]), id(f[5])));
                ledger.seen(trade);
            }
            case "TPUT" -> { // number uuid prev trade entry n item; without an item there are more of an entry
                UUID who = id(f[3]);
                Map<Long, Entry> offer = open.get(Long.parseLong(f[5])).offers.get(who);
                long entry = Long.parseLong(f[6]);
                int n = amount(f[7]);
                Entry had = offer.get(entry);
                String item = f[8].isEmpty() ? had.item : f[8];
                offer.put(entry, new Entry(entry, item, n + (had == null ? 0 : had.n)));
                op(who, new Op(Long.parseLong(f[2]), Long.parseLong(f[4]), true, List.of(new Entry(entry, item, n))));
            }
            case "TGET" -> { // number uuid prev trade entry n
                UUID who = id(f[3]);
                Map<Long, Entry> offer = open.get(Long.parseLong(f[5])).offers.get(who);
                Entry had = offer.get(Long.parseLong(f[6]));
                int n = amount(f[7]);
                less(offer, had, n);
                op(who, new Op(Long.parseLong(f[2]), Long.parseLong(f[4]), false, List.of(new Entry(had.id, had.item, n))));
            }
            case "TEND" -> { // trade: everybody has his own again
                Open t = open.get(Long.parseLong(f[2]));
                Map<UUID, Map<Long, Entry>> back = t.offers;
                open.remove(Long.parseLong(f[2]));
                back.forEach(this::toBox);
                t.paid.forEach(ledger::owe);
            }
            case "TSWAP" -> { // trade cents cents: what a gets, what b gets
                Open t = open.get(Long.parseLong(f[2]));
                long forA = Long.parseLong(f[3]);
                long forB = Long.parseLong(f[4]);
                if (forA < 0 || forB < 0 || forA + forB > t.paid.values().stream().mapToLong(x -> x).sum()) {
                    throw new IllegalArgumentException("more than was paid");
                }
                open.remove(Long.parseLong(f[2]));
                toBox(t.a, t.offers.get(t.b));
                toBox(t.b, t.offers.get(t.a));
                if (forA > 0) {
                    ledger.owe(t.a, forA);
                }
                if (forB > 0) {
                    ledger.owe(t.b, forB);
                }
                done.merge(t.a, 1, Integer::sum);
                done.merge(t.b, 1, Integer::sum);
            }
            case "TGIVE" -> { // number uuid prev: all of his box
                UUID who = id(f[3]);
                List<Entry> all = new ArrayList<>(box.get(who).values());
                box.remove(who);
                op(who, new Op(Long.parseLong(f[2]), Long.parseLong(f[4]), false, all));
            }
            case "TUNDO" -> { // uuid number: his file does not know this one
                UUID who = id(f[2]);
                Op o = ops.get(who).stream().filter(x -> x.seq == Long.parseLong(f[3]) && !x.put).findFirst().orElseThrow();
                ops.get(who).remove(o);
                ops.get(who).replaceAll(x -> x.prev == o.seq ? new Op(x.seq, o.prev, x.put, x.things) : x);
                Map<Long, Entry> his = box.computeIfAbsent(who, k -> new LinkedHashMap<>());
                for (Entry e : o.things) {
                    his.merge(e.id, e, (x, y) -> new Entry(x.id, x.item, x.n + y.n));
                }
            }
            case "TCOIN" -> { // number trade uuid cents bank before
                Coin c = new Coin(Long.parseLong(f[2]), Long.parseLong(f[3]), id(f[4]), Long.parseLong(f[5]), f[6], Double.parseDouble(f[7]));
                if (c.cents < 1) {
                    throw new IllegalArgumentException(f[5]);
                }
                coins.put(c.id, c);
                ledger.seen(c.id);
            }
            case "TPAID" -> {
                Coin c = coins.remove(Long.parseLong(f[2]));
                Open t = open.get(c.trade);
                if (t == null) { // it has ended meanwhile
                    ledger.owe(c.who, c.cents);
                } else {
                    t.paid.merge(c.who, c.cents, Long::sum);
                }
            }
            case "TNOT" -> coins.remove(Long.parseLong(f[2]));
            case "TOFF" -> set(off, id(f[2]), f[3].equals("1"));
            case "TIGN" -> set(ignored.computeIfAbsent(id(f[2]), k -> new HashSet<>()), id(f[3]), f[4].equals("1"));
            case "=TBOX" -> box.computeIfAbsent(id(f[2]), k -> new LinkedHashMap<>()).put(Long.parseLong(f[3]), new Entry(Long.parseLong(f[3]), f[5], amount(f[4])));
            case "=TDONE" -> done.put(id(f[2]), amount(f[3]));
            case "=TOP" -> {
                List<Entry> things = new ArrayList<>();
                for (int i = 6; i + 2 < f.length; i += 3) {
                    things.add(new Entry(Long.parseLong(f[i]), f[i + 2], amount(f[i + 1])));
                }
                op(id(f[2]), new Op(Long.parseLong(f[3]), Long.parseLong(f[4]), f[5].equals("put"), things));
            }
            default -> throw new IllegalArgumentException(f[1]);
        }
    }

    private static <T> void set(Set<T> all, T one, boolean in) {
        if (in) {
            all.add(one);
        } else {
            all.remove(one);
        }
    }

    private static void less(Map<Long, Entry> all, Entry had, int n) {
        if (had.n < n) {
            throw new IllegalArgumentException("only " + had.n);
        }
        if (had.n == n) {
            all.remove(had.id);
        } else {
            all.put(had.id, new Entry(had.id, had.item, had.n - n));
        }
    }

    private void toBox(UUID who, Map<Long, Entry> things) {
        if (!things.isEmpty()) {
            Map<Long, Entry> his = box.computeIfAbsent(who, k -> new LinkedHashMap<>());
            things.values().forEach(e -> his.merge(e.id, e, (x, y) -> new Entry(x.id, x.item, x.n + y.n)));
        }
    }

    private void op(UUID who, Op op) {
        List<Op> all = ops.computeIfAbsent(who, k -> new ArrayList<>());
        all.add(op);
        if (all.size() > OPS) {
            all.remove(0);
        }
        ledger.seen(op.seq);
    }

    /** Nothing is in the middle, so {@link #snapshot} says it all. */
    boolean quiet() {
        return open.isEmpty() && coins.isEmpty();
    }

    List<Object[]> snapshot() {
        List<Object[]> out = new ArrayList<>();
        box.forEach((k, v) -> v.values().forEach(e -> out.add(new Object[] {"=TBOX", k, e.id, e.n, e.item})));
        done.forEach((k, v) -> out.add(new Object[] {"=TDONE", k, v}));
        off.forEach(k -> out.add(new Object[] {"TOFF", k, 1}));
        ignored.forEach((k, v) -> v.forEach(x -> out.add(new Object[] {"TIGN", k, x, 1})));
        ops.forEach((k, v) -> v.forEach(o -> {
            List<Object> line = new ArrayList<>(List.of("=TOP", k, o.seq, o.prev, o.put ? "put" : "got"));
            o.things.forEach(e -> line.addAll(List.of(e.id, e.n, e.item)));
            out.add(line.toArray());
        }));
        return out;
    }

    boolean any(UUID who) {
        return box.containsKey(who) || ops.containsKey(who) || done.containsKey(who) || off.contains(who) || ignored.containsKey(who) || ignored.values().stream().anyMatch(x -> x.contains(who));
    }

    /** He has a new id. In an open trade he is not: he has left the server. */
    void moved(UUID from, UUID to) {
        Map<Long, Entry> his = box.remove(from);
        if (his != null) {
            toBox(to, his);
        }
        Ledger.merge(ops, from, to, (a, b) -> {
            List<Op> all = new ArrayList<>(a);
            all.addAll(b);
            return all;
        });
        Ledger.merge(done, from, to, Integer::sum);
        Ledger.merge(ignored, from, to, (a, b) -> {
            a.addAll(b);
            return a;
        });
        if (off.remove(from)) {
            off.add(to);
        }
        ignored.values().forEach(all -> {
            if (all.remove(from)) {
                all.add(to);
            }
        });
        coins.replaceAll((k, c) -> c.who.equals(from) ? new Coin(c.id, c.trade, to, c.cents, c.bank, c.before) : c);
    }

    // ---------------------------------------------------------------- changes; an IOException = nothing has changed

    /** @return the number of the trade */
    public long start(UUID a, String nameA, UUID b, String nameB) throws IOException {
        synchronized (ledger) {
            long id = ledger.next(0);
            ledger.add("TOPEN", id, a, nameA, b, nameB);
            return id;
        }
    }

    /**
     * From his inventory into the window.
     *
     * @param into an entry of the same thing that takes them, or 0 for a new one
     * @param prev the number he carries now
     * @return the new number for him; a new entry has the same
     */
    public long put(long trade, UUID who, String item, int n, long into, long prev) throws IOException {
        synchronized (ledger) {
            long id = ledger.next(prev);
            ledger.add("TPUT", id, who, prev, trade, into == 0 ? id : into, n, into == 0 ? item : "");
            return id;
        }
    }

    /** Back into his inventory. @return the new number for him, 0 = there are not so many */
    public long get(long trade, UUID who, long entry, int n, long prev) throws IOException {
        synchronized (ledger) {
            Open t = open.get(trade);
            Entry had = t == null ? null : t.offers.get(who).get(entry);
            if (had == null || n < 1 || had.n < n) {
                return 0;
            }
            long id = ledger.next(prev);
            ledger.add("TGET", id, who, prev, trade, entry, n);
            return id;
        }
    }

    /** It is over, everybody gets his own back: things into the box, money that was taken already is owed to him. */
    public void end(long trade) throws IOException {
        synchronized (ledger) {
            if (open.containsKey(trade)) {
                ledger.add("TEND", trade);
            }
        }
    }

    /** They have what the other one had. All that was paid has to be here. @param forA hundredths */
    public void swap(long trade, long forA, long forB) throws IOException {
        synchronized (ledger) {
            ledger.add("TSWAP", trade, forA, forB);
        }
    }

    /** The money is about to be taken. */
    long coin(long trade, UUID who, long cents, String bank, double before) throws IOException {
        synchronized (ledger) {
            long id = ledger.next(0);
            ledger.add("TCOIN", id, trade, who, cents, bank, before);
            return id;
        }
    }

    void coin(long id, boolean paid) throws IOException {
        synchronized (ledger) {
            ledger.add(paid ? "TPAID" : "TNOT", id);
        }
    }

    /** All of {@link #box} goes into his inventory. @return the new number for him */
    public long give(UUID who, long prev) throws IOException {
        synchronized (ledger) {
            if (!box.containsKey(who)) {
                throw new IOException("nothing is there");
            }
            long id = ledger.next(prev);
            ledger.add("TGIVE", id, who, prev);
            return id;
        }
    }

    /** His file does not know that he has got these: they wait for him again. @param o not a "put" */
    public void undo(UUID who, Op o) throws IOException {
        synchronized (ledger) {
            ledger.add("TUNDO", who, o.seq);
        }
    }

    public void off(UUID who, boolean yes) throws IOException {
        synchronized (ledger) {
            ledger.add("TOFF", who, yes ? 1 : 0);
        }
    }

    public void ignore(UUID who, UUID other, boolean yes) throws IOException {
        synchronized (ledger) {
            ledger.add("TIGN", who, other, yes ? 1 : 0);
        }
    }

    // ---------------------------------------------------------------- what is there

    /** Trades that have not ended. */
    public List<Long> open() {
        synchronized (ledger) {
            return new ArrayList<>(open.keySet());
        }
    }

    /** What he has put into the window, the oldest first. */
    public List<Entry> offer(long trade, UUID who) {
        synchronized (ledger) {
            Open t = open.get(trade);
            return t == null ? List.of() : new ArrayList<>(t.offers.get(who).values());
        }
    }

    /** What waits for him. */
    public List<Entry> box(UUID who) {
        synchronized (ledger) {
            return new ArrayList<>(box.getOrDefault(who, Map.of()).values());
        }
    }

    /** Changes that his inventory does not know, the oldest first. @param carried the number in his saved inventory */
    public List<Op> open(UUID who, long carried) {
        synchronized (ledger) {
            List<Op> out = new ArrayList<>();
            long at = carried;
            for (Op o : ops.getOrDefault(who, List.of())) {
                if (o.prev == at) {
                    out.add(o);
                    at = o.seq;
                }
            }
            return out;
        }
    }

    List<Coin> coins() {
        synchronized (ledger) {
            return new ArrayList<>(coins.values());
        }
    }

    public int done(UUID who) {
        synchronized (ledger) {
            return done.getOrDefault(who, 0);
        }
    }

    public boolean off(UUID who) {
        synchronized (ledger) {
            return off.contains(who);
        }
    }

    public boolean ignores(UUID who, UUID other) {
        synchronized (ledger) {
            return ignored.getOrDefault(who, Set.of()).contains(other);
        }
    }

    /** For the tests: everything that lies here, whoever owns it. */
    Map<String, Integer> all() {
        List<Entry> out = new ArrayList<>();
        open.values().forEach(t -> t.offers.values().forEach(o -> out.addAll(o.values())));
        box.values().forEach(b -> out.addAll(b.values()));
        return out.stream().collect(Collectors.toMap(Entry::item, Entry::n, Integer::sum));
    }
}
