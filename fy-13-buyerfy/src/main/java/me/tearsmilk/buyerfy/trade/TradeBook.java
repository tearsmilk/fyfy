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
 * V id uuid part round refresh key pieces hold pebbles limit-round .       more volume of one good being paid with gizmos
 * E uuid part round refresh key pieces purchases .                     volume bought (written by the start for the running sets)
 * S uuid limit-round gizmos .                                          gizmos spent on volume in a round of the ordinary goods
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

    /** More volume of one good for the running set of goods, being paid. */
    public static final class Volume {
        public final long id;
        public final UUID player;
        public final String part;
        public final long round;
        public final int refresh;
        public final String key;
        public final long pieces;
        public final long hold;
        public final long pebbles;
        /** The round of the ordinary goods: the limit of gizmos counts per that round. */
        public final long limitRound;

        Volume(long id, UUID player, String part, long round, int refresh, String key, long pieces, long hold, long pebbles, long limitRound) {
            this.id = id;
            this.player = player;
            this.part = part;
            this.round = round;
            this.refresh = refresh;
            this.key = key;
            this.pieces = pieces;
            this.hold = hold;
            this.pebbles = pebbles;
            this.limitRound = limitRound;
        }

        String where() {
            return player + " " + part + " " + round + " " + refresh + " " + key;
        }
    }

    private final Map<Long, Volume> volumes = new java.util.LinkedHashMap<>();
    /** "uuid part round refresh key" -> [pieces, purchases] */
    private final Map<String, long[]> extra = new HashMap<>();
    /** "uuid" -> [limit round, gizmos spent in it] */
    private final Map<UUID, long[]> spent = new HashMap<>();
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

    /** The payment arrived: the refresh or the volume counts from now on. */
    public synchronized void done(long n) throws IOException {
        Pending p = pending.get(n);
        Volume v = volumes.get(n);
        if (p == null && v == null) {
            return;
        }
        write("D\t" + n);
        if (p != null) {
            pending.remove(n);
            apply(p);
        } else {
            volumes.remove(n);
            apply(v);
        }
    }

    /** It was not paid: as if it had not been. */
    public synchronized void drop(long n) throws IOException {
        if (pending.containsKey(n) || volumes.containsKey(n)) {
            write("X\t" + n);
            pending.remove(n);
            volumes.remove(n);
        }
    }

    /**
     * The first step of buying more volume of a good, after the gizmos are held. Counts against the limit at once, also
     * before it is settled, so that two clicks cannot pass the limit together.
     *
     * @return the id for {@link #done} or {@link #drop}
     */
    public synchronized long volume(UUID id, String part, long round, int refresh, String key, long pieces, long hold, long pebbles, long limitRound) throws IOException {
        long n = Math.max(last + 1, System.currentTimeMillis() * 1000);
        write("V\t" + n + "\t" + id + "\t" + part + "\t" + round + "\t" + refresh + "\t" + key + "\t" + pieces + "\t" + hold + "\t" + pebbles + "\t" + limitRound);
        last = n;
        volumes.put(n, new Volume(n, id, part, round, refresh, key, pieces, hold, pebbles, limitRound));
        return n;
    }

    /** Volume bought for this good in this set of goods: pieces and how many purchases. */
    public synchronized long[] extra(UUID id, String part, long round, int refresh, String key) {
        long[] e = extra.get(id + " " + part + " " + round + " " + refresh + " " + key);
        return e == null ? new long[] {0, 0} : e.clone();
    }

    /** Gizmos he has spent on volume in this round of the ordinary goods, those being paid included. */
    public synchronized long spent(UUID id, long limitRound) {
        long[] s = spent.get(id);
        long n = s != null && s[0] == limitRound ? s[1] : 0;
        for (Volume v : volumes.values()) {
            n += v.player.equals(id) && v.limitRound == limitRound ? v.pebbles : 0;
        }
        return n;
    }

    /** Purchases of volume whose payment was not settled, also from before a crash. */
    public synchronized java.util.List<Volume> volumes() {
        return new java.util.ArrayList<>(volumes.values());
    }

    private boolean moveVolume(UUID from, UUID to) {
        boolean any = false;
        for (Map.Entry<Long, Volume> e : volumes.entrySet()) {
            Volume v = e.getValue();
            if (v.player.equals(from)) {
                e.setValue(new Volume(v.id, to, v.part, v.round, v.refresh, v.key, v.pieces, v.hold, v.pebbles, v.limitRound));
                any = true;
            }
        }
        for (String k : new java.util.ArrayList<>(extra.keySet())) {
            if (k.startsWith(from + " ")) {
                extra.put(to + k.substring(from.toString().length()), extra.remove(k));
                any = true;
            }
        }
        long[] s = spent.remove(from);
        if (s != null) {
            spent.put(to, s);
            any = true;
        }
        return any;
    }

    private void apply(Volume v) {
        long[] e = extra.computeIfAbsent(v.where(), k -> new long[2]);
        e[0] += v.pieces;
        e[1]++;
        long[] s = spent.get(v.player);
        if (s == null || s[0] != v.limitRound) {
            s = new long[] {v.limitRound, 0};
            spent.put(v.player, s);
        }
        s[1] += v.pebbles;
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
        any |= moveVolume(from, to);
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
                    } else if (f[0].equals("V")) {
                        long n = Long.parseLong(f[1]);
                        volumes.put(n, new Volume(n, UUID.fromString(f[2]), f[3], Long.parseLong(f[4]), Integer.parseInt(f[5]), f[6], Long.parseLong(f[7]), Long.parseLong(f[8]),
                                Long.parseLong(f[9]), Long.parseLong(f[10])));
                        last = Math.max(last, n);
                    } else if (f[0].equals("E")) {
                        extra.put(f[1] + " " + f[2] + " " + f[3] + " " + f[4] + " " + f[5], new long[] {Long.parseLong(f[6]), Long.parseLong(f[7])});
                    } else if (f[0].equals("S")) {
                        spent.put(UUID.fromString(f[1]), new long[] {Long.parseLong(f[2]), Long.parseLong(f[3])});
                    } else if (f[0].equals("D")) {
                        Pending p = pending.remove(Long.parseLong(f[1]));
                        if (p != null) {
                            apply(p);
                        }
                        Volume v = volumes.remove(Long.parseLong(f[1]));
                        if (v != null) {
                            apply(v);
                        }
                    } else if (f[0].equals("X")) {
                        pending.remove(Long.parseLong(f[1]));
                        volumes.remove(Long.parseLong(f[1]));
                    } else if (f[0].equals("M")) {
                        UUID from = UUID.fromString(f[1]);
                        UUID to = UUID.fromString(f[2]);
                        pending.replaceAll((n, p) -> p.player.equals(from) ? new Pending(p.id, to, p.part, p.round, p.paid, p.currency, p.hold, p.before, p.sold) : p);
                        moveVolume(from, to);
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
        extra.forEach((k, e) -> { // what belongs to a set of goods he may still have: his last refresh or later
            String[] w = k.split(" ");
            Refresh r = all.get(w[0] + " " + w[1]);
            long round = Long.parseLong(w[2]);
            if (r == null || round > r.round || round == r.round && Integer.parseInt(w[3]) >= r.count) {
                b.append("E\t").append(w[0]).append('\t').append(w[1]).append('\t').append(w[2]).append('\t').append(w[3]).append('\t').append(w[4]).append('\t')
                        .append(e[0]).append('\t').append(e[1]).append(END).append('\n');
            }
        });
        spent.forEach((id, x) -> b.append("S\t").append(id).append('\t').append(x[0]).append('\t').append(x[1]).append(END).append('\n'));
        volumes.values().forEach(v -> b.append("V\t").append(v.id).append('\t').append(v.player).append('\t').append(v.part).append('\t').append(v.round).append('\t')
                .append(v.refresh).append('\t').append(v.key).append('\t').append(v.pieces).append('\t').append(v.hold).append('\t').append(v.pebbles).append('\t')
                .append(v.limitRound).append(END).append('\n'));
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
