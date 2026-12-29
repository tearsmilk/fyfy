package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.logging.Logger;

/**
 * What the players owe each other. The file is journal and store in one: every change is one line, written before it counts,
 * and reading all lines again gives the same. What cannot be written does not happen. Sums are hundredths. No Bukkit.
 *
 * <p>Pebbles in an inventory are saved by the server at another time than this file. So every change of an inventory has a
 * number, the player carries the number of his last one, and after a crash {@link #open} tells which ones he does not have.
 */
public final class Ledger {

    /**
     * From the time when players could order pebbles here: the money for those that are left is held. It goes back, see
     * {@link #closeOrders}.
     *
     * @param unit what he pays for one, hundredths
     */
    public record Order(long id, UUID buyer, int left, long time, long unit) {}

    /** Pebbles that were taken for something he does not have yet. */
    public record Held(long id, UUID who, int n) {}

    /**
     * Pebbles somebody has left on the ground when he went. Only what is here may lie there, and all of it does.
     *
     * @param id the item entity carries it
     */
    public record Ground(String id, int n, String world, double x, double y, double z) {}

    /**
     * A change of an inventory.
     *
     * @param prev  the number he carried before
     * @param delta pebbles that came, or below 0 those that went
     */
    public record Op(long seq, long prev, int delta) {}

    /**
     * Money that was on its way when the server died.
     *
     * @param n     how many pebbles the order is for, 0 for a payment
     * @param unit  what he wants to pay for one
     * @param cents the money itself
     */
    public record Try(long id, UUID who, int n, long unit, long cents, String bank, double before) {}

    /** @param newBought came since he has last been told */
    public record Stats(long found, long sold, long bought, long earned, long spent, long newBought) {
        static final Stats NONE = new Stats(0, 0, 0, 0, 0, 0);

        Stats and(Stats o) {
            return new Stats(found + o.found, sold + o.sold, bought + o.bought, earned + o.earned, spent + o.spent, newBought + o.newBought);
        }
    }

    private static final String END = "\t.";
    private static final int LONG = 20_000;
    /** Bytes: things in trades may be shulker boxes full of books. */
    private static final int BIG = 16_000_000;
    /** More changes of one player are never open at once: he is saved after each. */
    private static final int OPS = 8;
    private static final int SPENT = 2000;
    /** Keys of deliveries that are remembered; far more than a plugin can have open after a crash. */
    private static final int KEYS = 200_000;
    /** Names of stores: a-z, 0-9, _ and -. */
    public static final java.util.regex.Pattern STORE = java.util.regex.Pattern.compile("[a-z0-9_-]{1,32}");
    /** Keys of deliveries: no gaps, at most 120 signs. */
    public static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("[^\\s]{1,120}");
    private static final int STACK = 64;
    /** Hundredths; more is not exact any more in the money of other plugins. */
    private static final long MOST = 1_000_000_000_000_00L;

    private final File file;
    private final Map<Long, Order> orders = new LinkedHashMap<>();
    private final Map<UUID, Integer> box = new HashMap<>();
    private final Map<UUID, Long> due = new HashMap<>();
    private final Map<UUID, List<Op>> ops = new HashMap<>();
    private final Map<UUID, Stats> stats = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Long> money = new HashMap<>();
    /** Pebbles that lie in the store of another plugin (an auction): by the name of the store. */
    private final Map<String, Long> stores = new HashMap<>();
    /** Deliveries out of a store that have happened, by their key, with the time: a key is delivered once. */
    private final Map<String, Long> keys = new LinkedHashMap<>();
    /** Whole credits. */
    private final Map<UUID, Long> credits = new HashMap<>();
    /** Money for an order that is being taken. */
    private final Map<Long, Try> holding = new LinkedHashMap<>();
    private final Map<Long, Try> paying = new LinkedHashMap<>();
    private final Map<Long, Held> held = new LinkedHashMap<>();
    private final Map<String, Ground> ground = new LinkedHashMap<>();
    /** The newest purchases that were confirmed: after a crash the other plugin asks which side of it was the last. */
    private final Set<Long> spent = new LinkedHashSet<>();
    private final TradeBook trades = new TradeBook(this);
    private final BourseBook bourse = new BourseBook(this);
    private long last;
    private FileOutputStream out;
    private boolean unsynced;

