package me.tearsmilk.buyerfy.multipliers;

import me.tearsmilk.buyerfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Who has bought the multiplier of which day and week, in multipliers.log. The multipliers themselves are with the stages.
 * A purchase is written before it is paid and counts from then on; after a crash the owner of the money says whether it
 * was paid. No Bukkit.
 *
 * <pre>B uuid kind period hold .     bought, hold is the number of the payment
 * K hold 1|0 .                   it was paid, or it was not and does not count
 * M from to .                    he has another UUID</pre>
 */
public final class MultiplierBook {

    private static final String END = "\t.";

    private static final class Purchase {
        final UUID player;
        final String kind;
        final long period;
        final long hold;

        Purchase(UUID player, String kind, long period, long hold) {
            this.player = player;
            this.kind = kind;
            this.period = period;
            this.hold = hold;
        }
    }

    private final File file;
    private final Consumer<String> warn;
    /** "uuid kind" -> his newest one. */
    private final Map<String, Purchase> bought = new LinkedHashMap<>();
    /** What the newest one has replaced, while it is not settled. */
    private final Map<Long, Purchase> before = new LinkedHashMap<>();
    private final Map<Long, Purchase> pending = new LinkedHashMap<>();
    private FileOutputStream out;

    public MultiplierBook(File file, Consumer<String> warn) throws IOException {
        this.file = file;
        this.warn = warn;
        int bad = 0;
        if (file.exists()) {
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                try {
                    if (!line.endsWith(END)) {
                        throw new IllegalArgumentException("cut off");
                    }
                    apply(line.substring(0, line.length() - END.length()).split("\t", -1));
                } catch (RuntimeException e) {
                    bad++; // the last one when the server died while it was written: it has not happened
                }
            }
        }
        if (bad > 1) {
            warn.accept(file.getName() + ": " + bad + " lines cannot be read, they do not count");
        }
        StringBuilder b = new StringBuilder("# written by BuyerFy, do not edit\n");
        before.values().forEach(p -> b.append(line(p)).append(END).append("\nK\t").append(p.hold).append("\t1").append(END).append('\n')); // those are settled
        bought.values().forEach(p -> b.append(line(p)).append(END).append('\n').append(pending.containsKey(p.hold) ? "" : "K\t" + p.hold + "\t1" + END + "\n"));
        Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
        SafeFile.write(file, b.toString());
        out = new FileOutputStream(file, true);
    }

    private static String line(Purchase p) {
        return "B\t" + p.player + "\t" + p.kind + "\t" + p.period + "\t" + p.hold;
    }

    private static String id(UUID player, String kind) {
        return player + " " + kind;
    }

    private void apply(String[] f) {
        switch (f[0]) {
            case "B": {
                Purchase p = new Purchase(UUID.fromString(f[1]), f[2], Long.parseLong(f[3]), Long.parseLong(f[4]));
                Purchase old = bought.put(id(p.player, p.kind), p);
                if (old != null) {
                    before.put(p.hold, old);
                }
                pending.put(p.hold, p);
                break;
            }
            case "K": {
                long hold = Long.parseLong(f[1]);
                Purchase p = pending.remove(hold);
                Purchase old = before.remove(hold);
                if (p != null && f[2].equals("0") && bought.get(id(p.player, p.kind)) == p) {
                    if (old == null) {
                        bought.remove(id(p.player, p.kind));
                    } else {
                        bought.put(id(p.player, p.kind), old);
                    }
                }
                break;
            }
            case "M": {
                UUID from = UUID.fromString(f[1]);
                UUID to = UUID.fromString(f[2]);
                for (Purchase p : new ArrayList<>(bought.values())) {
                    if (p.player.equals(from)) {
                        Purchase next = new Purchase(to, p.kind, p.period, p.hold);
                        bought.remove(id(from, p.kind));
                        Purchase had = bought.get(id(to, p.kind));
                        if (had == null || had.period < p.period) { // whichever is newer: he cannot buy twice
                            bought.put(id(to, p.kind), next);
                            pending.replace(p.hold, next);
                        }
                    }
                }
                break;
            }
            default:
                throw new IllegalArgumentException(f[0]);
        }
    }

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException(file.getName() + " is not open");
        }
        long size = out.getChannel().size();
        try {
            out.write((line + END + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            out.getChannel().truncate(size); // a full disk: half a line must not stay
            throw e;
        }
        apply(line.split("\t", -1));
    }

    public synchronized boolean bought(UUID player, String kind, long period) {
        Purchase p = bought.get(id(player, kind));
        return p != null && p.period == period;
    }

    /** Before the payment is confirmed. */
    public synchronized void buy(UUID player, String kind, long period, long hold) throws IOException {
        write(line(new Purchase(player, kind, period, hold)));
    }

    /** @param paid false = it does not count, he may buy it again */
    public synchronized void settled(long hold, boolean paid) throws IOException {
        if (pending.containsKey(hold)) {
            write("K\t" + hold + "\t" + (paid ? 1 : 0));
        }
    }

    public synchronized List<Long> pending() {
        return new ArrayList<>(pending.keySet());
    }

    public synchronized boolean move(UUID from, UUID to) throws IOException {
        if (from.equals(to) || bought.values().stream().noneMatch(p -> p.player.equals(from))) {
            return false;
        }
        write("M\t" + from + "\t" + to);
        return true;
    }

    public synchronized void close() {
        if (out != null) {
            try {
                out.getFD().sync();
                out.close();
            } catch (IOException e) {
                warn.accept(file.getName() + ": " + e.getMessage());
            }
            out = null;
        }
    }
}
