package me.tearsmilk.auctionfy.core;

import me.tearsmilk.auctionfy.money.Bank;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * A server without Bukkit: inventories, the files of the players, an economy and Systematic. Its two threads are queues
 * that a test empties step by step in any order, and it can die between two steps. Several of them may share a database.
 */
final class World {

    static final int SIZE = 20;

    /** What the file of a player has. */
    private static final class File1 {
        final Map<Byte, Integer> things = new TreeMap<>();
        long number;
        Hands.Limbo limbo;

        File1 copy() {
            File1 f = new File1();
            f.things.putAll(things);
            f.number = number;
            f.limbo = limbo;
            return f;
        }

        int all() {
            return things.values().stream().mapToInt(n -> n).sum();
        }
    }

    final Random random;
    final File dir;
    final String name;
    final Map<UUID, File1> saved = new HashMap<>();
    final Map<UUID, File1> live = new HashMap<>();
    final Map<UUID, Object> sessions = new HashMap<>();
    /** Of all servers. */
    final Map<UUID, Double> coins;
    final Deque<Runnable> main = new ArrayDeque<>();
    final Deque<Runnable> disk = new ArrayDeque<>();
    final List<String> said = new ArrayList<>();
    /** Who was the last to buy or win this kind of thing. */
    final Map<Byte, UUID> owners = new HashMap<>();
    /** A mistake somewhere: saying this throws. */
    String breaks = "";
    final StringBuilder log = new StringBuilder();
    final Logger logger = Logger.getAnonymousLogger();
    final long[] clock;
    final Systematic stones = new Systematic();
    boolean bankRefuses;
    int size = SIZE;
    Desk.Options options = new Desk.Options(0, 1_000_000_000, true, 30);
    Db db;
    Store store;
    Purse purse;
    Desk desk;

    /** The coins are the same on all servers here, that is stricter than it is in the game. */
    World(File dir, String name, Random random, Map<UUID, Double> coins, long[] clock) throws Exception {
        this.dir = dir;
        this.name = name;
        this.random = random;
        this.coins = coins;
        this.clock = clock;
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.append(r.getMessage()).append('\n');
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        boot();
    }

    /** jdbc:mysql://... from the outside: the same tests with a real server. */
    static final String MYSQL = System.getenv("AUCTION_MYSQL");

    static Db open(File dir) {
        if (MYSQL != null) {
            String prefix = "t" + Integer.toHexString(dir.getPath().hashCode()) + "_";
            return new Db(() -> DriverManager.getConnection(MYSQL), false, prefix);
        }
        return new Db(() -> lite(new File(dir, "auction.db")), true, "ah_");
    }

