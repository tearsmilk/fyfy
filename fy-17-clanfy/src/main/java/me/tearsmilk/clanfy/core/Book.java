package me.tearsmilk.clanfy.core;

import me.tearsmilk.clanfy.util.SafeFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * All clans. The file is journal and store in one: every change is one line, written before it counts, and reading all lines
 * again gives the same. What cannot be written does not happen. Sums are whole coins. Any thread. No Bukkit.
 *
 * <p>The coins of the players lie with another plugin. So a payment is written down before it and after it, with the balance
 * from before, and after a crash in between {@link Money} finds out whether it has happened.
 */
public final class Book {

    /**
     * Money on its way out of the pocket of a player.
     *
     * @param before his balance before it
     * @param clan   where it goes to, 0 = he makes a new one
     * @param name   what that is to be called
     */
    public record Take(long id, UUID who, long coins, String bank, double before, long clan, String name) {}

    /** Money on its way to somebody who is owed it. */
    public record Pay(long id, UUID who, long coins, String bank, double before) {}

    /** Coins; more is not exact any more in the money of other plugins. */
    public static final long MOST = 1_000_000_000_000L;
    private static final String END = "\t.";
    private static final int LONG = 10_000;

    private final File file;
    private final Map<Long, Clan> clans = new LinkedHashMap<>();
    private final Map<UUID, Long> where = new HashMap<>();
    private final Map<UUID, String> players = new HashMap<>();
    private final Map<UUID, String> skins = new HashMap<>();
    private final Map<UUID, Long> due = new HashMap<>();
    /** When he sees the armour of his clan in its colour. Who has never chosen is not in it. */
    private final Map<UUID, Shown> glow = new HashMap<>();
    private final Map<Long, Take> taking = new LinkedHashMap<>();
    private final Map<Long, Pay> paying = new LinkedHashMap<>();
    /** Seconds that are not in the file yet. */
    private final Map<Long, Integer> played = new HashMap<>();
    private long last;
    private FileOutputStream out;
    private boolean unsynced;

