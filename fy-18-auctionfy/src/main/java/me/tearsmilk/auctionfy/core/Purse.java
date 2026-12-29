package me.tearsmilk.auctionfy.core;

import me.tearsmilk.auctionfy.money.Bank;
import me.tearsmilk.auctionfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Coins in and out of the pockets of the players, which another plugin has. Every payment has a key. It is written down
 * before it and after it, with the balance from before, so after a crash it is known whether it has happened. It stays in the
 * file until the auction has done what the coins were for: {@link #end}. Main thread. No Bukkit.
 */
public final class Purse {

    /** NONE = this key was never heard of, or is ended. OPEN = nobody can say yet. */
    public enum State { NONE, OPEN, YES, NO }

    public enum Result { DONE, NO_BANK, NOT_ENOUGH, FAILED }

    private static final class Entry {
        final String key;
        UUID who;
        final boolean take;
        final long coins;
        final String bank;
        final double before;
        Boolean done;

        Entry(String key, UUID who, boolean take, long coins, String bank, double before) {
            this.key = key;
            this.who = who;
            this.take = take;
            this.coins = coins;
            this.bank = bank;
            this.before = before;
        }
    }

    /** What has to be cleared up. @param take he has paid, else he has got */
    public record Left(String key, UUID who, boolean take, long coins, State state) {}

    private static final String END = "\t.";
    private static final long PAUSE = 60_000_000_000L;
    private final File file;
    private final Function<String, Bank> banks;
    private final Logger logger;
    private final Map<String, Entry> open = new LinkedHashMap<>();
    /** Outcomes the full disk did not want to hear. */
    private final Map<String, Boolean> known = new HashMap<>();
    private final Map<String, Long> waiting = new HashMap<>();
    private FileOutputStream out;

    /** @param banks by its id; "" = the one that is used now, or null */
    public Purse(File file, Function<String, Bank> banks, Logger logger) throws IOException {
        this.file = file;
        this.banks = banks;
        this.logger = logger;
        Files.createDirectories(file.getParentFile().toPath());
        byte[] text = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int bad = 0;
        String[] lines = new String(text, StandardCharsets.UTF_8).split("\r?\n");
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                try {
                    if (!lines[i].endsWith(END)) {
                        throw new IllegalArgumentException("no end");
                    }
                    apply(lines[i].substring(0, lines[i].length() - END.length()).split("\t", -1));
                } catch (RuntimeException e) {
                    bad += i < lines.length - 1 ? 1 : 0; // the server may die in the middle of the last one
                }
            }
        }
        if (bad > 0) {
            Files.write(new File(file.getPath() + ".broken").toPath(), text);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + file.getName() + ".broken");
        }
        StringBuilder b = new StringBuilder(); // only what is still open
        for (Entry e : open.values()) {
            b.append(line(start(e)));
            if (e.done != null) {
                b.append(line(e.done ? "YES" : "NO", e.key));
            }
        }
        SafeFile.write(file, b.toString());
        out = new FileOutputStream(file, true);
    }

    private static Object[] start(Entry e) {
        return new Object[] {e.take ? "TAKE" : "GIVE", e.key, e.who, e.coins, e.bank, e.before};
    }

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
            out.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            out.getChannel().truncate(before);
            throw e;
        }
        if (fields[0].equals("TAKE") || fields[0].equals("GIVE")) {
            out.getFD().sync(); // before the coins move: also when the power fails it is known that they were about to
        }
        apply(line.substring(0, line.length() - END.length() - 1).split("\t", -1));
    }

    private void apply(String[] f) {
        switch (f[1]) {
            case "TAKE", "GIVE" -> open.put(f[2], new Entry(f[2], UUID.fromString(f[3]), f[1].equals("TAKE"), Long.parseLong(f[4]), f[5], Double.parseDouble(f[6])));
            case "YES", "NO" -> open.get(f[2]).done = f[1].equals("YES");
            case "END" -> open.remove(f[2]);
            case "MOVE" -> open.values().forEach(e -> e.who = e.who.equals(UUID.fromString(f[2])) ? UUID.fromString(f[3]) : e.who);
            default -> throw new IllegalArgumentException(Arrays.toString(f));
        }
    }

    private void failed(IOException e) {
        logger.severe("data/" + file.getName() + " cannot be written, is the disk full? Nothing is paid until it works: " + e);
    }

    // ---------------------------------------------------------------- paying

    /** Whether there is an economy. */
    public boolean here() {
        return banks.apply("") != null;
    }

    /** NaN when there is no economy. */
    public double balance(UUID who) {
        Bank bank = banks.apply("");
        return bank == null ? Double.NaN : bank.balance(who);
    }

    public Result take(String key, UUID who, long coins) {
        return pay(new Entry(key, who, true, coins, "", 0));
    }

    public Result give(String key, UUID who, long coins) {
        return pay(new Entry(key, who, false, coins, "", 0));
    }

    private Result pay(Entry want) {
        Bank bank = banks.apply("");
        double before = bank == null || !recover() || open.values().stream().anyMatch(e -> e.done == null && e.who.equals(want.who) && e.bank.equals(bank.id())) ? Double.NaN : bank.balance(want.who);
        if (Double.isNaN(before)) {
            return Result.NO_BANK;
        }
        if (want.take && before < want.coins) {
            return Result.NOT_ENOUGH;
        }
        Entry e = new Entry(want.key, want.who, want.take, want.coins, bank.id(), before);
        try {
            add(start(e));
        } catch (IOException x) {
            failed(x);
            return Result.FAILED;
        }
        boolean done = e.take ? bank.take(e.who, e.coins) : bank.give(e.who, e.coins);
        settle(e.key, done);
        return done ? Result.DONE : Result.FAILED;
    }

    /** Written when the disk allows it; it counts at once in any case. */
    private void settle(String key, boolean done) {
        try {
            add(done ? "YES" : "NO", key);
            known.remove(key);
        } catch (IOException e) {
            known.put(key, done);
            open.get(key).done = done;
            failed(e);
        }
    }

    public State state(String key) {
        Entry e = open.get(key);
        return e == null ? State.NONE : e.done == null ? State.OPEN : e.done ? State.YES : State.NO;
    }

    /** What the coins were for is done, or they are back: it is forgotten. */
    public void end(String key) {
        if (open.containsKey(key)) {
            try {
                add("END", key);
                known.remove(key);
            } catch (IOException e) {
                failed(e); // asked again later
            }
        }
    }

    public List<Left> left() {
        return open.values().stream().map(e -> new Left(e.key, e.who, e.take, e.coins, state(e.key))).toList();
    }

    public void move(UUID from, UUID to) throws IOException {
        if (open.values().stream().anyMatch(e -> e.who.equals(from))) {
            add("MOVE", from, to);
        }
    }

    // ---------------------------------------------------------------- after a crash

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.005;
    }

    /** Finds out about payments in the middle of which the server has died. @return false when the file cannot be written */
    public boolean recover() {
        try {
            for (Map.Entry<String, Boolean> e : new HashMap<>(known).entrySet()) {
                add(e.getValue() ? "YES" : "NO", e.getKey());
                known.remove(e.getKey());
            }
            for (Entry e : List.copyOf(open.values())) {
                if (e.done != null) {
                    continue;
                }
                Bank bank = banks.apply(e.bank);
                double now = bank == null ? Double.NaN : bank.balance(e.who);
                if (Double.isNaN(now)) {
                    if (System.nanoTime() - waiting.computeIfAbsent(e.key, k -> System.nanoTime()) > PAUSE) {
                        waiting.put(e.key, Long.MAX_VALUE / 2 + System.nanoTime()); // not again
                        logger.warning("The server died while " + e.coins + " coins of " + e.who + " were moving, and the economy \"" + e.bank + "\" that knows whether they have is not here. "
                                + "That payment waits for it, everything else goes on.");
                    }
                    continue;
                }
                double after = e.take ? e.before - e.coins : e.before + e.coins;
                boolean moved = e.take ? same(now, after) : !same(now, e.before);
                add(moved ? "YES" : "NO", e.key);
                if (!same(now, after) && !same(now, e.before)) {
                    logger.warning("The server died while " + e.who + (e.take ? " was paying " : " was getting ") + e.coins + " coins. The balance was " + e.before + " before and is " + now
                            + " now, so it is not clear whether they have moved. They count as " + (moved ? "moved" : "not moved") + ". Please look yourself.");
                }
            }
            return true;
        } catch (IOException e) {
            failed(e);
            return false;
        }
    }

    public void close() throws IOException {
        if (out != null) {
            out.getFD().sync();
            out.close();
            out = null;
        }
    }
}
