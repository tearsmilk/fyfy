package me.tearsmilk.buyerfy.stages;

import me.tearsmilk.buyerfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The trade stages of every player and what they have given him (perks), in stages.log. One stage after the other: the
 * active one counts the money earned from the moment it became active; a finished stage waits until its reward is taken.
 * Every change is a line that is with the system before it counts; taking a reward is written before it is handed out,
 * so it is never handed out twice. No Bukkit.
 *
 * <pre>S uuid done progress claimed .           stages: how many are done, money of the active one, taken rewards (bits)
 * C uuid stage .                             the reward of this stage is his (written before it is handed out)
 * G uuid stage .                             it has been handed out
 * P uuid limit trade offers .                perks that are numbers: more sale limit, slots in trade, slots in offers
 * B uuid level scope items .                 a sale multiplier: so many items may still be sold with it
 * M from to .                                everything of him has another UUID</pre>
 */
public final class StageBook {

    /** The stages of the file, in their order. */
    public static final class Stage {
        public final double sum;
        /** An item list of the file, or null = any goods. */
        public final StageRules.Category category;

        public Stage(double sum, StageRules.Category category) {
            this.sum = sum;
            this.category = category;
        }
    }

    /** What a player has; changes make a new one. */
    public static final class State {
        public final int done;
        public final double progress;
        public final long claimed;

        State(int done, double progress, long claimed) {
            this.done = done;
            this.progress = progress;
            this.claimed = claimed;
        }

        public boolean claimed(int stage) {
            return stage < 64 && (claimed & (1L << stage)) != 0;
        }
    }

    /** Numbers that a stage can add for good. */
    public static final class Perks {
        public final int limit;
        public final int trade;
        public final int offers;

        Perks(int limit, int trade, int offers) {
            this.limit = limit;
            this.trade = trade;
            this.offers = offers;
        }
    }

    /** A sale multiplier he owns: level, where it counts ("" = everything, else a category of the goods), items left. */
    public static final class Buff {
        public final int level;
        public final String scope;
        public final long items;

        Buff(int level, String scope, long items) {
            this.level = level;
            this.scope = scope;
            this.items = items;
        }
    }

    private static final String END = "\t.";
    private static final State NEW = new State(0, 0, 0);
    private static final Perks NONE = new Perks(0, 0, 0);

    private final File file;
    private final Consumer<String> warn;
    private final Map<UUID, State> states = new HashMap<>();
    private final Map<UUID, Perks> perks = new HashMap<>();
    /** uuid -> "level scope" -> buff */
    private final Map<UUID, Map<String, Buff>> buffs = new HashMap<>();
    private FileOutputStream out;

    public StageBook(File file, Consumer<String> warn) throws IOException {
        this.file = file;
        this.warn = warn;
        load();
    }

    // ---------------------------------------------------------------- stages

    public synchronized State state(UUID id) {
        return states.getOrDefault(id, NEW);
    }

    /**
     * Money he has just earned by selling goods of this material or name. Only the active stage counts it; reaching its
     * sum finishes it, the next one begins with nothing.
     *
     * @return the number of the stage that was finished now (from 0), or -1
     */
    public synchronized int earned(UUID id, List<Stage> stages, String material, String key, double sum) throws IOException {
        State s = state(id);
        if (sum <= 0 || s.done >= stages.size()) {
            return -1;
        }
        Stage now = stages.get(s.done);
        if (now.category != null && !now.category.counts(material, key)) {
            return -1;
        }
        double progress = s.progress + sum;
        if (progress + 1e-9 < now.sum) {
            put(id, new State(s.done, progress, s.claimed));
            return -1;
        }
        put(id, new State(s.done + 1, 0, s.claimed));
        return s.done;
    }

    /**
     * Marks the reward of a finished stage as his, before it is handed out.
     *
     * @return false when the stage is not finished or its reward was taken already
     */
    public synchronized boolean claim(UUID id, int stage) throws IOException {
        State s = state(id);
        if (stage < 0 || stage >= s.done || stage >= 64 || s.claimed(stage)) {
            return false;
        }
        write("C\t" + id + "\t" + stage);
        put(id, new State(s.done, s.progress, s.claimed | (1L << stage)));
        return true;
    }

    /** The reward has been handed out. */
    public synchronized void given(UUID id, int stage) {
        try {
            write("G\t" + id + "\t" + stage);
        } catch (IOException e) {
            warn.accept("stages.log: " + e.getMessage());
        }
    }

    /** For admins: everything of his stages and perks is gone. */
    public synchronized void reset(UUID id) throws IOException {
        put(id, NEW);
        setPerks(id, NONE);
        for (Buff b : buffs(id)) {
            setBuff(id, b.level, b.scope, 0);
        }
    }

    /** For admins and tests. */
    public synchronized void set(UUID id, int done, double progress, long claimed) throws IOException {
        put(id, new State(done, progress, claimed));
    }

    private void put(UUID id, State s) throws IOException {
        write("S\t" + id + "\t" + s.done + "\t" + s.progress + "\t" + s.claimed);
        states.put(id, s);
    }

    // ---------------------------------------------------------------- perks

    public synchronized Perks perks(UUID id) {
        return perks.getOrDefault(id, NONE);
    }

    public synchronized void addPerks(UUID id, int limit, int trade, int offers) throws IOException {
        Perks p = perks(id);
        setPerks(id, new Perks(p.limit + limit, p.trade + trade, p.offers + offers));
    }

