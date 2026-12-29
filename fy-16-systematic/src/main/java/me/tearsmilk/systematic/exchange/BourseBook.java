package me.tearsmilk.systematic.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The credits exchange, in the same journal as the credits and the money that is owed, so that one line moves all of it at
 * once. A player orders credits and pays the coins at once; others sell him credits from their own and get the coins. No
 * Bukkit.
 *
 * <pre>
 * BPAY id uuid name n rate cents bank before    he is paying for an order: open until BOPEN or BNOPAY
 * BOPEN id                                      paid: the order counts from now on
 * BNOPAY id                                     not paid: as if it never was
 * BFILL order seller name n                     credits from the seller to the owner, coins (n x rate) owed to the seller
 * BEND id why                                   ended (time is up, cancelled): the coins of what is left are owed to the owner
 * BTOLD uuid                                    he was told what happened while he was away
 * </pre>
 */
public final class BourseBook {

    /**
     * @param wanted credits he asked for at the start
     * @param left   credits he still wants
     * @param rate   whole coins for one credit
     * @param since  when it began to count, milliseconds
     */
    public record Order(long id, UUID owner, String name, int wanted, int left, long rate, long since) {
        /** Coins that are still in it, whole coins. */
        public long coins() {
            return left * rate;
        }
    }

    /** Money on its way from a player for an order. */
    public record Paying(long id, UUID who, String name, int n, long rate, long cents, String bank, double before) {}

    /** What happened while he was away: somebody sold him credits, or an order ended. @param n credits, @param coins whole coins */
    public record Note(String kind, String who, int n, long coins) {}

    private final Ledger ledger;
    private final Map<Long, Order> orders = new LinkedHashMap<>();
    private final Map<Long, Paying> paying = new LinkedHashMap<>();
    private final Map<UUID, List<Note>> notes = new HashMap<>();