    /** @throws IOException when the file is there and cannot be read: then nothing may be changed */
    public Book(File file, Logger logger) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParentFile().toPath());
        byte[] text = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
        int whole = text.length;
        while (whole > 0 && text[whole - 1] != '\n') {
            whole--;
        }
        boolean unended = whole < text.length;
        if (unended && !new String(text, whole, text.length - whole, StandardCharsets.UTF_8).endsWith(END)) {
            try (FileOutputStream half = new FileOutputStream(file, true)) { // the server died in the middle of it, so it has not happened
                half.getChannel().truncate(whole);
            }
            text = Arrays.copyOf(text, whole);
            unended = false;
        }
        int lines = 0;
        int bad = 0;
        for (String line : new String(text, StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.isEmpty()) {
                continue;
            }
            lines++;
            try {
                if (!line.endsWith(END)) {
                    throw new IllegalArgumentException("no end");
                }
                apply(line.substring(0, line.length() - END.length()).split("\t", -1));
            } catch (RuntimeException e) {
                bad++;
            }
        }
        if (bad > 0) {
            File copy = new File(file.getPath() + ".broken");
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            logger.severe(file.getName() + ": " + bad + " lines cannot be read, they do not count. The file as it was: " + copy.getName());
        }
        if (lines > LONG && taking.isEmpty() && paying.isEmpty()) {
            File old = new File(file.getParentFile(), "old/clans-" + System.currentTimeMillis() + ".txt");
            Files.createDirectories(old.getParentFile().toPath());
            Files.copy(file.toPath(), old.toPath());
            SafeFile.write(file, snapshot());
            unended = false;
        }
        out = new FileOutputStream(file, true);
        if (unended) {
            out.write('\n'); // only the line break is missing
        }
    }

    // ---------------------------------------------------------------- one line = one change

    private static String line(Object... fields) {
        StringBuilder b = new StringBuilder().append(System.currentTimeMillis());
        for (Object f : fields) {
            b.append('\t').append(String.valueOf(f).replaceAll("[\\t\\r\\n]", " ").trim());
        }
        return b.append(END).append('\n').toString();
    }

    /** A change that makes no sense (any more): somebody else was faster, or a number is too big. Nothing has changed. */
    public static final class Refused extends IOException {
        Refused(String line, RuntimeException why) {
            super(line.trim() + ": " + why, why);
        }
    }

    /** Written, and then it counts. @throws IOException when it cannot be written, or {@link Refused}: then nothing has changed */
    private void add(Object... fields) throws IOException {
        if (out == null) {
            throw new IOException("closed");
        }
        String line = line(fields);
        long before = file.length();
        try {
            out.write(line.getBytes(StandardCharsets.UTF_8)); // with the system: a killed server does not lose it
            unsynced = true;
        } catch (IOException e) {
            out.getChannel().truncate(before); // a full disk: half a line must not stay
            throw e;
        }
        try {
            apply(line.substring(0, line.length() - END.length() - 1).split("\t", -1));
        } catch (RuntimeException e) {
            out.getChannel().truncate(before); // else it would be a bad line at every start
            throw new Refused(line, e);
        }
    }

    private static UUID id(String text) {
        return UUID.fromString(text);
    }

    private static long number(String text) {
        return Long.parseLong(text);
    }

    private static long sum(String text) {
        long n = Long.parseLong(text);
        if (n < 0 || n > MOST) {
            throw new IllegalArgumentException(text);
        }
        return n;
    }

    /** @throws RuntimeException when it makes no sense; then nothing has changed */
    private void apply(String[] f) {
        switch (f[1]) {
            case "TAKE" -> { // number who name coins bank before clan newname
                Take t = new Take(number(f[2]), id(f[3]), sum(f[5]), f[6], Double.parseDouble(f[7]), number(f[8]), f[9]);
                taking.put(t.id, t);
                players.put(t.who, f[4]);
                last = Math.max(last, t.id);
            }
            case "NOTTAKEN" -> taking.remove(number(f[2]));
            case "TAKEN" -> {
                Take t = taking.remove(number(f[2]));
                Clan c = clans.get(t.clan);
                // whether it looks like another one was asked before; that rule may change, what is in this file stays
                if (t.clan == 0 && clans.values().stream().noneMatch(x -> x.name().equalsIgnoreCase(t.name)) && !where.containsKey(t.who)) {
                    put(new Clan(t.id, t.name, t.who, List.of(), Set.of(), 1, 0, 0, 0, "", false, Map.of(), 0, number(f[0])));
                } else if (c != null && c.treasury() + t.coins <= MOST) {
                    edit(c.id(), e -> e.treasury += t.coins);
                } else { // the clan is gone meanwhile
                    due.merge(t.who, t.coins, Long::sum);
                }
            }
            case "OUT" -> { // clan who name coins: from the treasury, he is owed it now
                long n = sum(f[5]);
                edit(number(f[2]), e -> e.treasury = less(e.treasury, n));
                due.merge(id(f[3]), n, Long::sum);
                players.put(id(f[3]), f[4]);
            }
            case "PAY" -> { // number who coins bank before
                Pay p = new Pay(number(f[2]), id(f[3]), sum(f[4]), f[5], Double.parseDouble(f[6]));
                paying.put(p.id, p);
                last = Math.max(last, p.id);
            }
            case "NOTPAID" -> paying.remove(number(f[2]));
            case "PAID" -> {
                Pay p = paying.remove(number(f[2]));
                due.computeIfPresent(p.who, (k, v) -> v <= p.coins ? null : v - p.coins);
            }
            case "JOIN" -> { // clan who name
                UUID who = id(f[3]);
                if (where.containsKey(who)) {
                    throw new IllegalArgumentException("has a clan");
                }
                edit(number(f[2]), e -> e.members.add(who));
                players.put(who, f[4]);
            }
            case "LEFT", "KICKED" -> { // clan who
                UUID who = id(f[3]);
                edit(number(f[2]), e -> {
                    if (!e.members.remove(who)) {
                        throw new IllegalArgumentException("not a member");
                    }
                    e.deputies.remove(who);
                });
            }
            case "DEPUTY" -> { // clan who yes
                UUID who = id(f[3]);
                boolean yes = Boolean.parseBoolean(f[4]);
                edit(number(f[2]), e -> {
                    if (!e.members.contains(who)) {
                        throw new IllegalArgumentException("not a member");
                    }
                    if (yes) {
                        e.deputies.add(who);
                    } else {
                        e.deputies.remove(who);
                    }
                });
            }
            case "LEADER" -> { // clan who [deputy]: what the old one is then, in older lines a member
                UUID who = id(f[3]);
                edit(number(f[2]), e -> {
                    if (!e.members.contains(who)) {
                        throw new IllegalArgumentException("not a member");
                    }
                    e.members.set(e.members.indexOf(who), e.leader);
                    if (f.length > 4 && f[4].equals("deputy")) {
                        e.deputies.add(e.leader);
                    }
                    e.leader = who;
                    e.deputies.remove(who);
                });
            }
            case "GONE" -> { // clan why: what is in the treasury is owed to the leader
                Clan c = clans.get(number(f[2]));
                drop(c);
                if (c.treasury() > 0) {
                    due.merge(c.leader(), c.treasury(), Long::sum);
                }
            }
            case "LEVEL" -> { // clan points coins
                long points = sum(f[3]);
                long coins = sum(f[4]);
                edit(number(f[2]), e -> {
                    e.points = less(e.points, points);
                    e.treasury = less(e.treasury, coins);
                    e.level++;
                });
            }
            case "POINTS" -> { // clan n coins
                long n = sum(f[3]);
                long coins = sum(f[4]);
                edit(number(f[2]), e -> {
                    e.treasury = less(e.treasury, coins);
                    e.points += n;
                });
            }
            case "SLOT" -> { // clan coins
                long coins = sum(f[3]);
                edit(number(f[2]), e -> {
                    e.treasury = less(e.treasury, coins);
                    e.slots++;
                });
            }
            case "SET" -> { // clan what n: by an admin
                long n = sum(f[4]);
                edit(number(f[2]), e -> {
                    switch (f[3]) {
                        case "points" -> e.points = n;
                        case "level" -> e.level = (int) Math.max(1, n);
                        case "treasury" -> e.treasury = n;
                        default -> throw new IllegalArgumentException(f[3]);
                    }
                });
            }
            case "COLOR" -> edit(number(f[2]), e -> e.color = f[3]);
            case "FRIENDLY" -> edit(number(f[2]), e -> e.friendly = Boolean.parseBoolean(f[3]));
            case "SPOT" -> { // clan n world x y z yaw pitch
                Clan.Spot s = new Clan.Spot(f[4], Double.parseDouble(f[5]), Double.parseDouble(f[6]), Double.parseDouble(f[7]), Float.parseFloat(f[8]), Float.parseFloat(f[9]));
                edit(number(f[2]), e -> e.spots.put(Integer.parseInt(f[3]), s));
            }
            case "PLAYED" -> { // clan seconds: all of them
                edit(number(f[2]), e -> e.played = number(f[3]));
                played.remove(number(f[2]));
            }
            case "GLOW" -> glow.put(id(f[2]), Shown.of(f[3])); // who when
            case "NAME" -> players.put(id(f[2]), f[3]);
            case "SKIN" -> skins.put(id(f[2]), f[3]);
            case "MOVE" -> moved(id(f[2]), id(f[3]));
            // what a long file becomes
            case "=LAST" -> last = number(f[2]);
            case "=DUE" -> due.put(id(f[2]), sum(f[3]));
            case "=CLAN" -> { // id name leader members level points treasury slots color friendly played created [deputies]
                put(new Clan(number(f[2]), f[3], id(f[4]), ids(f[5]), f.length > 14 ? new HashSet<>(ids(f[14])) : Set.of(), Integer.parseInt(f[6]), number(f[7]), sum(f[8]), Integer.parseInt(f[9]), f[10], Boolean.parseBoolean(f[11]), Map.of(),
                        number(f[12]), number(f[13])));
            }
            default -> throw new IllegalArgumentException(f[1]);
        }
    }

    private static List<UUID> ids(String text) {
        List<UUID> out = new ArrayList<>();
        for (String one : text.split(",")) {
            if (!one.isEmpty()) {
                out.add(id(one));
            }
        }
        return out;
    }

    private static String ids(Collection<UUID> all) {
        return String.join(",", all.stream().map(UUID::toString).toList());
    }

    private static long less(long has, long n) {
        if (has < n) {
            throw new IllegalArgumentException("only " + has);
        }
        return has - n;
    }

    private void edit(long id, Consumer<Clan.Edit> change) {
        Clan before = clans.get(id);
        Clan now = before.with(change); // throws before anything is different
        drop(before);
        put(now);
    }

    private void put(Clan c) {
        clans.put(c.id(), c);
        c.everybody().forEach(u -> where.put(u, c.id()));
    }

    private void drop(Clan c) {
        clans.remove(c.id());
        c.everybody().forEach(where::remove);
    }

    /** What was his under the old id is his under the new one. When both have a clan, the one he leads stays, else that of the new id. */
    private void moved(UUID from, UUID to) {
        Clan a = of(from);
        Clan b = of(to);
        if (a != null && b != null && a.id() == b.id()) {
            edit(a.id(), e -> {
                e.leader = e.leader.equals(from) ? to : e.leader;
                e.members.removeIf(u -> u.equals(from) || u.equals(to) && a.leader().equals(from));
                e.deputies.remove(from);
                e.deputies.retainAll(e.members);
            });
        } else if (a != null) {
            boolean leads = a.leader().equals(from);
            if (b != null && leads && !b.leader().equals(to)) {
                edit(b.id(), e -> {
                    e.members.remove(to);
                    e.deputies.remove(to);
                });
                b = null;
            }
            if (b == null) {
                edit(a.id(), e -> {
                    e.leader = e.leader.equals(from) ? to : e.leader;
                    e.members.replaceAll(u -> u.equals(from) ? to : u);
                    if (e.deputies.remove(from)) {
                        e.deputies.add(to);
                    }
                });
            } else if (!leads) {
                edit(a.id(), e -> {
                    e.members.remove(from);
                    e.deputies.remove(from);
                });
            } else if (!a.members().isEmpty()) { // he leads both: the older member goes on with this one
                edit(a.id(), e -> {
                    e.leader = e.members.remove(0);
                    e.deputies.remove(e.leader);
                });
            } else {
                drop(a);
                due.merge(to, a.treasury(), Long::sum);
            }
        }
        taking.replaceAll((k, t) -> t.who.equals(from) ? new Take(t.id, to, t.coins, t.bank, t.before, t.clan, t.name) : t);
        paying.replaceAll((k, p) -> p.who.equals(from) ? new Pay(p.id, to, p.coins, p.bank, p.before) : p);
        Long owed = due.remove(from);
        if (owed != null) {
            due.merge(to, owed, Long::sum);
        }
        String name = players.remove(from);
        if (name != null) {
            players.putIfAbsent(to, name);
        }
        String skin = skins.remove(from);
        if (skin != null) {
            skins.putIfAbsent(to, skin);
        }
        Shown when = glow.remove(from);
        if (when != null) {
            glow.putIfAbsent(to, when);
        }
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder(line("=LAST", last));
        Set<UUID> known = new HashSet<>(where.keySet());
        known.addAll(due.keySet());
        for (Clan c : clans.values()) {
            b.append(line("=CLAN", c.id(), c.name(), c.leader(), ids(c.members()), c.level(), c.points(), c.treasury(), c.slots(), c.color(), c.friendly(), c.played(), c.created(), ids(c.deputies())));
            new TreeMap<>(c.spots()).forEach((n, s) -> b.append(line(spotLine(c.id(), n, s))));
        }
        players.forEach((k, v) -> b.append(known.contains(k) ? line("NAME", k, v) : ""));
        skins.forEach((k, v) -> b.append(known.contains(k) ? line("SKIN", k, v) : ""));
        due.forEach((k, v) -> b.append(line("=DUE", k, v)));
        glow.forEach((k, v) -> b.append(line("GLOW", k, v.word)));
        return b.toString();
    }

    private static Object[] spotLine(long clan, int n, Clan.Spot s) {
        return new Object[] {"SPOT", clan, n, s.world(), s.x(), s.y(), s.z(), s.yaw(), s.pitch()};
    }

    // ---------------------------------------------------------------- what there is

    /** Null when he has none. */
    public synchronized Clan of(UUID who) {
        Long id = where.get(who);
        return id == null ? null : clans.get(id);
    }

    public synchronized Clan clan(long id) {
        return clans.get(id);
    }

    /** By its name, else one that looks the same; null when there is none. */
    public synchronized Clan named(String name) {
        Clan like = null;
        String key = Names.key(name);
        for (Clan c : clans.values()) {
            if (c.name().equalsIgnoreCase(name)) {
                return c;
            }
            like = like == null && Names.key(c.name()).equals(key) ? c : like;
        }
        return like;
    }

    /** The highest level first, then the most points, then the oldest. */
    public synchronized List<Clan> all() {
        List<Clan> out = new ArrayList<>(clans.values());
        out.sort(Comparator.comparingInt(Clan::level).thenComparingLong(Clan::points).reversed().thenComparingLong(Clan::id));
        return out;
    }

    /** The name of a player who has been here; "?" when nobody knows it. */
    public synchronized String name(UUID who) {
        return players.getOrDefault(who, "?");
    }

    /** The picture of his head; null when it is not known. */
    public synchronized String skin(UUID who) {
        return skins.get(who);
    }

    /** Null when he has never chosen. */
    public synchronized Shown glow(UUID who) {
        return glow.get(who);
    }

    public synchronized Map<UUID, Long> due() {
        return new LinkedHashMap<>(due);
    }

    public synchronized List<Take> taking() {
        return List.copyOf(taking.values());
    }

    public synchronized List<Pay> paying() {
        return List.copyOf(paying.values());
    }

    // ---------------------------------------------------------------- changes; the rules are checked by Clans

    public synchronized long take(UUID who, String name, long coins, String bank, double before, long clan, String newName) throws IOException {
        long id = last + 1;
        add("TAKE", id, who, name, coins, bank, before, clan, newName);
        return id;
    }

    public synchronized void taken(long id, boolean yes) throws IOException {
        add(yes ? "TAKEN" : "NOTTAKEN", id);
    }

    public synchronized void out(long clan, UUID who, String name, long coins) throws IOException {
        add("OUT", clan, who, name, coins);
    }

    /** @throws Refused when he is not owed so much (any more), for example because the debt has moved to another id */
    public synchronized long pay(UUID who, long coins, String bank, double before) throws IOException {
        if (due.getOrDefault(who, 0L) < coins) {
            throw new Refused("PAY " + who + " " + coins, new IllegalStateException("only " + due.get(who)));
        }
        long id = last + 1;
        add("PAY", id, who, coins, bank, before);
        return id;
    }

    public synchronized void paid(long id, boolean yes) throws IOException {
        add(yes ? "PAID" : "NOTPAID", id);
    }

    public synchronized void join(long clan, UUID who, String name) throws IOException {
        add("JOIN", clan, who, name);
    }

    public synchronized void leave(long clan, UUID who, boolean kicked) throws IOException {
        add(kicked ? "KICKED" : "LEFT", clan, who);
    }

    /** The old one is a deputy then, however many there are. */
    public synchronized void leader(long clan, UUID who) throws IOException {
        add("LEADER", clan, who, "deputy");
    }

    public synchronized void deputy(long clan, UUID who, boolean yes) throws IOException {
        add("DEPUTY", clan, who, yes);
    }

    public synchronized void delete(long clan, String by) throws IOException {
        add("GONE", clan, by);
    }

    public synchronized void level(long clan, long points, long coins) throws IOException {
        add("LEVEL", clan, points, coins);
    }

    public synchronized void points(long clan, long n, long coins) throws IOException {
        add("POINTS", clan, n, coins);
    }

    public synchronized void slot(long clan, long coins) throws IOException {
        add("SLOT", clan, coins);
    }

    /** @param what points, level or treasury */
    public synchronized void set(long clan, String what, long n) throws IOException {
        add("SET", clan, what, n);
    }

    public synchronized void color(long clan, String color) throws IOException {
        add("COLOR", clan, color);
    }

    public synchronized void friendly(long clan, boolean yes) throws IOException {
        add("FRIENDLY", clan, yes);
    }

    public synchronized void spot(long clan, int n, Clan.Spot s) throws IOException {
        add(spotLine(clan, n, s));
    }

    public synchronized void glow(UUID who, Shown when) throws IOException {
        if (glow.get(who) != when) {
            add("GLOW", who, when.word);
        }
    }

    /** What he is called now, and how his head looks. Only written when it is new and he has a clan. */
    public synchronized void seen(UUID who, String name, String skin) throws IOException {
        if (!where.containsKey(who)) {
            return;
        }
        if (!name.equals(players.get(who))) {
            add("NAME", who, name);
        }
        if (skin != null && !skin.equals(skins.get(who))) {
            add("SKIN", who, skin);
        }
    }

    /** @return whether anything was his */
    public synchronized boolean move(UUID from, UUID to) throws IOException {
        if (!where.containsKey(from) && !due.containsKey(from) && !glow.containsKey(from) && !players.containsKey(from)) {
            return false;
        }
        add("MOVE", from, to);
        return true;
    }

    // ---------------------------------------------------------------- time

    /** The leader has played one more second. In memory until {@link #savePlayed}. */
    public synchronized void second(long clan, long enough) {
        Clan c = clans.get(clan);
        if (c != null && played(clan) < enough) { // what nobody needs is not counted
            played.merge(clan, 1, Integer::sum);
        }
    }

    public synchronized long played(long clan) {
        Clan c = clans.get(clan);
        return c == null ? 0 : c.played() + played.getOrDefault(clan, 0);
    }

    public synchronized void savePlayed() throws IOException {
        for (long id : new ArrayList<>(played.keySet())) {
            if (clans.containsKey(id)) {
                add("PLAYED", id, played(id));
            } else {
                played.remove(id);
            }
        }
    }

    /** What the system has goes to the disk. */
    public void sync() throws IOException {
        FileOutputStream now;
        synchronized (this) {
            if (!unsynced || out == null) {
                return;
            }
            unsynced = false;
            now = out;
        }
        now.getFD().sync();
    }

    public synchronized void close() throws IOException {
        if (out != null) {
            out.getFD().sync();
            out.close();
            out = null;
        }
    }
}
