package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.logging.Logger;

/**
 * What the exchange owes to whom. The file is journal and store in one: every change is one line, written before it counts,
 * and reading all lines again gives the same. What cannot be written does not happen. Sums are hundredths. No Bukkit.
 *
 * <p>Pebbles in an inventory are saved by the server at another time than this file. So every change of an inventory has a
 * number, the player carries the number of his last one, and after a crash {@link #open} tells which ones he does not have.
 */
public final class Ledger {

    /**
     * @param left how many are not sold yet
     * @param unit what the seller wants for one, hundredths
     */
    public record Offer(long id, UUID seller, int left, long time, long unit) {}

    /** @param n of the offer with this number */
    public record Fill(long offer, int n) {}

    /** Some pebbles that changed hands. */
    public record Sale(long time, int n, long unit) {}

    /**
     * A change of an inventory.
     *
     * @param prev  the number he carried before
     * @param delta pebbles that came out of the box, or below 0 those that went into the offer with the same number
     */
    public record Op(long seq, long prev, int delta) {}

    /**
     * Money that was on its way when the server died.
     *
     * @param cents all of it
     * @param fills what he buys, empty for other payments
     */
    public record Try(long id, UUID who, long cents, String bank, double before, List<Fill> fills) {
        public int amount() {
            return fills.stream().mapToInt(Fill::n).sum();
        }
    }

    /** @param newSold sold since he has last been told */
    public record Stats(long found, long sold, long bought, long earned, long spent, long newSold, long newEarned) {
        static final Stats NONE = new Stats(0, 0, 0, 0, 0, 0, 0);

        Stats and(Stats o) {
            return new Stats(found + o.found, sold + o.sold, bought + o.bought, earned + o.earned, spent + o.spent, newSold + o.newSold, newEarned + o.newEarned);
        }
    }

    private static final String END = "\t.";
    private static final int LONG = 20_000;
    /** More changes of one player are never open at once: he is saved after each. */
    private static final int OPS = 8;
    /** Hundredths; more is not exact any more in the money of other plugins. */
    private static final long MOST = 1_000_000_000_000_00L;
    private static final long DAY = 86_400_000L;
    /** So many of the last sales are kept however old they are. */
    private static final int SALES = 20;

