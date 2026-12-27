package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The round of one section of the buyer, how much everybody has sold in it, and every sale. All of it is in one file: a line is with the system
 * before it counts, reading all lines again gives the same. A sale counts from its line on; when the server dies after it,
 * the money is paid at the next start and the items, if they are still there, are taken at the next join. No Bukkit.
 *
 * <pre>R round start end
 * S time uuid name economy sum before round KEY amount     sold: the items are taken, the money is on its way
 * P time uuid / N time uuid                                the money has arrived / nothing was sold after all
 * A time uuid before                                       it is paid once more, the balance was this
 * K uuid time                                              his saved inventory knows all sales up to this one
 * M from to                                                he has another UUID; in this round he keeps the goods of the old one
 * O / C                                                    the server starts / has stopped properly
 * V uuid                                                   he has seen his goods of this round
 * U uuid KEY amount earned, T hour KEY amount earned, I uuid old, D open time ...    what is left of older lines after a start</pre>
 */
public final class SaleBook {

    public static final class Round {
        /** 0 = there has not been any yet. */
        public final long id;
        public final long start;
        public final long end;

        Round(long id, long start, long end) {
            this.id = id;
            this.start = start;
            this.end = end;
        }
    }

    public static final class Sale {
        /** Its number too: no two have the same. */
        public final long time;
        public final UUID player;
        public final String name;
        public final String economy;
        public final double sum;
        /** The balance just before the payment. */
        public final double before;
        public final long round;
        public final String key;
        public final int amount;

        Sale(long time, UUID player, String name, String economy, double sum, double before, long round, String key, int amount) {
            this.time = time;
            this.player = player;
            this.name = name;
            this.economy = economy;
            this.sum = sum;
            this.before = before;
            this.round = round;
            this.key = key;
            this.amount = amount;
        }

        private Sale with(UUID who, double balance) {
            return new Sale(time, who, name, economy, sum, balance, round, key, amount);
        }

        private String line() {
            return time + "\t" + player + "\t" + name.replaceAll("\\s", "") + "\t" + economy + "\t" + sum + "\t" + before + "\t" + round + "\t" + key + "\t" + amount;
        }

        /** @param at where it begins */
        private static Sale read(String[] f, int at) {
            int amount = Integer.parseInt(f[at + 8]);
            double sum = Double.parseDouble(f[at + 4]);
            if (amount < 1 || !(sum > 0)) {
                throw new IllegalArgumentException("nothing");
            }
            return new Sale(Long.parseLong(f[at]), UUID.fromString(f[at + 1]), f[at + 2], f[at + 3], sum, Double.parseDouble(f[at + 5]), Long.parseLong(f[at + 6]), f[at + 7], amount);
        }
    }

    /** Pieces and the money for them. */
    public static final class Tally {
        public static final Tally NONE = new Tally(0, 0);
        public final long amount;
        public final double earned;

        Tally(long amount, double earned) {
            this.amount = amount;
            this.earned = earned;
        }

        Tally and(Tally o) {
            return new Tally(amount + o.amount, earned + o.earned);
        }
    }

    private static final long HOUR = 3_600_000L;
    private static final String END = "\t.";

    private final File file;
    private final Consumer<String> warn;
    private Round round = new Round(0, 0, 0);
    private final Map<UUID, Map<String, Tally>> used = new HashMap<>();
    /** What all players together have sold in this round, by the hour. */
    private final Map<Long, Map<String, Tally>> hours = new HashMap<>();
    /** New UUID -> the one his goods of this round were rolled with. */
    private final Map<UUID, UUID> rolled = new HashMap<>();
    /** They have looked at their goods in this round: those must not change any more. */
    private final Set<UUID> seen = new HashSet<>();
    /** Sales whose money may not have arrived. */
    private final List<Sale> open = new ArrayList<>();
    /** Sales the saved inventory of the player may not know. */
    private final Map<UUID, List<Sale>> fresh = new HashMap<>();
    /** Those of them that the server has died after. */
    private final Map<UUID, List<Sale>> doubtful = new HashMap<>();
    private long last;
    private FileOutputStream out;
    private boolean unsynced;