    /** @throws IOException when the file is there and cannot be read: then nothing may be changed */
    public Ledger(File file, Logger logger) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParentFile().toPath());
        byte[] text = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int whole = text.length;
        while (whole > 0 && text[whole - 1] != '\n') {
            whole--;
        }
        boolean unended = whole < text.length;
        if (unended && !new String(text, whole, text.length - whole, StandardCharsets.UTF_8).endsWith(END)) {
            try (FileOutputStream half = new FileOutputStream(file, true)) { // the server died in the middle of it, so it has not happened
                half.getChannel().truncate(whole);
            }
            text = Arrays.copyOf(text, whole);
            unended = false;
        }
        int lines = 0;
        int bad = 0;
        for (String line : new String(text, StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.isEmpty()) {
                continue;
            }
            lines++;
            try {
                if (!line.endsWith(END)) {
                    throw new IllegalArgumentException("no end");
                }
                apply(line.substring(0, line.length() - END.length()).split("\t", -1));
            } catch (RuntimeException e) {
                bad++;
            }
        }
        if (bad > 0) {
            File copy = new File(file.getPath() + ".broken");
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if ((lines > LONG || text.length > BIG) && trades.quiet() && bourse.quiet() && holding.isEmpty() && paying.isEmpty() && held.isEmpty()) {
            File old = new File(file.getParentFile(), "old/exchange-" + System.currentTimeMillis() + ".txt");
            Files.createDirectories(old.getParentFile().toPath());
            Files.copy(file.toPath(), old.toPath());
            SafeFile.write(file, snapshot());
            unended = false;
        }
        out = new FileOutputStream(file, true);
        if (unended) {
            out.write('\n'); // only the line break is missing
        }
    }

    // ---------------------------------------------------------------- one line = one change

    private static String line(Object... fields) {
        StringBuilder b = new StringBuilder().append(System.currentTimeMillis());
        for (Object f : fields) {
            b.append('\t').append(String.valueOf(f).replaceAll("[\\t\\r\\n]", " ").trim());
        }
        return b.append(END).append('\n').toString();
    }

    /** Written, and then it counts. @throws IOException when it cannot be written: then nothing has changed */
    synchronized void add(Object... fields) throws IOException {
        if (out == null) {
            throw new IOException("closed");
        }
        String line = line(fields);
        long before = file.length();
        try {
            out.write(line.getBytes(StandardCharsets.UTF_8)); // with the system: a killed server does not lose it
            unsynced = true;
        } catch (IOException e) {
            out.getChannel().truncate(before); // a full disk: half a line must not stay
            throw e;
        }
        apply(line.substring(0, line.length() - END.length() - 1).split("\t", -1));
    }

    private static int amount(String text) {
        int n = Integer.parseInt(text);
        if (n < 1) {
            throw new IllegalArgumentException(text);
        }
        return n;
    }

    private static long sum(String text) {
        long cents = Long.parseLong(text);
        if (cents < 1 || cents > MOST) {
            throw new IllegalArgumentException(text);
        }
        return cents;
    }

    private static UUID id(String text) {
        return UUID.fromString(text);
    }

    private static long number(String text) {
        return Long.parseLong(text);
    }

    /** @throws RuntimeException when it makes no sense; then nothing has changed */
    private void apply(String[] f) {
        switch (f[1]) {
            // orders: only files of older versions have them
            case "HOLD" -> { // number buyer name n unit cents bank before
                Try t = new Try(number(f[2]), id(f[3]), amount(f[5]), sum(f[6]), sum(f[7]), f[8], Double.parseDouble(f[9]));
                holding.put(t.id, t);
                names.put(t.who, f[4]);
                last = Math.max(last, t.id);
            }
            case "NOHOLD" -> holding.remove(number(f[2])); // he has not paid
            case "ORDER" -> { // hold: he has
                Try t = holding.remove(number(f[2]));
                orders.put(t.id, new Order(t.id, t.who, t.n, number(f[0]), t.unit));
            }
            case "CANCEL", "EXPIRED" -> { // order
                Order o = orders.remove(number(f[2]));
                due.merge(o.buyer, o.left * o.unit, Long::sum);
            }
            case "SOLD" -> { // number seller name n prev order
                UUID who = id(f[3]);
                int n = amount(f[5]);
                Op op = new Op(number(f[2]), number(f[6]), -n);
                Order o = orders.get(number(f[7]));
                if (o.left < n || o.buyer.equals(who)) {
                    throw new IllegalArgumentException("not wanted");
                }
                long sum = n * o.unit;
                if (o.left == n) {
                    orders.remove(o.id);
                } else {
                    orders.replace(o.id, new Order(o.id, o.buyer, o.left - n, o.time, o.unit));
                }
                op(who, op);
                names.put(who, f[4]);
                due.merge(who, sum, Long::sum);
                stat(who, new Stats(0, n, 0, sum, 0, 0));
                box.merge(o.buyer, n, Integer::sum);
                stat(o.buyer, new Stats(0, 0, n, 0, sum, n));
                last = Math.max(last, op.seq);
            }
            case "BOX" -> { // uuid name n reason
                box.merge(id(f[2]), amount(f[4]), Integer::sum);
                if (!f[3].isEmpty()) {
                    names.put(id(f[2]), f[3]);
                }
            }
            case "OUT" -> { // number uuid n prev
                UUID who = id(f[3]);
                int n = amount(f[4]);
                Op op = new Op(number(f[2]), number(f[5]), n);
                int now = box.getOrDefault(who, 0);
                if (now < n) {
                    throw new IllegalArgumentException("only " + now + " in the box");
                }
                box.computeIfPresent(who, (k, v) -> v == n ? null : v - n);
                op(who, op);
                last = Math.max(last, op.seq);
            }
            case "BACK" -> { // uuid number: they never arrived
                Op old = find(id(f[2]), number(f[3]));
                forget(id(f[2]), old);
                box.merge(id(f[2]), old.delta, Integer::sum);
            }
            case "PAY" -> { // number uuid cents bank before
                Try t = new Try(number(f[2]), id(f[3]), 0, 0, sum(f[4]), f[5], Double.parseDouble(f[6]));
                paying.put(t.id, t);
                last = Math.max(last, t.id);
            }
            case "NOTPAID" -> paying.remove(number(f[2]));
            case "PAID" -> {
                Try t = paying.remove(number(f[2]));
                due.computeIfPresent(t.who, (k, v) -> v <= t.cents ? null : v - t.cents);
            }
            case "TOLD" -> stats.computeIfPresent(id(f[2]), (k, s) -> new Stats(s.found, s.sold, s.bought, s.earned, s.spent, 0));
            case "FOUND" -> stat(id(f[2]), new Stats(amount(f[4]), 0, 0, 0, 0, 0)); // uuid name n where
            case "TAKEN", "GIVEN" -> { // number uuid name n prev reason: straight from or into his inventory
                int n = amount(f[5]);
                op(id(f[3]), new Op(number(f[2]), number(f[6]), f[1].equals("GIVEN") ? n : -n));
                names.put(id(f[3]), f[4]);
                last = Math.max(last, number(f[2]));
            }
            case "HELD" -> { // number uuid name n prev reason: taken, what he gets for it is still to come
                Held h = new Held(number(f[2]), id(f[3]), amount(f[5]));
                op(h.who, new Op(h.id, number(f[6]), -h.n));
                held.put(h.id, h);
                names.put(h.who, f[4]);
                last = Math.max(last, h.id);
            }
            case "SPENT", "=SPENT" -> { // a hold that was confirmed
                held.remove(number(f[2]));
                spent.add(number(f[2]));
                if (spent.size() > SPENT) {
                    spent.remove(spent.iterator().next());
                }
            }
            case "STORED" -> { // hold store: confirmed, and they lie in the store of another plugin from now on
                Held h = held.remove(number(f[2]));
                if (h == null || !STORE.matcher(f[3]).matches()) {
                    throw new IllegalArgumentException("no such hold");
                }
                stores.merge(f[3], (long) h.n, Long::sum);
                spent.add(h.id);
                if (spent.size() > SPENT) {
                    spent.remove(spent.iterator().next());
                }
            }
            case "DELIVERED" -> { // key uuid name n store reason: out of the store into his box, once for a key
                int n = amount(f[5]);
                long has = stores.getOrDefault(f[6], 0L);
                if (keys.containsKey(f[2]) || has < n) {
                    throw new IllegalArgumentException("delivered already, or only " + has + " in " + f[6]);
                }
                stores.compute(f[6], (k, v) -> v == n ? null : v - n);
                box.merge(id(f[3]), n, Integer::sum);
                if (!f[4].isEmpty()) {
                    names.put(id(f[3]), f[4]);
                }
                key(f[2], number(f[0]));
            }
            case "DISCARDED" -> { // key n store reason: gone out of the store for good, once for a key
                int n = amount(f[3]);
                long has = stores.getOrDefault(f[4], 0L);
                if (keys.containsKey(f[2]) || has < n) {
                    throw new IllegalArgumentException("discarded already, or only " + has + " in " + f[4]);
                }
                stores.compute(f[4], (k, v) -> v == n ? null : v - n);
                key(f[2], number(f[0]));
            }
            case "=STORE" -> stores.put(f[2], number(f[3]));
            case "=KEY" -> key(f[2], number(f[3]));
            case "FREED" -> {
                Held h = held.remove(number(f[2]));
                box.merge(h.who, h.n, Integer::sum);
            }
            case "DROPPED" -> { // number uuid name n prev world x y z: he went, they lie there in stacks
                int n = amount(f[5]);
                long seq = number(f[2]);
                double x = Double.parseDouble(f[8]);
                double y = Double.parseDouble(f[9]);
                double z = Double.parseDouble(f[10]);
                op(id(f[3]), new Op(seq, number(f[6]), -n));
                for (int i = 0; n > 0; i++, n -= STACK) {
                    String id = seq + "-" + i;
                    ground.put(id, new Ground(id, Math.min(STACK, n), f[7], x, y, z));
                }
                names.put(id(f[3]), f[4]);
                last = Math.max(last, seq);
            }
            case "PICKED" -> { // number uuid name n prev ground: from the ground into his inventory
                int n = amount(f[5]);
                Ground g = ground.get(f[7]);
                if (g.n < n) {
                    throw new IllegalArgumentException("only " + g.n + " lie there");
                }
                op(id(f[3]), new Op(number(f[2]), number(f[6]), n));
                if (g.n == n) {
                    ground.remove(g.id);
                } else {
                    ground.put(g.id, new Ground(g.id, g.n - n, g.world, g.x, g.y, g.z));
                }
                names.put(id(f[3]), f[4]);
                last = Math.max(last, number(f[2]));
            }
            case "GONE" -> { // ground: burnt, despawned, fallen out of the world
                if (ground.remove(f[2]) == null) {
                    throw new IllegalArgumentException("nothing lies there");
                }
            }
            case "=GROUND" -> ground.put(f[2], new Ground(f[2], amount(f[3]), f[4], Double.parseDouble(f[5]), Double.parseDouble(f[6]), Double.parseDouble(f[7])));
            case "LEFT", "THROWN", "=SALE" -> { } // uuid name n where: only to know it. And what one has cost once
            case "MONEY" -> money.put(id(f[2]), number(f[3])); // uuid now
            case "CREDITS" -> { // uuid name before now reason: written before it counts, so after a crash it is there or it never was
                long now = Long.parseLong(f[5]);
                if (now < 0) {
                    throw new IllegalArgumentException(f[5]);
                }
                if (now == 0) {
                    credits.remove(id(f[2]));
                } else {
                    credits.put(id(f[2]), now);
                }
                if (!f[3].isEmpty()) {
                    names.put(id(f[2]), f[3]);
                }
            }
            case "MOVE" -> moved(id(f[2]), id(f[3]));
            // what a long file becomes
            case "=LAST" -> last = number(f[2]);
            case "=NAME" -> names.put(id(f[2]), f[3]);
            case "=ORDER" -> orders.put(number(f[2]), new Order(number(f[2]), id(f[3]), amount(f[4]), number(f[5]), sum(f[6])));
            case "=DUE" -> due.put(id(f[2]), number(f[3]));
            case "=OP" -> op(id(f[2]), new Op(number(f[3]), number(f[4]), Integer.parseInt(f[5])));
            case "=STATS" -> stats.put(id(f[2]), new Stats(number(f[3]), number(f[4]), number(f[5]), number(f[6]), number(f[7]), number(f[8])));
            default -> {
                if (!bourse.apply(f)) {
                    trades.apply(f);
                }
            }
        }
    }

    private void key(String key, long time) {
        keys.put(key, time);
        if (keys.size() > KEYS) {
            keys.remove(keys.keySet().iterator().next());
        }
    }

    private void stat(UUID who, Stats more) {
        stats.merge(who, more, Stats::and);
    }

    private void op(UUID who, Op op) {
        List<Op> all = ops.computeIfAbsent(who, k -> new ArrayList<>());
        all.add(op);
        if (all.size() > OPS) {
            all.remove(0);
        }
    }

    private Op find(UUID who, long seq) {
        return ops.getOrDefault(who, List.of()).stream().filter(o -> o.seq == seq).findFirst().orElseThrow();
    }

    /** It never was; what came after it follows on what was before. */
    private void forget(UUID who, Op old) {
        ops.get(who).remove(old);
        ops.get(who).replaceAll(o -> o.prev == old.seq ? new Op(o.seq, old.prev, o.delta) : o);
    }

    private void moved(UUID from, UUID to) {
        orders.replaceAll((k, o) -> o.buyer.equals(from) ? new Order(o.id, to, o.left, o.time, o.unit) : o); // it keeps its place
        merge(box, from, to, Integer::sum);
        merge(due, from, to, Long::sum);
        merge(money, from, to, Long::sum);
        merge(credits, from, to, Long::sum);
        merge(stats, from, to, Stats::and);
        merge(names, from, to, (a, b) -> a);
        trades.moved(from, to);
        bourse.moved(from, to);
        held.replaceAll((k, h) -> h.who.equals(from) ? new Held(h.id, to, h.n) : h);
        merge(ops, from, to, (a, b) -> {
            List<Op> all = new ArrayList<>(a);
            all.addAll(b);
            return all;
        });
    }

    static <T> void merge(Map<UUID, T> map, UUID from, UUID to, BinaryOperator<T> how) {
        T one = map.remove(from);
        if (one != null) {
            map.merge(to, one, how);
        }
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder(line("=LAST", last));
        names.forEach((k, v) -> b.append(line("=NAME", k, v)));
        trades.snapshot().forEach(f -> b.append(line(f)));
        bourse.snapshot().forEach(f -> b.append(line(f)));
        orders.values().forEach(o -> b.append(line("=ORDER", o.id, o.buyer, o.left, o.time, o.unit)));
        box.forEach((k, v) -> b.append(line("BOX", k, "", v, "carried over")));
        ground.values().forEach(g -> b.append(line("=GROUND", g.id, g.n, g.world, g.x, g.y, g.z)));
        spent.forEach(x -> b.append(line("=SPENT", x)));
        due.forEach((k, v) -> b.append(line("=DUE", k, v)));
        money.forEach((k, v) -> b.append(line("MONEY", k, v)));
        credits.forEach((k, v) -> b.append(line("CREDITS", k, "", v, v, "carried over")));
        stores.forEach((k, v) -> b.append(line("=STORE", k, v)));
        keys.forEach((k, v) -> b.append(line("=KEY", k, v)));
        ops.forEach((k, v) -> v.forEach(o -> b.append(line("=OP", k, o.seq, o.prev, o.delta))));
        stats.forEach((k, s) -> b.append(line("=STATS", k, s.found, s.sold, s.bought, s.earned, s.spent, s.newBought)));
        return b.toString();
    }

    // ---------------------------------------------------------------- for the trades

    public TradeBook trades() {
        return trades;
    }

    public BourseBook bourse() {
        return bourse;
    }

    long creditsOf(UUID who) {
        return credits.getOrDefault(who, 0L);
    }

    /** For a line of the exchange: never below 0, the line was checked before. */
    void credit(UUID who, String name, long delta) {
        long now = creditsOf(who) + delta;
        if (now < 0) {
            throw new IllegalArgumentException("credits below 0");
        }
        if (now == 0) {
            credits.remove(who);
        } else {
            credits.put(who, now);
        }
        if (name != null && !name.isEmpty()) {
            names.put(who, name);
        }
    }

    /** The number of a new change. @param prev the one the player carries: the file may be younger than he */
    long next(long prev) {
        return Math.max(last, prev) + 1;
    }

    void seen(long number) {
        last = Math.max(last, number);
    }

    /** He gets it as soon as there is an economy, see Trades. */
    void owe(UUID who, long cents) {
        due.merge(who, cents, Long::sum);
    }

    // ---------------------------------------------------------------- what is there

    public synchronized List<Order> orders() {
        return new ArrayList<>(orders.values());
    }

    public synchronized int box(UUID who) {
        return box.getOrDefault(who, 0);
    }

    public synchronized Map<UUID, Long> due() {
        return new HashMap<>(due);
    }

    public synchronized Stats stats(UUID who) {
        return stats.getOrDefault(who, Stats.NONE);
    }

    public synchronized String name(UUID who) {
        return names.getOrDefault(who, "?");
    }

    public synchronized long money(UUID who) {
        return money.getOrDefault(who, 0L);
    }

    public synchronized List<Try> holding() {
        return new ArrayList<>(holding.values());
    }

    public synchronized List<Try> paying() {
        return new ArrayList<>(paying.values());
    }

    // ---------------------------------------------------------------- changes; an IOException = nothing has changed

    /** @param paid the order stood when the server died, otherwise there was none */
    public synchronized void order(long hold, boolean paid) throws IOException {
        add(paid ? "ORDER" : "NOHOLD", hold);
    }

    /** Nobody orders pebbles any more: from now on every buyer is owed the money for the rest. @return what was closed now */
    public synchronized List<Order> closeOrders() throws IOException {
        List<Order> all = orders();
        for (Order o : all) {
            add("CANCEL", o.id);
        }
        return all;
    }

    public synchronized void box(UUID who, String name, int n, String reason) throws IOException {
        add("BOX", who, name == null ? "" : name, n, reason);
    }

    /** From the box into his inventory. @return the new number for him */
    public synchronized long out(UUID who, int n, long prev) throws IOException {
        if (box(who) < n) {
            throw new IOException("not so many in the box");
        }
        long id = Math.max(last, prev) + 1;
        add("OUT", id, who, n, prev);
        return id;
    }

    /**
     * Changes that his inventory does not know, the oldest first.
     *
     * @param carried the number in his saved inventory. One that fits nowhere was not made here (an old backup, somebody
     *                has deleted the file of the player): then nothing is guessed
     */
    public synchronized List<Op> open(UUID who, long carried) {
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

    /** They stay in the box. */
    public synchronized void back(UUID who, Op op) throws IOException {
        add("BACK", who, op.seq);
    }

    /** Somebody is about to get what he is owed. */
    public synchronized long pay(UUID who, long cents, String bank, double before) throws IOException {
        long id = last + 1;
        add("PAY", id, who, cents, bank, before);
        return id;
    }

    public synchronized void paid(long id, boolean done) throws IOException {
        add(done ? "PAID" : "NOTPAID", id);
    }

    public synchronized void told(UUID who) throws IOException {
        add("TOLD", who);
    }

    public synchronized void found(UUID who, String name, int n, String where) throws IOException {
        add("FOUND", who, name, n, where);
    }

    /** Another plugin or an admin gives him some or takes some away. @return the new number for him, his inventory changes now */
    public synchronized long hand(boolean given, UUID who, String name, int n, long prev, String reason) throws IOException {
        long id = Math.max(last, prev) + 1;
        add(given ? "GIVEN" : "TAKEN", id, who, name, n, prev, reason);
        return id;
    }

    /** Like {@link #hand}, but it has to end with {@link #release}. */
    public synchronized long hold(UUID who, String name, int n, long prev, String reason) throws IOException {
        long id = Math.max(last, prev) + 1;
        add("HELD", id, who, name, n, prev, reason);
        return id;
    }

    /** @param spent false = he gets them back. @return false when there is no such one (any more) */
    public synchronized boolean release(long id, boolean spent) throws IOException {
        if (!held.containsKey(id)) {
            return false;
        }
        add(spent ? "SPENT" : "FREED", id);
        return true;
    }

    /**
     * A hold ends: the pebbles lie in the store of another plugin from now on. Counts as confirmed.
     *
     * @return false when the hold is not open (any more) or the name is none
     */
    public synchronized boolean store(long id, String store) throws IOException {
        if (!held.containsKey(id) || store == null || !STORE.matcher(store).matches()) {
            return false;
        }
        add("STORED", id, store);
        return true;
    }

    /** How many lie in that store. */
    public synchronized long stored(String store) {
        return stores.getOrDefault(store, 0L);
    }

    public synchronized boolean delivered(String key) {
        return keys.containsKey(key);
    }

    /**
     * Out of a store into the box of a player, who gets them within a second or when he comes.
     *
     * @return true when it is done now or was done before with this key; false when the store has fewer, or a name or key is none
     */
    public synchronized boolean deliver(String key, UUID who, String name, int n, String store, String reason) throws IOException {
        if (key == null || !KEY.matcher(key).matches()) {
            return false;
        }
        if (keys.containsKey(key)) {
            return true;
        }
        if (n < 1 || store == null || stores.getOrDefault(store, 0L) < n) {
            return false;
        }
        add("DELIVERED", key, who, name == null ? "" : name, n, store, reason == null ? "" : reason);
        return true;
    }

    /**
     * Out of a store for good: nobody gets them.
     *
     * @return true when it is done now or was done before with this key; false when the store has fewer, or a name or key is none
     */
    public synchronized boolean discard(String key, int n, String store, String reason) throws IOException {
        if (key == null || !KEY.matcher(key).matches()) {
            return false;
        }
        if (keys.containsKey(key)) {
            return true;
        }
        if (n < 1 || store == null || stores.getOrDefault(store, 0L) < n) {
            return false;
        }
        add("DISCARDED", key, n, store, reason == null ? "" : reason);
        return true;
    }

    public synchronized boolean spent(long id) {
        return spent.contains(id);
    }

    /** The server has died in between: nobody will end these any more. @return what goes back */
    public synchronized List<Held> releaseAll() throws IOException {
        List<Held> all = new ArrayList<>(held.values());
        for (Held h : all) {
            add("FREED", h.id);
        }
        return all;
    }

    public synchronized void thrown(UUID who, String name, int n, String where) throws IOException {
        add("THROWN", who, name, n, where);
    }

    /** He goes, and they lie on the ground from now on. @return the new number for him, see {@link #ground(long)} */
    public synchronized long drop(UUID who, String name, int n, long prev, String world, double x, double y, double z) throws IOException {
        long id = Math.max(last, prev) + 1;
        add("DROPPED", id, who, name, n, prev, world, x, y, z);
        return id;
    }

    /** From the ground into his inventory. @return the new number for him; 0 = not so many of it lie there (any more) */
    public synchronized long pick(UUID who, String name, int n, long prev, String ground) throws IOException {
        Ground g = this.ground.get(ground);
        if (g == null || n < 1 || g.n < n) {
            return 0;
        }
        long id = Math.max(last, prev) + 1;
        add("PICKED", id, who, name, n, prev, ground);
        return id;
    }

    /** Nobody can pick them up any more. */
    public synchronized void gone(String id) throws IOException {
        if (ground.containsKey(id)) {
            add("GONE", id);
        }
    }

    /** Null when there is nothing (any more). */
    public synchronized Ground ground(String id) {
        return ground.get(id);
    }

    public synchronized List<Ground> ground() {
        return new ArrayList<>(ground.values());
    }

    /** The stacks of one {@link #drop}. */
    public synchronized List<Ground> ground(long drop) {
        return ground.values().stream().filter(g -> g.id.startsWith(drop + "-")).toList();
    }

    /** The money of this plugin itself. @return false when it would be below 0 */
    public synchronized boolean money(UUID who, long cents) throws IOException {
        if (cents < 0) {
            return false;
        }
        add("MONEY", who, cents);
        return true;
    }

    /** Whole credits of a player, also of one who is away. */
    public synchronized long credits(UUID who) {
        return credits.getOrDefault(who, 0L);
    }

    /**
     * More or fewer credits: one line, written before it counts.
     *
     * @param name may be null
     * @return the new balance, or -1 when it would be below 0 or too big; then nothing has changed
     * @throws IOException when it cannot be written: then nothing has changed
     */
    public synchronized long credits(UUID who, String name, long delta, String reason) throws IOException {
        long before = credits(who);
        long now = before + delta;
        if (delta == 0 || now < 0 || delta > 0 && now < before || now > MOST) {
            return delta == 0 ? before : -1;
        }
        add("CREDITS", who, name == null ? "" : name, before, now, reason == null ? "" : reason);
        return now;
    }

    /** A new id for the same player. @return false when there is nothing of the old one */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        boolean any = !from.equals(to) && (box.containsKey(from) || due.containsKey(from) || money.containsKey(from) || credits.containsKey(from) || trades.any(from) || bourse.any(from) || ops.containsKey(from) || stats.containsKey(from)
                || orders.values().stream().anyMatch(o -> o.buyer.equals(from)));
        if (any) {
            add("MOVE", from, to);
        }
        sync();
        return any;
    }

    /** So that also a power cut loses nothing of what was written before. */
    public synchronized void sync() throws IOException {
        if (unsynced && out != null) {
            out.getFD().sync();
            unsynced = false;
        }
    }

    public synchronized void close() throws IOException {
        if (out != null) {
            try {
                sync();
            } finally {
                out.close();
                out = null;
            }
        }
    }
}
