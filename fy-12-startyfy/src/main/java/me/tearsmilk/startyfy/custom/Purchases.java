package me.tearsmilk.startyfy.custom;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The book of purchases in menus (data/menu-purchases.txt). A purchase is a line before the price is taken (B), a line when it
 * is taken, with the console commands of the reward (T), and a line when the reward is out (D) or nothing was taken (F).
 * Every line reaches the disk before the next step. After a crash: T without D = paid without the reward for sure, it is
 * settled at the next start (refund or the reward once, as the owner chose) and marked R; B alone = it is not known whether
 * the price was taken, an admin looks (the journal of that currency has the same "menu#ID"). No Bukkit.
 *
 * <pre>B	ID	TIME	currency	UUID	name	amount	menu/item
 * T	ID	command␟command
 * D|F|R	ID</pre>
 */
final class Purchases {

    private static final char SEPARATOR = '\u001f';

    static final class Open {
        final long id;
        final String currency;
        final UUID player;
        final String name;
        final double amount;
        final String where;
        boolean taken;
        List<String> rewards = Collections.emptyList();

        Open(long id, String currency, UUID player, String name, double amount, String where) {
            this.id = id;
            this.currency = currency;
            this.player = player;
            this.name = name;
            this.amount = amount;
            this.where = where;
        }
    }

    private final File file;
    private final Map<Long, Open> open = new LinkedHashMap<>();
    private FileOutputStream out;
    private long last;

    /** Reads what was not finished; a line the server died in the middle of did not happen. */
    Purchases(File file) throws IOException {
        this.file = file;
        String all = file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
        int whole = all.lastIndexOf('\n') + 1;
        for (String line : all.substring(0, whole).split("\n")) {
            String[] f = line.split("\t", -1);
            try {
                long id = Long.parseLong(f[1]);
                last = Math.max(last, id);
                switch (f[0]) {
                    case "B":
                        open.put(id, new Open(id, f[3], UUID.fromString(f[4]), f[5], Double.parseDouble(f[6]), f[7]));
                        break;
                    case "T": {
                        Open o = open.get(id);
                        if (o != null) {
                            o.taken = true;
                            o.rewards = f[2].isEmpty() ? Collections.<String>emptyList() : Arrays.asList(f[2].split(String.valueOf(SEPARATOR)));
                        }
                        break;
                    }
                    default:
                        open.remove(id);
                        break;
                }
            } catch (RuntimeException e) {
                // not a line of ours (or an empty one)
            }
        }
        file.getParentFile().mkdirs();
        if (open.isEmpty()) {
            out = new FileOutputStream(file, false); // all settled: the book starts again
        } else {
            out = new FileOutputStream(file, true);
            if (whole < all.length()) {
                out.getChannel().truncate(all.substring(0, whole).getBytes(StandardCharsets.UTF_8).length);
            }
        }
        last = Math.max(last, System.currentTimeMillis());
    }

    private void write(String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        out.getChannel().force(false);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').replace(SEPARATOR, ' ');
    }

    /** Before the price is taken. @return the id of the purchase */
    synchronized long begin(String currency, UUID player, String name, double amount, String where) throws IOException {
        long id = ++last;
        write("B\t" + id + "\t" + System.currentTimeMillis() + "\t" + clean(currency) + "\t" + player + "\t" + clean(name) + "\t" + amount + "\t" + clean(where));
        Open o = new Open(id, currency, player, name, amount, where);
        open.put(id, o);
        return id;
    }

    /** The price is taken; the reward is these console commands (words filled in already). */
    synchronized void taken(long id, List<String> rewards) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String r : rewards) {
            b.append(b.length() == 0 ? "" : String.valueOf(SEPARATOR)).append(clean(r));
        }
        write("T\t" + id + "\t" + b);
        Open o = open.get(id);
        if (o != null) {
            o.taken = true;
            o.rewards = new ArrayList<>(rewards);
        }
    }

    /** @param how D = the reward is out, F = nothing was taken, R = settled after a crash */
    synchronized void end(long id, char how) throws IOException {
        if (open.remove(id) != null) {
            write(how + "\t" + id);
        }
    }

    /** Purchases begun and not ended, the oldest first. */
    synchronized List<Open> unfinished() {
        return new ArrayList<>(open.values());
    }

    synchronized void close() {
        try {
            out.close();
        } catch (IOException ignored) {
            // the lines are on the disk already
        }
    }

    File file() {
        return file;
    }
}