    /** @throws IOException when the file is there and cannot be read or written: then nothing may be sold */
    public SaleBook(File file, Consumer<String> warn) throws IOException {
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
            Files.copy(file.toPath(), new File(file.getPath() + ".broken").toPath(), StandardCopyOption.REPLACE_EXISTING);
            warn.accept(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + file.getName() + ".broken");
        }
        fresh.forEach((id, all) -> doubtful.put(id, new ArrayList<>(all)));
        Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
        SafeFile.write(file, snapshot());
        out = new FileOutputStream(file, true);
        write("O");
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder("# written by BuyerFy, do not edit\n");
        b.append("R\t").append(text(round)).append(END).append('\n');
        used.forEach((id, all) -> all.forEach((key, t) -> b.append("U\t").append(id).append('\t').append(key).append('\t').append(t.amount).append('\t').append(t.earned).append(END).append('\n')));
        hours.forEach((hour, all) -> all.forEach((key, t) -> b.append("T\t").append(hour).append('\t').append(key).append('\t').append(t.amount).append('\t').append(t.earned).append(END).append('\n')));
        seen.forEach(id -> b.append("V\t").append(id).append(END).append('\n'));
        rolled.forEach((id, old) -> b.append("I\t").append(id).append('\t').append(old).append(END).append('\n'));
        List<Sale> all = new ArrayList<>(open);
        fresh.values().forEach(l -> l.stream().filter(s -> !open.contains(s)).forEach(all::add));
        for (Sale s : all) {
            boolean unknown = fresh.getOrDefault(s.player, Collections.emptyList()).contains(s);
            b.append("D\t").append(open.contains(s) ? 1 : 0).append(unknown ? 1 : 0).append('\t').append(s.line()).append(END).append('\n');
        }
        return b.toString();
    }

    private static String text(Round r) {
        return r.id + "\t" + r.start + "\t" + r.end;
    }

    /** @throws RuntimeException when the line makes no sense; then nothing has changed */
    private void apply(String[] f) {
        switch (f[0]) {
            case "R": {
                Round next = new Round(Long.parseLong(f[1]), Long.parseLong(f[2]), Long.parseLong(f[3]));
                if (next.id != round.id) {
                    used.clear();
                    hours.clear();
                    rolled.clear();
                    seen.clear();
                }
                round = next;
                break;
            }
            case "S": {
                Sale s = Sale.read(f, 1);
                open.add(s);
                fresh.computeIfAbsent(s.player, k -> new ArrayList<>()).add(s);
                count(s, 1);
                break;
            }
            case "D": {
                Sale s = Sale.read(f, 2);
                if (f[1].charAt(0) == '1') {
                    open.add(s);
                }
                if (f[1].charAt(1) == '1') {
                    fresh.computeIfAbsent(s.player, k -> new ArrayList<>()).add(s);
                }
                last = Math.max(last, s.time);
                break;
            }
            case "U":
                used.computeIfAbsent(UUID.fromString(f[1]), k -> new HashMap<>()).put(f[2], new Tally(Long.parseLong(f[3]), f.length > 4 ? Double.parseDouble(f[4]) : 0));
                break;
            case "T":
                hours.computeIfAbsent(Long.parseLong(f[1]), k -> new HashMap<>()).put(f[2], new Tally(Long.parseLong(f[3]), Double.parseDouble(f[4])));
                break;
            case "V":
                seen.add(UUID.fromString(f[1]));
                break;
            case "I":
                rolled.put(UUID.fromString(f[1]), UUID.fromString(f[2]));
                break;
            case "P":
                open.remove(find(f));
                break;
            case "N": {
                Sale s = find(f);
                open.remove(s);
                List<Sale> his = fresh.get(s.player);
                if (his != null) {
                    his.remove(s);
                }
                count(s, -1);
                break;
            }
            case "A": {
                Sale s = find(f);
                Sale next = s.with(s.player, Double.parseDouble(f[3]));
                open.set(open.indexOf(s), next);
                List<Sale> his = fresh.get(s.player);
                if (his != null) {
                    his.replaceAll(x -> x == s ? next : x);
                }
                break;
            }
            case "K": {
                long time = Long.parseLong(f[2]);
                UUID id = UUID.fromString(f[1]);
                List<Sale> his = fresh.get(id);
                if (his != null) {
                    his.removeIf(s -> s.time <= time);
                    if (his.isEmpty()) {
                        fresh.remove(id);
                    }
                }
                break;
            }
            case "M":
                moved(UUID.fromString(f[1]), UUID.fromString(f[2]));
                break;
            case "C":
                fresh.clear();
                break;
            case "O":
                break;
            default:
                throw new IllegalArgumentException(f[0]);
        }
    }

    private Sale find(String[] f) {
        long time = Long.parseLong(f[1]);
        UUID id = UUID.fromString(f[2]);
        return open.stream().filter(s -> s.time == time && s.player.equals(id)).findFirst().orElseThrow(IllegalArgumentException::new);
    }

    /** Only for the round the sale was made in. @param sign -1 = it has not happened after all */
    private void count(Sale s, int sign) {
        last = Math.max(last, s.time);
        if (s.round == round.id) {
            Tally t = new Tally((long) sign * s.amount, sign * s.sum);
            used.computeIfAbsent(s.player, k -> new HashMap<>()).merge(s.key, t, Tally::and);
            hours.computeIfAbsent(s.time / HOUR, k -> new HashMap<>()).merge(s.key, t, Tally::and);
        }
    }

    private void moved(UUID from, UUID to) {
        Map<String, Tally> mine = used.remove(from);
        if (mine != null) {
            mine.forEach((key, t) -> used.computeIfAbsent(to, k -> new HashMap<>()).merge(key, t, Tally::and));
        }
        UUID old = rolled.remove(from);
        if (seen.remove(from)) {
            rolled.put(to, old == null ? from : old);
            seen.add(to);
        }
        Map<Sale, Sale> next = new HashMap<>();
        open.replaceAll(s -> s.player.equals(from) ? next.computeIfAbsent(s, x -> x.with(to, x.before)) : s);
        for (Map<UUID, List<Sale>> all : Arrays.asList(fresh, doubtful)) {
            List<Sale> his = all.remove(from);
            if (his != null) {
                his.replaceAll(s -> next.computeIfAbsent(s, x -> x.with(to, x.before)));
                all.computeIfAbsent(to, k -> new ArrayList<>()).addAll(his);
            }
        }
    }

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException(file.getName() + " is not open");
        }
        long before = out.getChannel().size();
        try {
            out.write((line + END + "\n").getBytes(StandardCharsets.UTF_8));
            unsynced = true;
        } catch (IOException e) {
            out.getChannel().truncate(before); // a full disk: half a line must not stay
            throw e;
        }
        apply(line.split("\t", -1));
    }

    // ---------------------------------------------------------------- the round

    public synchronized Round round() {
        return round;
    }

    /** Begins a new round now: new goods for everybody, and nobody has sold anything in it yet. */
    public synchronized void begin(long start, long end) throws IOException {
        write("R\t" + text(new Round(round.id + 1, start, end)));
    }

    /**
     * For rounds of the same length: begins a new one when the old one is over.
     *
     * @param force an admin wants one at once
     * @return whether there is a new one
     */
    public synchronized boolean tick(long period, long now, boolean force) throws IOException {
        if (!force && round.id > 0 && now < round.end) {
            return false;
        }
        // the server was away, or a little late: the hours of the day stay the same
        long start = force || round.id == 0 ? now : round.end + (now - round.end) / period * period;
        begin(start, start + period);
        return true;
    }

    /** He looks at his goods. */
    public synchronized void seen(UUID player) {
        if (!seen.contains(player)) {
            try {
                write("V\t" + player);
            } catch (IOException e) {
                warn.accept(file.getName() + " cannot be written: " + e.getMessage());
            }
        }
    }

    /** The UUID his goods of this round come from. */
    public synchronized UUID roll(UUID player) {
        return rolled.getOrDefault(player, player);
    }

    /** What he has sold of it in this round. */
    public synchronized Tally sold(UUID player, String key) {
        return used.getOrDefault(player, Collections.emptyMap()).getOrDefault(key, Tally.NONE);
    }

    /** How many of it he can still sell in this round. */
    public synchronized int left(UUID player, String key, int limit) {
        return (int) Math.max(0, limit - sold(player, key).amount);
    }

    /** All players together in this round. @param since only from the hour of this moment on, 0 = all of it */
    public synchronized Tally total(String key, long since) {
        Tally out = Tally.NONE;
        for (Map.Entry<Long, Map<String, Tally>> e : hours.entrySet()) {
            if (e.getKey() >= since / HOUR) {
                out = out.and(e.getValue().getOrDefault(key, Tally.NONE));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- a sale

    /** His items are taken, the money comes next. @throws IOException then nothing has happened and he gets them back */
    public synchronized Sale sold(UUID player, String name, String economy, double sum, double before, long roundId, String key, int amount, long now) throws IOException {
        if (roundId != round.id) {
            throw new IOException("the round is over");
        }
        write("S\t" + new Sale(Math.max(now, last + 1), player, name, economy, sum, before, roundId, key, amount).line());
        return open.get(open.size() - 1);
    }

    public synchronized void paid(Sale s) {
        end("P", s);
    }

    /** The money was refused, he has his items again. */
    public synchronized void refused(Sale s) {
        end("N", s);
    }

    private void end(String kind, Sale s) {
        if (open.contains(s)) {
            try {
                write(kind + "\t" + s.time + "\t" + s.player);
            } catch (IOException e) {
                warn.accept(file.getName() + " cannot be written: " + e.getMessage());
                apply(new String[] {kind, String.valueOf(s.time), s.player.toString()}); // true all the same; after a crash the balance tells
            }
        }
    }

    /** It is paid once more. @return the sale as it is now */
    public synchronized Sale again(Sale s, double before) throws IOException {
        int at = open.indexOf(s);
        write("A\t" + s.time + "\t" + s.player + "\t" + before);
        return open.get(at);
    }

    /** Sales whose money may not have arrived. */
    public synchronized List<Sale> open() {
        return new ArrayList<>(open);
    }

    public synchronized boolean open(UUID player) {
        return open.stream().anyMatch(s -> s.player.equals(player));
    }

    // ---------------------------------------------------------------- his inventory

    /** After a crash: sales that are newer than the inventory he came back with. @param known the last one it knows */
    public synchronized List<Sale> doubtful(UUID player, long known) {
        return doubtful.getOrDefault(player, Collections.emptyList()).stream().filter(s -> s.time > known).collect(Collectors.toList());
    }

    public synchronized boolean asked(UUID player) {
        return doubtful.containsKey(player);
    }

    /** His saved inventory knows all of them now. */
    public synchronized void known(UUID player) {
        List<Sale> his = fresh.get(player);
        doubtful.remove(player);
        if (his != null && !his.isEmpty()) {
            try {
                write("K\t" + player + "\t" + his.get(his.size() - 1).time);
            } catch (IOException e) {
                warn.accept(file.getName() + " cannot be written: " + e.getMessage());
            }
        }
    }

    /** Players whose inventory has to be saved before the server stops. */
    public synchronized Collection<UUID> unknown() {
        return new ArrayList<>(fresh.keySet());
    }

    /** Asked again and again for the same two. @return false when there is nothing of the old one in this round */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        if (from.equals(to) || !seen.contains(from) && !used.containsKey(from) && !fresh.containsKey(from) && !open(from)) {
            return false;
        }
        write("M\t" + from + "\t" + to);
        return true;
    }

    public synchronized void sync() throws IOException {
        if (unsynced && out != null) {
            out.getFD().sync();
            unsynced = false;
        }
    }

    /** @param saved the inventories of all players are on the disk */
    public synchronized void close(boolean saved) {
        if (out != null) {
            try {
                if (saved && doubtful.isEmpty()) {
                    write("C");
                }
                out.getFD().sync();
                out.close();
            } catch (IOException e) {
                warn.accept(file.getName() + ": " + e.getMessage());
            }
            out = null;
        }
    }
}