    BourseBook(Ledger ledger) {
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

    /** @return false when the line is not one of these */
    boolean apply(String[] f) {
        long time = Long.parseLong(f[0]);
        switch (f[1]) {
            case "BPAY" -> {
                long id = Long.parseLong(f[2]);
                Paying p = new Paying(id, id(f[3]), f[4], amount(f[5]), Long.parseLong(f[6]), Long.parseLong(f[7]), f[8], Double.parseDouble(f[9]));
                if (p.rate < 1 || p.cents != p.n * p.rate * 100) {
                    throw new IllegalArgumentException("wrong sum");
                }
                paying.put(id, p);
                ledger.seen(id);
            }
            case "BOPEN" -> {
                Paying p = paying.remove(Long.parseLong(f[2]));
                if (p == null) {
                    throw new IllegalArgumentException("no payment");
                }
                orders.put(p.id, new Order(p.id, p.who, p.name, p.n, p.n, p.rate, time));
            }
            case "BNOPAY" -> {
                if (paying.remove(Long.parseLong(f[2])) == null) {
                    throw new IllegalArgumentException("no payment");
                }
            }
            case "BFILL" -> {
                Order o = orders.get(Long.parseLong(f[2]));
                UUID seller = id(f[3]);
                int n = amount(f[5]);
                if (o == null || o.left < n || o.owner.equals(seller) || ledger.creditsOf(seller) < n) {
                    throw new IllegalArgumentException("cannot be filled");
                }
                ledger.credit(seller, f[4], -n);
                ledger.credit(o.owner, o.name, n);
                ledger.owe(seller, n * o.rate * 100);
                if (o.left == n) {
                    orders.remove(o.id);
                } else {
                    orders.put(o.id, new Order(o.id, o.owner, o.name, o.wanted, o.left - n, o.rate, o.since));
                }
                notes.computeIfAbsent(o.owner, k -> new ArrayList<>()).add(new Note("bought", f[4], n, n * o.rate));
            }
            case "BEND" -> {
                Order o = orders.remove(Long.parseLong(f[2]));
                if (o == null) {
                    throw new IllegalArgumentException("no order");
                }
                ledger.owe(o.owner, o.coins() * 100);
                notes.computeIfAbsent(o.owner, k -> new ArrayList<>()).add(new Note(f.length > 3 && !f[3].isEmpty() ? f[3] : "ended", "", o.left, o.coins()));
            }
            case "BTOLD" -> notes.remove(id(f[2]));
            case "=BORDER" -> { // id owner name wanted left rate since
                long id = Long.parseLong(f[2]);
                orders.put(id, new Order(id, id(f[3]), f[4], amount(f[5]), amount(f[6]), Long.parseLong(f[7]), Long.parseLong(f[8])));
                ledger.seen(id);
            }
            case "=BNOTE" -> notes.computeIfAbsent(id(f[2]), k -> new ArrayList<>()).add(new Note(f[3], f[4], Integer.parseInt(f[5]), Long.parseLong(f[6])));
            default -> {
                return false;
            }
        }
        return true;
    }

    boolean quiet() {
        return paying.isEmpty();
    }

    List<Object[]> snapshot() {
        List<Object[]> out = new ArrayList<>();
        orders.values().forEach(o -> out.add(new Object[] {"=BORDER", o.id, o.owner, o.name, o.wanted, o.left, o.rate, o.since}));
        notes.forEach((who, all) -> all.forEach(n -> out.add(new Object[] {"=BNOTE", who, n.kind, n.who, n.n, n.coins})));
        return out;
    }

    boolean any(UUID who) {
        return orders.values().stream().anyMatch(o -> o.owner.equals(who)) || notes.containsKey(who) || paying.values().stream().anyMatch(p -> p.who.equals(who));
    }

    void moved(UUID from, UUID to) {
        boolean has = orders.values().stream().anyMatch(o -> o.owner.equals(to));
        for (Order o : new ArrayList<>(orders.values())) {
            if (o.owner.equals(from)) {
                if (has) { // one order a player: the moved one ends, its coins are owed back
                    orders.remove(o.id);
                    ledger.owe(to, o.coins() * 100);
                    notes.computeIfAbsent(to, k -> new ArrayList<>()).add(new Note("ended", "", o.left, o.coins()));
                } else {
                    orders.put(o.id, new Order(o.id, to, o.name, o.wanted, o.left, o.rate, o.since));
                    has = true;
                }
            }
        }
        paying.replaceAll((k, p) -> p.who.equals(from) ? new Paying(p.id, to, p.name, p.n, p.rate, p.cents, p.bank, p.before) : p);
        List<Note> n = notes.remove(from);
        if (n != null) {
            notes.computeIfAbsent(to, k -> new ArrayList<>()).addAll(n);
        }
    }

    // ---------------------------------------------------------------- what is there

    /** Active orders, the highest rate first. */
    public List<Order> orders() {
        synchronized (ledger) {
            List<Order> all = new ArrayList<>(orders.values());
            all.sort(Comparator.comparingLong(Order::rate).reversed().thenComparingLong(Order::id));
            return all;
        }
    }

    public Order order(long id) {
        synchronized (ledger) {
            return orders.get(id);
        }
    }

    /** His active order, or null. */
    public Order mine(UUID who) {
        synchronized (ledger) {
            return orders.values().stream().filter(o -> o.owner.equals(who)).findFirst().orElse(null);
        }
    }

    /** Whether he is paying for an order right now. */
    public boolean busy(UUID who) {
        synchronized (ledger) {
            return paying.values().stream().anyMatch(p -> p.who.equals(who));
        }
    }

    public List<Paying> paying() {
        synchronized (ledger) {
            return new ArrayList<>(paying.values());
        }
    }

    /**
     * The highest rate of an active order, 0 = none. A payment left open by a crash does not count: a new order is paid in
     * the same tick as it is written, so two can never take the same rate.
     */
    public long top() {
        synchronized (ledger) {
            long top = 0;
            for (Order o : orders.values()) {
                top = Math.max(top, o.rate);
            }
            return top;
        }
    }

    public List<Note> notes(UUID who) {
        synchronized (ledger) {
            return new ArrayList<>(notes.getOrDefault(who, List.of()));
        }
    }

    // ---------------------------------------------------------------- changes

    /** The first step of an order: the money is about to be taken. @return its id */
    public long pay(UUID who, String name, int n, long rate, String bank, double before) throws IOException {
        synchronized (ledger) {
            long id = ledger.next(0);
            ledger.add("BPAY", id, who, name == null ? "" : name, n, rate, n * rate * 100, bank, before);
            return id;
        }
    }

    /** @param paid whether the money was taken */
    public void paid(long id, boolean paid) throws IOException {
        synchronized (ledger) {
            if (paying.containsKey(id)) {
                ledger.add(paid ? "BOPEN" : "BNOPAY", id);
            }
        }
    }

    /**
     * He sells credits to an order. One line: his credits go, the owner has them, the coins are owed to him.
     *
     * @return false when it cannot be done (the order has fewer left, it is his own, he has fewer credits)
     */
    public boolean fill(long order, UUID seller, String name, int n) throws IOException {
        synchronized (ledger) {
            Order o = orders.get(order);
            if (o == null || n < 1 || o.left < n || o.owner.equals(seller) || ledger.creditsOf(seller) < n) {
                return false;
            }
            ledger.add("BFILL", order, seller, name == null ? "" : name, n);
            return true;
        }
    }

    /** It ends: what is left is owed to its owner as coins. @return false when it is not active */
    public boolean end(long id, String why) throws IOException {
        synchronized (ledger) {
            if (!orders.containsKey(id)) {
                return false;
            }
            ledger.add("BEND", id, why == null ? "" : why);
            return true;
        }
    }

    public void told(UUID who) throws IOException {
        synchronized (ledger) {
            if (notes.containsKey(who)) {
                ledger.add("BTOLD", who);
            }
        }
    }

    /** For the tests. */
    Map<Long, Order> all() {
        return orders;
    }
}