    static Connection lite(File file) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file.getPath());
    }

    private String token = "";
    /** Things this server cannot read. */
    byte unreadable;

    void boot() throws Exception {
        String lastToken = token;
        token = UUID.randomUUID().toString();
        db = open(dir);
        store = new Store(db, name);
        purse = new Purse(new File(dir, "money-" + name + ".txt"), id -> new Purses(), logger);
        desk = new Desk(store, purse, new Inventories(), stones, new Ears(), main::add, disk::add, () -> clock[0], () -> options, logger, token, lastToken);
        desk.tick();
    }

    /** Everything that was only in the memory is gone. */
    void crash() throws Exception {
        main.clear();
        disk.clear();
        live.clear();
        sessions.clear();
        stones.crash();
        db.close();
        purse.close();
        boot();
    }

    /** One step of one of the two threads. @return whether there was one */
    boolean step() {
        Deque<Runnable> q = main.isEmpty() ? disk : disk.isEmpty() || random.nextBoolean() ? main : disk;
        Runnable r = q.poll();
        if (r != null) {
            r.run();
        }
        return r != null;
    }

    void run() {
        for (int i = 0; step(); i++) {
            if (i > 100_000) {
                throw new AssertionError("it never ends");
            }
        }
    }

    /** As much time as the auction needs to come to rest. */
    void rest() {
        for (int i = 0; i < 6; i++) {
            clock[0] += 4000;
            desk.tick();
            run();
        }
    }

    void join(UUID who, String name) {
        live.put(who, saved.computeIfAbsent(who, k -> new File1()).copy());
        sessions.put(who, new Object());
        desk.name(who, name);
        desk.enter(who);
    }

    void save(UUID who) {
        saved.put(who, live.get(who).copy());
    }

    /** As the server does it from time to time, and tells the auction. */
    void write(UUID who) {
        save(who);
        desk.saved(who);
    }

    void quit(UUID who) {
        save(who);
        live.remove(who);
        sessions.remove(who);
        desk.leave(who);
    }

    void put(UUID who, int thing, int n) {
        live.get(who).things.merge((byte) thing, n, Integer::sum);
    }

    int has(UUID who, int thing) {
        return live.get(who).things.getOrDefault((byte) thing, 0);
    }

    /** What he puts up comes from here. */
    int hand;
    int handful;

    void sell(UUID who, int thing, int n, Desk.Draft d) {
        hand = thing;
        handful = n;
        desk.sell(who, d, 0);
    }

    /** Everything of one kind that this server holds for players. */
    long things(int thing) {
        long n = 0;
        Set<UUID> all = new HashSet<>(saved.keySet());
        all.addAll(live.keySet());
        for (UUID u : all) {
            File1 f = live.getOrDefault(u, saved.get(u));
            n += f.things.getOrDefault((byte) thing, 0) + (f.limbo != null && f.limbo.item()[0] == thing ? f.limbo.amount() : 0);
        }
        return n;
    }

    /** What lies in the database. */
    static long stored(Store store, Db db, int thing) throws Exception {
        long[] n = {0};
        byte[] want = {(byte) thing};
        db.look(tx -> {
            for (String sql : new String[] {"SELECT item, amount FROM {p}lots WHERE state < 2", "SELECT item, amount FROM {p}box WHERE state <> 2",
                "SELECT l.item, d.amount FROM {p}deals d JOIN {p}lots l ON l.id = d.lot"}) {
                tx.all(sql, r -> {
                    n[0] += Arrays.equals(r.getBytes(1), want) ? r.getInt(2) : 0;
                    return null;
                });
            }
            return null;
        });
        return n[0];
    }

    /** Coins of players in the database: owed, or in the highest bids. */
    static long owed(Db db) throws Exception {
        return db.look(tx -> tx.all("SELECT coins FROM {p}due", r -> r.getLong(1)).stream().mapToLong(c -> c).sum()
                + tx.all("SELECT price, step, ladder FROM {p}lots WHERE state = 1 AND bids = 1", r -> {
                    List<Lot.Rung> l = Lot.read(r.getString(3));
                    return l.isEmpty() ? 0L : r.getLong(1) + r.getLong(2) * l.get(l.size() - 1).upto();
                }).stream().mapToLong(c -> c).sum());
    }

    private final class Purses implements Bank {
        @Override
        public String id() {
            return "purse";
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public double balance(UUID player) {
            return coins.getOrDefault(player, 0D);
        }

        @Override
        public boolean take(UUID player, double sum) {
            if (bankRefuses || balance(player) < sum) {
                return false;
            }
            coins.merge(player, -sum, Double::sum);
            return true;
        }

        @Override
        public boolean give(UUID player, double sum) {
            if (bankRefuses) {
                return false;
            }
            coins.merge(player, sum, Double::sum);
            return true;
        }

        @Override
        public boolean whole() {
            return true;
        }
    }

    private final class Inventories implements Hands {
        @Override
        public Object session(UUID who) {
            return sessions.get(who);
        }

        @Override
        public long number(UUID who) {
            return live.get(who).number;
        }

        @Override
        public void number(UUID who, long number) {
            if (number <= live.get(who).number) {
                throw new AssertionError("numbers only grow: " + number);
            }
            live.get(who).number = number;
        }

        @Override
        public Limbo limbo(UUID who) {
            return live.get(who).limbo;
        }

        @Override
        public Limbo toLimbo(UUID who, String nonce) {
            File1 f = live.get(who);
            if (f.limbo != null || f.things.getOrDefault((byte) hand, 0) < handful) {
                throw new AssertionError("not there");
            }
            f.things.merge((byte) hand, -handful, Integer::sum);
            f.limbo = new Limbo(nonce, new byte[] {(byte) hand}, handful);
            return f.limbo;
        }

        @Override
        public void clearLimbo(UUID who) {
            live.get(who).limbo = null;
        }

        @Override
        public boolean readable(byte[] item) {
            return item[0] != unreadable;
        }

        @Override
        public boolean fits(UUID who, byte[] item, int amount) {
            return readable(item) && live.get(who).all() + amount <= size;
        }

        @Override
        public void add(UUID who, byte[] item, int amount) {
            live.get(who).things.merge(item[0], amount, Integer::sum);
        }

        @Override
        public int remove(UUID who, byte[] item, int amount) {
            int n = Math.min(amount, live.get(who).things.getOrDefault(item[0], 0));
            live.get(who).things.merge(item[0], -n, Integer::sum);
            return n;
        }
    }

    private final class Ears implements Desk.Voice {
        @Override
        public void say(UUID who, String path, Lot lot, int amount, String... values) {
            said.add(path);
            if (path.equals(breaks)) {
                throw new IllegalStateException("on purpose");
            }
        }

        @Override
        public void news(UUID who, List<Store.News> news, boolean joined) {
            news.forEach(n -> said.add((joined ? "away " : "") + n.kind() + " " + n.amount() + " " + n.coins() + " " + n.other()));
        }

        @Override
        public void owner(UUID who, String name, byte[] item) {
            owners.put(item[0], who);
        }

        @Override
        public void changed() {}
    }

    /** What it promises: everything it has said yes to survives, and it does everything once. */
    static final class Systematic implements Stones {
        final Map<UUID, Integer> has = new HashMap<>();
        final Map<Long, Map.Entry<UUID, Integer>> held = new HashMap<>();
        final Set<Long> confirmed = new HashSet<>();
        final Set<String> keys = new HashSet<>();
        int stored;
        int gone;
        long last;

        void crash() { // open holds go back
            held.values().forEach(e -> has.merge(e.getKey(), e.getValue(), Integer::sum));
            held.clear();
        }

        int all() {
            return has.values().stream().mapToInt(n -> n).sum() + held.values().stream().mapToInt(Map.Entry::getValue).sum() + stored + gone;
        }

        @Override
        public boolean ready() {
            return true;
        }

        @Override
        public int room(UUID who) {
            return 64;
        }

        @Override
        public long hold(UUID who, int amount) {
            if (has.getOrDefault(who, 0) < amount) {
                return 0;
            }
            has.merge(who, -amount, Integer::sum);
            held.put(++last, Map.entry(who, amount));
            return last;
        }

        @Override
        public void release(long hold) {
            Map.Entry<UUID, Integer> e = held.remove(hold);
            if (e != null) {
                has.merge(e.getKey(), e.getValue(), Integer::sum);
            }
        }

        @Override
        public boolean store(long hold) {
            Map.Entry<UUID, Integer> e = held.remove(hold);
            if (e != null) {
                stored += e.getValue();
                confirmed.add(hold);
            }
            return e != null;
        }

        @Override
        public boolean confirmed(long hold) {
            return confirmed.contains(hold);
        }

        @Override
        public boolean deliver(String key, UUID who, String name, int amount) {
            if (keys.add(key)) {
                if (stored < amount) {
                    throw new AssertionError("only " + stored);
                }
                stored -= amount;
                has.merge(who, amount, Integer::sum);
            }
            return true;
        }

        @Override
        public boolean discard(String key, int amount) {
            if (keys.add(key)) {
                stored -= amount;
                gone += amount;
            }
            return true;
        }
    }
}
