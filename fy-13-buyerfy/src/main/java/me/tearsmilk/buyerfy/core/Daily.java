package me.tearsmilk.buyerfy.core;

import me.tearsmilk.buyerfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The daily deal: every day one task for everybody, "earn so much at the buyer by selling items of this kind". Progress,
 * the streak of days and the reward are in daily.log; a line is with the system before its change counts, the line of a
 * finished day carries the reward chosen for it, so a crash can neither give it twice nor finish the day twice. No Bukkit.
 *
 * <pre>S uuid day progress streak last .        his state (the last line of him counts)
 * D uuid day progress streak last reward .    the day is done, this reward is his
 * P uuid day .                                 the reward has been handed out
 * M from to .                                  everything of him has another UUID</pre>
 */
public final class Daily {

    public static final class Task {
        public final String id;
        public final String text;
        public final double sum;
        final Set<String> items = new LinkedHashSet<>();

        public Task(String id, String text, double sum, Collection<String> items) {
            this.id = id;
            this.text = text;
            this.sum = sum;
            items.forEach(i -> this.items.add(i.trim().toUpperCase(Locale.ROOT)));
        }

        /** @param item material of the goods, @param key its name in items.yml */
        public boolean counts(String item, String key) {
            return items.contains(item.toUpperCase(Locale.ROOT)) || items.contains(key.toUpperCase(Locale.ROOT));
        }
    }

    public static final class Reward {
        public final int weight;
        public final String text;
        public final double money;
        public final long amethysts;
        public final String item;
        public final String command;
        /** A sale multiplier: level (0 = none), stacks, scope ("" = everything). */
        public int level;
        public long stacks;
        public String scope = "";

        public Reward(int weight, String text, double money, long amethysts, String item, String command) {
            this.weight = weight;
            this.text = text;
            this.money = money;
            this.amethysts = amethysts;
            this.item = item;
            this.command = command;
        }
    }

    public static final class Rules {
        public boolean enabled = true;
        public int resetHour;
        public ZoneId zone = ZoneId.systemDefault();
        public int max = 14;
        /** A missed day takes one away; otherwise it begins again. */
        public boolean minus;
        public final List<Task> tasks = new ArrayList<>();
        public final List<Reward> rewards = new ArrayList<>();
    }

    /** What a player has; never changed, a change makes a new one. */
    public static final class State {
        public final String day;
        public final double progress;
        public final int streak;
        /** The last day he finished, or "". */
        public final String last;

        State(String day, double progress, int streak, String last) {
            this.day = day;
            this.progress = progress;
            this.streak = streak;
            this.last = last;
        }
    }

    /** A day was just finished. */
    public static final class Done {
        public final int reward;
        public final int streak;

        Done(int reward, int streak) {
            this.reward = reward;
            this.streak = streak;
        }
    }

    private static final String END = "\t.";

    private final File file;
    private final Consumer<String> warn;
    private final Map<UUID, State> states = new HashMap<>();
    private volatile Rules rules = new Rules();
    private FileOutputStream out;

    /** @param warn what is said in the console */
    public Daily(File file, Consumer<String> warn) throws IOException {
        this.file = file;
        this.warn = warn;
        load();
    }

    public void rules(Rules r) {
        rules = r;
    }

    public Rules rules() {
        return rules;
    }

    // ---------------------------------------------------------------- days

    /** The day a moment belongs to: it begins at the reset hour. */
    public static LocalDate dayOf(long now, ZoneId zone, int resetHour) {
        return Instant.ofEpochMilli(now).atZone(zone).minusHours(resetHour).toLocalDate();
    }

    public String day(long now) {
        Rules r = rules;
        return dayOf(now, r.zone, r.resetHour).toString();
    }

    /** Milliseconds until the next day. */
    public long left(long now) {
        Rules r = rules;
        LocalDate next = dayOf(now, r.zone, r.resetHour).plusDays(1);
        return Math.max(0, next.atStartOfDay(r.zone).plusHours(r.resetHour).toInstant().toEpochMilli() - now);
    }

    /** The task of a day: one after the other in the order of the file. Null when there is none. */
    public Task task(String day) {
        List<Task> all = rules.tasks;
        return all.isEmpty() ? null : all.get((int) Math.floorMod(LocalDate.parse(day).toEpochDay(), (long) all.size()));
    }

    // ---------------------------------------------------------------- the streak

    static int shown(int streak, String last, String today, int max, boolean minus) {
        if (last.isEmpty()) {
            return 0;
        }
        long gap = ChronoUnit.DAYS.between(LocalDate.parse(last), LocalDate.parse(today));
        if (gap <= 1) {
            return Math.min(max, streak);
        }
        return minus ? (int) Math.max(0, Math.min(max, streak) - (gap - 1)) : 0;
    }

    /** After the day today is finished. */
    static int next(int streak, String last, String today, int max, boolean minus) {
        return Math.min(max, shown(streak, last, today, max, minus) + 1);
    }

    // ---------------------------------------------------------------- players