    private final File file;
    private final Map<Long, Offer> offers = new LinkedHashMap<>();
    private final Map<UUID, Integer> box = new HashMap<>();
    private final Map<UUID, Long> due = new HashMap<>();
    private final Map<UUID, List<Op>> ops = new HashMap<>();
    private final Map<UUID, Stats> stats = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Long> money = new HashMap<>();
    private final Map<Long, Try> buying = new LinkedHashMap<>();
    private final Map<Long, Try> paying = new LinkedHashMap<>();
    private final Map<Long, Try> fees = new LinkedHashMap<>();
    /** The newest last. */
    private final Deque<Sale> sales = new ArrayDeque<>();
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
        if (lines > LONG && buying.isEmpty() && paying.isEmpty() && fees.isEmpty()) {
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

    private void add(Object... fields) throws IOException {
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
            case "OFFER" -> { // number seller name n prev unit fee
                UUID who = id(f[3]);
                Offer o = new Offer(number(f[2]), who, amount(f[5]), number(f[0]), sum(f[7]));
                fees.remove(number(f[8]));
                op(who, new Op(o.id, number(f[6]), -o.left));
                offers.put(o.id, o);
                names.put(who, f[4]);
                last = Math.max(last, o.id);
            }
            case "CANCEL", "EXPIRED" -> { // offer
                Offer o = offers.remove(number(f[2]));
                box.merge(o.seller, o.left, Integer::sum);
            }
            case "SHORT" -> { // uuid number n: he did not have so many after the crash
                int n = amount(f[4]);
                Op old = find(id(f[2]), number(f[3]));
                change(id(f[2]), old, new Op(old.seq, old.prev, old.delta + n));
                Offer o = offers.get(old.seq);
                if (o != null) {
                    left(o, Math.max(0, o.left - n));
                }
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
                change(id(f[2]), old, null);
                box.merge(id(f[2]), old.delta, Integer::sum);
            }
            case "TRY" -> { // number buyer name cents bank before offer:n,offer:n
                Try t = new Try(number(f[2]), id(f[3]), sum(f[5]), f[6], Double.parseDouble(f[7]), Arrays.stream(f[8].split(",")).map(x -> x.split(":")).map(x -> new Fill(number(x[0]), amount(x[1]))).toList());
                buying.put(t.id, t);
                names.put(t.who, f[4]);
                last = Math.max(last, t.id);
            }
            case "FAIL" -> buying.remove(number(f[2]));
            case "BOUGHT" -> bought(buying.get(number(f[2])), number(f[0]));
            case "FEE" -> { // number uuid cents bank before
                Try t = new Try(number(f[2]), id(f[3]), number(f[4]), f[5], Double.parseDouble(f[6]), List.of());
                fees.put(t.id, t);
                last = Math.max(last, t.id);
            }
            case "NOFEE" -> fees.remove(number(f[2])); // he has not paid it
            case "FEEBACK" -> { // he has, and there was no offer
                Try t = fees.remove(number(f[2]));
                due.merge(t.who, t.cents, Long::sum);
            }
            case "PAY" -> { // number uuid cents bank before
                Try t = new Try(number(f[2]), id(f[3]), number(f[4]), f[5], Double.parseDouble(f[6]), List.of());
                paying.put(t.id, t);
                last = Math.max(last, t.id);
            }
            case "NOTPAID" -> paying.remove(number(f[2]));
            case "PAID" -> {
                Try t = paying.remove(number(f[2]));
                due.computeIfPresent(t.who, (k, v) -> v <= t.cents ? null : v - t.cents);
            }
            case "TOLD" -> stats.computeIfPresent(id(f[2]), (k, s) -> new Stats(s.found, s.sold, s.bought, s.earned, s.spent, 0, 0));
            case "FOUND" -> stat(id(f[2]), new Stats(amount(f[4]), 0, 0, 0, 0, 0, 0)); // uuid name n where
            case "TAKEN", "GIVEN" -> { } // uuid name n reason: only to know it
            case "MONEY" -> money.put(id(f[2]), number(f[3])); // uuid now
            case "MOVE" -> moved(id(f[2]), id(f[3]));
            // what a long file becomes
            case "=LAST" -> last = number(f[2]);
            case "=NAME" -> names.put(id(f[2]), f[3]);
            case "=OFFER" -> offers.put(number(f[2]), new Offer(number(f[2]), id(f[3]), amount(f[4]), number(f[5]), sum(f[6])));
            case "=SALE" -> sales.add(new Sale(number(f[2]), amount(f[3]), sum(f[4])));
            case "=DUE" -> due.put(id(f[2]), number(f[3]));
            case "=OP" -> op(id(f[2]), new Op(number(f[3]), number(f[4]), Integer.parseInt(f[5])));
            case "=STATS" -> stats.put(id(f[2]), new Stats(number(f[3]), number(f[4]), number(f[5]), number(f[6]), number(f[7]), number(f[8]), number(f[9])));
            default -> throw new IllegalArgumentException(f[1]);
        }
    }

    private void bought(Try t, long now) {
        if (!there(t.fills, t.who)) {
            throw new IllegalArgumentException("not for sale: " + t.fills);
        }
        for (Fill f : t.fills) {
            Offer o = offers.get(f.offer);
            left(o, o.left - f.n);
            long sum = f.n * o.unit;
            due.merge(o.seller, sum, Long::sum);
            stat(o.seller, new Stats(0, f.n, 0, sum, 0, f.n, sum));
            sales.add(new Sale(now, f.n, o.unit));
        }
        while (sales.size() > SALES && sales.getFirst().time < now - DAY) {
            sales.removeFirst();
        }
        box.merge(t.who, t.amount(), Integer::sum);
        stat(t.who, new Stats(0, 0, t.amount(), 0, t.cents, 0, 0));
        buying.remove(t.id);
    }

    /** Whether all of it can be bought by him now. */
    public synchronized boolean there(List<Fill> fills, UUID buyer) {
        return !fills.isEmpty() && fills.stream().map(Fill::offer).distinct().count() == fills.size()
                && fills.stream().allMatch(f -> offers.containsKey(f.offer) && offers.get(f.offer).left >= f.n && !offers.get(f.offer).seller.equals(buyer));
    }