    private void setPerks(UUID id, Perks p) throws IOException {
        write("P\t" + id + "\t" + p.limit + "\t" + p.trade + "\t" + p.offers);
        perks.put(id, p);
    }

    public synchronized List<Buff> buffs(UUID id) {
        Map<String, Buff> mine = buffs.get(id);
        return mine == null ? Collections.<Buff>emptyList() : new ArrayList<>(mine.values());
    }

    public synchronized void addBuff(UUID id, int level, String scope, long items) throws IOException {
        Buff had = buffs.getOrDefault(id, Collections.<String, Buff>emptyMap()).get(level + " " + scope);
        setBuff(id, level, scope, (had == null ? 0 : had.items) + items);
    }

    /**
     * The buff that counts for goods of this category: the highest level of those for everything and for the category.
     *
     * @param category of the goods, or null when it has none (then only those for everything)
     */
    public synchronized Buff best(UUID id, String category) {
        Buff best = null;
        for (Buff b : buffs(id)) {
            if (b.items > 0 && (b.scope.isEmpty() || b.scope.equalsIgnoreCase(category == null ? "" : category)) && (best == null || b.level > best.level
                    || b.level == best.level && b.scope.length() > best.scope.length())) {
                best = b;
            }
        }
        return best;
    }

    /** Items were sold with the best buff for their category: it has so many fewer left. */
    public synchronized void consume(UUID id, String category, long items) throws IOException {
        Buff b = best(id, category);
        if (b != null && items > 0) {
            setBuff(id, b.level, b.scope, Math.max(0, b.items - items));
        }
    }

    private void setBuff(UUID id, int level, String scope, long items) throws IOException {
        write("B\t" + id + "\t" + level + "\t" + (scope.isEmpty() ? "*" : scope) + "\t" + items);
        Map<String, Buff> mine = buffs.computeIfAbsent(id, k -> new LinkedHashMap<>());
        if (items <= 0) {
            mine.remove(level + " " + scope);
        } else {
            mine.put(level + " " + scope, new Buff(level, scope, items));
        }
    }

    /** Everything of him belongs to the new UUID. A second time nothing changes. */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        if (from.equals(to) || !states.containsKey(from) && !perks.containsKey(from) && !buffs.containsKey(from)) {
            return false;
        }
        write("M\t" + from + "\t" + to);
        moveInMemory(from, to);
        return true;
    }

    private void moveInMemory(UUID from, UUID to) {
        State s = states.remove(from);
        if (s != null) {
            states.put(to, s);
        }
        Perks p = perks.remove(from);
        if (p != null) {
            perks.put(to, p);
        }
        Map<String, Buff> b = buffs.remove(from);
        if (b != null) {
            buffs.put(to, b);
        }
    }

    // ---------------------------------------------------------------- the file

    private void write(String line) throws IOException {
        if (out == null) {
            throw new IOException("stages.log is not open");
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
        Map<String, Boolean> open = new LinkedHashMap<>(); // "uuid stage" of rewards taken but not handed out
        if (file.exists()) {
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                if (!line.endsWith(END)) {
                    continue; // the server died while it was written: it has not happened
                }
                String[] f = line.substring(0, line.length() - END.length()).split("\t", -1);
                try {
                    UUID id = f.length > 1 ? UUID.fromString(f[1]) : null;
                    switch (f[0]) {
                        case "S":
                            states.put(id, new State(Integer.parseInt(f[2]), Double.parseDouble(f[3]), Long.parseLong(f[4])));
                            break;
                        case "C":
                            open.put(id + " " + f[2], true);
                            break;
                        case "G":
                            open.remove(id + " " + f[2]);
                            break;
                        case "P":
                            perks.put(id, new Perks(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4])));
                            break;
                        case "B":
                            String scope = f[3].equals("*") ? "" : f[3];
                            long items = Long.parseLong(f[4]);
                            Map<String, Buff> mine = buffs.computeIfAbsent(id, k -> new LinkedHashMap<>());
                            if (items <= 0) {
                                mine.remove(f[2] + " " + scope);
                            } else {
                                mine.put(f[2] + " " + scope, new Buff(Integer.parseInt(f[2]), scope, items));
                            }
                            break;
                        case "M":
                            moveInMemory(id, UUID.fromString(f[2]));
                            break;
                        default:
                    }
                } catch (RuntimeException e) {
                    warn.accept("stages.log: a line that cannot be read is left out: " + line);
                }
            }
        }
        open.keySet().forEach(k -> warn.accept("stages.log: the reward of stage " + (Integer.parseInt(k.substring(k.indexOf(' ') + 1)) + 1) + " of " + k.substring(0, k.indexOf(' '))
                + " was taken, but the server stopped before it was handed out. It is not given again; give it by hand if he did not get it."));
        StringBuilder b = new StringBuilder("# written by BuyerFy, do not edit\n");
        states.forEach((id, s) -> b.append("S\t").append(id).append('\t').append(s.done).append('\t').append(s.progress).append('\t').append(s.claimed).append(END).append('\n'));
        perks.forEach((id, p) -> b.append("P\t").append(id).append('\t').append(p.limit).append('\t').append(p.trade).append('\t').append(p.offers).append(END).append('\n'));
        buffs.forEach((id, all) -> all.values().forEach(x -> b.append("B\t").append(id).append('\t').append(x.level).append('\t').append(x.scope.isEmpty() ? "*" : x.scope)
                .append('\t').append(x.items).append(END).append('\n')));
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
}
