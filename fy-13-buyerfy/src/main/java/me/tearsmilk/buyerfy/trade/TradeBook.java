package me.tearsmilk.buyerfy.trade;

import me.tearsmilk.buyerfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Refreshes of trade a player has paid for, in trade-refresh.log. A refresh gives him a new set of goods in the running
 * round; what he had sold of them before does not count against them any more (the offsets). The line is with the system
 * before the refresh counts. No Bukkit.
 *
 * <pre>P id uuid part round count paid currency hold before [key=sold ...] .   a refresh being paid
 * D id .                                                                the payment arrived: the refresh counts
 * X id .                                                                it did not: forgotten
 * R uuid part round count paid currency [key=sold ...] .                a refresh of an older version, counts
 * M from to .</pre>
 *
 * A refresh is paid in three steps: the P line, the payment, the D line. A crash in between leaves the P line, and at the
 * next start {@link #pending()} says what to settle: gizmos by asking Systematic whether the hold was confirmed, amethysts
 * by comparing the balance with the one in the line.
 */
public final class TradeBook {

    /** His refreshes of one part. */
    static final class Refresh {
        final long round;
        final int count;
        final Map<String, Long> offsets;

        Refresh(long round, int count, Map<String, Long> offsets) {
            this.round = round;
            this.count = count;
            this.offsets = offsets;
        }
    }

    /** A refresh being paid. */
    public static final class Pending {
        public final long id;
        public final UUID player;
        public final String part;
        public final long round;
        public final long paid;
        public final String currency;
        public final long hold;
        public final double before;
        final Map<String, Long> sold;

        Pending(long id, UUID player, String part, long round, long paid, String currency, long hold, double before, Map<String, Long> sold) {
            this.id = id;
            this.player = player;
            this.part = part;
            this.round = round;
            this.paid = paid;
            this.currency = currency;
            this.hold = hold;
            this.before = before;
            this.sold = sold;
        }
    }

    private final Map<Long, Pending> pending = new java.util.LinkedHashMap<>();
    private long last;

    private static final String END = "\t.";
    private final File file;
    private final Consumer<String> warn;
    /** "uuid part" -> refresh */
    private final Map<String, Refresh> all = new HashMap<>();
    private FileOutputStream out;

    public TradeBook(File file, Consumer<String> warn) throws IOException {
        this.file = file;
        this.warn = warn;
        load();
    }

    private Refresh of(UUID id, String part, long round) {
        Refresh r = all.get(id + " " + part);
        return r == null || r.round != round ? null : r;
    }

    /** How often he has refreshed this part in this round. */
    public synchronized int count(UUID id, String part, long round) {
        Refresh r = of(id, part, round);
        return r == null ? 0 : r.count;
    }

    /** What he had sold of this good in this round when he last refreshed: it does not count against the new goods. */
    public synchronized long offset(UUID id, String part, long round, String key) {
        Refresh r = of(id, part, round);
        return r == null ? 0 : r.offsets.getOrDefault(key, 0L);
    }

    /**
     * A refresh he has paid for. With the system when this returns.
     *
     * @param sold what he has sold of every good in this round until now
     */
    public synchronized void refreshed(UUID id, String part, long round, long paid, String currency, Map<String, Long> sold) throws IOException {
        int count = count(id, part, round) + 1;
        StringBuilder b = new StringBuilder("R\t").append(id).append('\t').append(part).append('\t').append(round).append('\t').append(count).append('\t').append(paid)
                .append('\t').append(currency);
        sold.forEach((k, v) -> b.append('\t').append(k).append('=').append(v));
        write(b.toString());
        all.put(id + " " + part, new Refresh(round, count, new HashMap<>(sold)));
    }

    /**
     * The first step of a paid refresh, before the payment is taken.
     *
     * @param hold   the hold of the gizmos, 0 for amethysts
     * @param before his balance before, for amethysts
     * @return the id for {@link #done} or {@link #drop}
     */
    public synchronized long paying(UUID id, String part, long round, long paid, String currency, long hold, double before, Map<String, Long> sold) throws IOException {
        long n = Math.max(last + 1, System.currentTimeMillis() * 1000);
        StringBuilder b = new StringBuilder("P\t").append(n).append('\t').append(id).append('\t').append(part).append('\t').append(round).append('\t').append(paid)
                .append('\t').append(currency).append('\t').append(hold).append('\t').append(before);
        sold.forEach((k, v) -> b.append('\t').append(k).append('=').append(v));
        write(b.toString());
        last = n;
        pending.put(n, new Pending(n, id, part, round, paid, currency, hold, before, new HashMap<>(sold)));
        return n;
    }

    /** The payment arrived: the refresh counts from now on. */
    public synchronized void done(long n) throws IOException {
        Pending p = pending.get(n);
        if (p == null) {
            return;
        }
        write("D\t" + n);
        pending.remove(n);
        apply(p);
    }

    /** It was not paid: as if it had not been. */
    public synchronized void drop(long n) throws IOException {
        if (pending.containsKey(n)) {
            write("X\t" + n);
            pending.remove(n);
        }
    }

    /** Refreshes whose payment was not settled, also from before a crash. */
    public synchronized java.util.List<Pending> pending() {
        return new java.util.ArrayList<>(pending.values());
    }

    private void apply(Pending p) {
        int count = count(p.player, p.part, p.round) + 1;
        all.put(p.player + " " + p.part, new Refresh(p.round, count, new HashMap<>(p.sold)));
    }

    /** Everything of him belongs to the new UUID. */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        boolean any = false;
        for (String part : new String[] {"ordinary", "special"}) {
            Refresh r = all.remove(from + " " + part);
            if (r != null) {
                all.put(to + " " + part, r);
                any = true;
            }
        }
        for (Map.Entry<Long, Pending> e : pending.entrySet()) {
            Pending p = e.getValue();
            if (p.player.equals(from)) {
                e.setValue(new Pending(p.id, to, p.part, p.round, p.paid, p.currency, p.hold, p.before, p.sold));
                any = true;
            }
        }
        if (any) {
            write("M\t" + from + "\t" + to);
        }
        return any;
    }

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException("trade-refresh.log is not open");
        }
        long before = out.getChannel().size();
        try {
            out.write((line + END + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            out.getChannel().truncate(before);
            throw e;
        }
    }

    private void load() throws IOException {
        if (file.exists()) {
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                if (!line.endsWith(END)) {
                    continue; // the server died while it was written: it has not happened
                }
                String[] f = line.substring(0, line.length() - END.length()).split("\t", -1);
                try {
                    if (f[0].equals("R")) {
                        Map<String, Long> offsets = new HashMap<>();
                        for (int i = 7; i < f.length; i++) {
                            int at = f[i].indexOf('=');
                            offsets.put(f[i].substring(0, at), Long.parseLong(f[i].substring(at + 1)));
                        }
                        all.put(UUID.fromString(f[1]) + " " + f[2], new Refresh(Long.parseLong(f[3]), Integer.parseInt(f[4]), offsets));
                    } else if (f[0].equals("P")) {
                        Map<String, Long> sold = new HashMap<>();
                        for (int i = 9; i < f.length; i++) {
                            int at = f[i].indexOf('=');
                            sold.put(f[i].substring(0, at), Long.parseLong(f[i].substring(at + 1)));
                        }
                        long n = Long.parseLong(f[1]);
                        pending.put(n, new Pending(n, UUID.fromString(f[2]), f[3], Long.parseLong(f[4]), Long.parseLong(f[5]), f[6], Long.parseLong(f[7]), Double.parseDouble(f[8]), sold));
                        last = Math.max(last, n);
                    } else if (f[0].equals("D")) {
                        Pending p = pending.remove(Long.parseLong(f[1]));
                        if (p != null) {
                            apply(p);
                        }
                    } else if (f[0].equals("X")) {
                        pending.remove(Long.parseLong(f[1]));
                    } else if (f[0].equals("M")) {
                        UUID from = UUID.fromString(f[1]);
                        UUID to = UUID.fromString(f[2]);
                        pending.replaceAll((n, p) -> p.player.equals(from) ? new Pending(p.id, to, p.part, p.round, p.paid, p.currency, p.hold, p.before, p.sold) : p);
                        for (String part : new String[] {"ordinary", "special"}) {
                            Refresh r = all.remove(UUID.fromString(f[1]) + " " + part);
                            if (r != null) {
                                all.put(UUID.fromString(f[2]) + " " + part, r);
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    warn.accept("trade-refresh.log: a line that cannot be read is left out: " + line);
                }
            }
        }
        StringBuilder b = new StringBuilder("# written by BuyerFy, do not edit\n");
        all.forEach((k, r) -> {
            String[] w = k.split(" ");
            b.append("R\t").append(w[0]).append('\t').append(w[1]).append('\t').append(r.round).append('\t').append(r.count).append("\t0\t-");
            r.offsets.forEach((key, v) -> b.append('\t').append(key).append('=').append(v));
            b.append(END).append('\n');
        });
        pending.values().forEach(p -> {
            b.append("P\t").append(p.id).append('\t').append(p.player).append('\t').append(p.part).append('\t').append(p.round).append('\t').append(p.paid)
                    .append('\t').append(p.currency).append('\t').append(p.hold).append('\t').append(p.before);
            p.sold.forEach((k, v) -> b.append('\t').append(k).append('=').append(v));
            b.append(END).append('\n');
        });
        Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
        SafeFile.write(file, b.toString());
        out = new FileOutputStream(file, true);
    }

    public synchronized void close() {
        if (out != null) {
            try {
                out.getFD().sync();
                out.close();
            } catch (IOException ignored) {
                // every line is with the system already
            }
            out = null;
        }
    }

    synchronized Map<String, Refresh> all() {
        return Collections.unmodifiableMap(new HashMap<>(all));
    }
}