    private void left(Offer o, int n) {
        if (n == 0) {
            offers.remove(o.id);
        } else {
            offers.replace(o.id, new Offer(o.id, o.seller, n, o.time, o.unit));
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

    /** @param next null = it never was; what came after it follows on what was before */
    private void change(UUID who, Op old, Op next) {
        ops.get(who).replaceAll(o -> o == old ? next : next == null && o.prev == old.seq ? new Op(o.seq, old.prev, o.delta) : o);
        ops.get(who).removeIf(o -> o == null);
    }

    private void moved(UUID from, UUID to) {
        offers.replaceAll((k, o) -> o.seller.equals(from) ? new Offer(o.id, to, o.left, o.time, o.unit) : o); // it keeps its place
        merge(box, from, to, Integer::sum);
        merge(due, from, to, Long::sum);
        merge(money, from, to, Long::sum);
        merge(stats, from, to, Stats::and);
        merge(names, from, to, (a, b) -> a);
        merge(ops, from, to, (a, b) -> {
            List<Op> all = new ArrayList<>(a);
            all.addAll(b);
            return all;
        });
    }

    private static <T> void merge(Map<UUID, T> map, UUID from, UUID to, BinaryOperator<T> how) {
        T one = map.remove(from);
        if (one != null) {
            map.merge(to, one, how);
        }
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder(line("=LAST", last));
        names.forEach((k, v) -> b.append(line("=NAME", k, v)));
        offers.values().forEach(o -> b.append(line("=OFFER", o.id, o.seller, o.left, o.time, o.unit)));
        sales.forEach(x -> b.append(line("=SALE", x.time, x.n, x.unit)));
        box.forEach((k, v) -> b.append(line("BOX", k, "", v, "carried over")));
        due.forEach((k, v) -> b.append(line("=DUE", k, v)));
        money.forEach((k, v) -> b.append(line("MONEY", k, v)));
        ops.forEach((k, v) -> v.forEach(o -> b.append(line("=OP", k, o.seq, o.prev, o.delta))));
        stats.forEach((k, s) -> b.append(line("=STATS", k, s.found, s.sold, s.bought, s.earned, s.spent, s.newSold, s.newEarned)));
        return b.toString();
    }

    // ---------------------------------------------------------------- what is there

    /** The cheapest first, of the same price the oldest. */
    public synchronized List<Offer> offers() {
        List<Offer> out = new ArrayList<>(offers.values());
        out.sort(Comparator.comparingLong(Offer::unit).thenComparingLong(Offer::id));
        return out;
    }

    public synchronized Offer offer(long id) {
        return offers.get(id);
    }

    /** From the cheapest upwards. @return as many as there are, at most n */
    public synchronized List<Fill> cheapest(UUID buyer, int n) {
        List<Fill> out = new ArrayList<>();
        int need = n;
        for (Offer o : offers()) {
            if (need > 0 && !o.seller.equals(buyer)) {
                out.add(new Fill(o.id, Math.min(need, o.left)));
                need -= Math.min(need, o.left);
            }
        }
        return out;
    }

    /** What these cost, hundredths; 0 when one of them is not there any more. */
    public synchronized long cost(List<Fill> fills) {
        return fills.stream().allMatch(f -> offers.containsKey(f.offer)) ? fills.stream().mapToLong(f -> f.n * offers.get(f.offer).unit).sum() : 0;
    }

    /** Hundredths, 0 = nothing is for sale. */
    public synchronized long lowest() {
        return offers.values().stream().mapToLong(Offer::unit).min().orElse(0);
    }

    /** What one has cost on average in the last 24 hours, hundredths; 0 = nothing was sold. */
    public synchronized long average(long now) {
        List<Sale> day = sales.stream().filter(x -> x.time > now - DAY).toList();
        long n = day.stream().mapToLong(Sale::n).sum();
        return n == 0 ? 0 : Math.round(day.stream().mapToDouble(x -> (double) x.n * x.unit).sum() / n);
    }

    public synchronized long soldToday(long now) {
        return sales.stream().filter(x -> x.time > now - DAY).mapToLong(Sale::n).sum();
    }

    /** The newest first. */
    public synchronized List<Sale> lastSales(int most) {
        List<Sale> out = new ArrayList<>(sales).reversed();
        return List.copyOf(out.subList(0, Math.min(most, out.size())));
    }

    /** What he can buy: not his own. */
    public synchronized int forSale(UUID buyer) {
        return offers.values().stream().filter(o -> !o.seller.equals(buyer)).mapToInt(Offer::left).sum();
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

    public synchronized List<Try> buying() {
        return new ArrayList<>(buying.values());
    }

    public synchronized List<Try> paying() {
        return new ArrayList<>(paying.values());
    }

    public synchronized List<Try> fees() {
        return new ArrayList<>(fees.values());
    }

    // ---------------------------------------------------------------- changes; an IOException = nothing has changed

    /**
     * @param unit what he wants for one, hundredths
     * @param prev the number the player carries now
     * @param fee  number of the fee he has paid, 0 = none
     * @return the new number for him; his pebbles go now
     */
    public synchronized long offer(UUID seller, String name, int n, long unit, long prev, long fee) throws IOException {
        if (n < 1 || unit < 1 || unit > MOST / n) {
            throw new IOException("no such price");
        }
        long id = Math.max(last, prev) + 1; // the file may be younger than the player
        add("OFFER", id, seller, name, n, prev, unit, fee);
        return id;
    }

    /** A fee is about to be taken. */
    public synchronized long fee(UUID who, long cents, String bank, double before) throws IOException {
        long id = last + 1;
        add("FEE", id, who, cents, bank, before);
        return id;
    }

    /** There is no offer for it. @param paid he gets it back with what he is owed */
    public synchronized void noOffer(long fee, boolean paid) throws IOException {
        add(paid ? "FEEBACK" : "NOFEE", fee);
    }

    /** Offers that are older than this go into the boxes of their sellers. @return the sellers */
    public synchronized List<UUID> expire(long before) throws IOException {
        List<UUID> out = new ArrayList<>();
        for (Offer o : new ArrayList<>(offers.values())) {
            if (o.time < before) {
                add("EXPIRED", o.id);
                out.add(o.seller);
            }
        }
        return out;
    }

    /** What is left of it goes into the box. */
    public synchronized boolean cancel(long offer, UUID seller) throws IOException {
        Offer o = offers.get(offer);
        if (o == null || !o.seller.equals(seller)) {
            return false;
        }
        add("CANCEL", offer);
        return true;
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

    /** He had fewer than he offered. */
    public synchronized void missing(UUID who, Op op, int n) throws IOException {
        add("SHORT", who, op.seq, n);
    }

    /** The money is about to be taken. */
    public synchronized long buy(UUID buyer, String name, List<Fill> fills, long cents, String bank, double before) throws IOException {
        if (!there(fills, buyer) || cents < 1 || cents > MOST) {
            throw new IOException("not for sale");
        }
        long id = last + 1;
        add("TRY", id, buyer, name, cents, bank, before, String.join(",", fills.stream().map(f -> f.offer + ":" + f.n).toList()));
        return id;
    }

    /** He has not paid. */
    public synchronized void fail(long id) throws IOException {
        add("FAIL", id);
    }

    /** He has paid: the pebbles are in his box, the sellers are owed the money. */
    public synchronized void bought(long id) throws IOException {
        if (!there(buying.get(id).fills, buying.get(id).who)) {
            throw new IOException("not for sale any more");
        }
        add("BOUGHT", id);
    }

    /** A seller is about to get what he is owed. */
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

    /** Another plugin or an admin. */
    public synchronized void note(boolean given, UUID who, String name, int n, String reason) throws IOException {
        add(given ? "GIVEN" : "TAKEN", who, name, n, reason);
    }

    /** The money of this plugin itself. @return false when it would be below 0 */
    public synchronized boolean money(UUID who, long cents) throws IOException {
        if (cents < 0) {
            return false;
        }
        add("MONEY", who, cents);
        return true;
    }

    /** A new id for the same player. @return false when there is nothing of the old one */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        boolean any = !from.equals(to) && (box.containsKey(from) || due.containsKey(from) || money.containsKey(from) || ops.containsKey(from) || stats.containsKey(from)
                || offers.values().stream().anyMatch(o -> o.seller.equals(from)));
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