    /** His state for this day: progress of another day counts as nothing. */
    public synchronized State state(UUID id, String day) {
        State s = states.get(id);
        if (s == null) {
            return new State(day, 0, 0, "");
        }
        return s.day.equals(day) ? s : new State(day, 0, s.streak, s.last);
    }

    /** The streak as it stands today, with missed days. */
    public int streak(UUID id, String day) {
        State s = state(id, day);
        Rules r = rules;
        return shown(s.streak, s.last, day, r.max, r.minus);
    }

    public synchronized boolean done(UUID id, String day) {
        State s = states.get(id);
        return s != null && s.last.equals(day);
    }

    /**
     * Money he has just earned with goods that count for today's task.
     *
     * @return the finished day with its reward when this sale has finished it, otherwise null
     * @throws IOException when it could not be written down; then nothing has changed
     */
    public synchronized Done earned(UUID id, double sum, long now, Random random) throws IOException {
        Rules r = rules;
        String day = day(now);
        Task t = task(day);
        if (!r.enabled || t == null || sum <= 0 || done(id, day)) {
            return null;
        }
        State s = state(id, day);
        double progress = s.progress + sum;
        if (progress + 1e-9 < t.sum) {
            put(id, new State(day, progress, s.streak, s.last), "S", null);
            return null;
        }
        int streak = next(s.streak, s.last, day, r.max, r.minus);
        int reward = pick(r.rewards, random);
        put(id, new State(day, Math.min(progress, t.sum), streak, day), "D", String.valueOf(reward));
        return new Done(reward, streak);
    }

    static int pick(List<Reward> all, Random random) {
        int total = 0;
        for (Reward w : all) {
            total += Math.max(0, w.weight);
        }
        if (total <= 0) {
            return -1;
        }
        int n = random.nextInt(total);
        for (int i = 0; i < all.size(); i++) {
            n -= Math.max(0, all.get(i).weight);
            if (n < 0) {
                return i;
            }
        }
        return -1;
    }

    /** The reward of that day has been handed out. */
    public synchronized void paid(UUID id, String day) {
        try {
            write("P\t" + id + "\t" + day);
        } catch (IOException e) {
            warn.accept("daily.log: " + e.getMessage());
        }
    }

    /** For admins and tests: his state as it is written. */
    public synchronized void set(UUID id, State s) throws IOException {
        put(id, s, "S", null);
    }

    /** Everything of him belongs to the new UUID. A second time nothing changes. */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        State s = states.get(from);
        if (s == null || from.equals(to)) {
            return false;
        }
        write("M\t" + from + "\t" + to);
        states.remove(from);
        states.put(to, s);
        return true;
    }

    private void put(UUID id, State s, String kind, String reward) throws IOException {
        write(kind + "\t" + id + "\t" + s.day + "\t" + s.progress + "\t" + s.streak + "\t" + (s.last.isEmpty() ? "-" : s.last) + (reward == null ? "" : "\t" + reward));
        states.put(id, s);
    }

    // ---------------------------------------------------------------- the file

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException("daily.log is not open");
        }
        long before = out.getChannel().size();
        try {
            out.write((line + END + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            out.getChannel().truncate(before);
            throw e;
        }
    }

    /** Reads the log, then writes it again with one line per player. A reward that was chosen but not handed out is told. */
    private void load() throws IOException {
        Map<String, String> open = new HashMap<>(); // uuid day -> reward
        if (file.exists()) {
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                if (!line.endsWith(END)) {
                    continue; // the server died while it was written: it has not happened
                }
                String[] f = line.substring(0, line.length() - END.length()).split("\t", -1);
                try {
                    switch (f[0]) {
                        case "S":
                        case "D":
                            UUID id = UUID.fromString(f[1]);
                            states.put(id, new State(f[2], Double.parseDouble(f[3]), Integer.parseInt(f[4]), f[5].equals("-") ? "" : f[5]));
                            if (f[0].equals("D")) {
                                open.put(id + " " + f[2], f[6]);
                            }
                            break;
                        case "P":
                            open.remove(f[1] + " " + f[2]);
                            break;
                        case "M":
                            State s = states.remove(UUID.fromString(f[1]));
                            if (s != null) {
                                states.put(UUID.fromString(f[2]), s);
                            }
                            break;
                        default:
                    }
                } catch (RuntimeException e) {
                    warn.accept("daily.log: a line that cannot be read is left out: " + line);
                }
            }
        }
        open.forEach((who, reward) -> warn.accept("daily.log: the reward " + reward + " of the daily deal of " + who
                + " was chosen, but the server stopped before it was handed out. It is not given again; give it by hand if he did not get it."));
        StringBuilder b = new StringBuilder("# written by BuyerFy, do not edit\n");
        states.forEach((id, s) -> b.append("S\t").append(id).append('\t').append(s.day).append('\t').append(s.progress).append('\t').append(s.streak).append('\t')
                .append(s.last.isEmpty() ? "-" : s.last).append(END).append('\n'));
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

    public synchronized Map<UUID, State> all() {
        return Collections.unmodifiableMap(new HashMap<>(states));
    }
}
