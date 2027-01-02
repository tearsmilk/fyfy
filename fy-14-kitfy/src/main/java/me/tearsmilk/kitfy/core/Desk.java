package me.tearsmilk.kitfy.core;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Everything that is remembered about players: when they claimed what, what waits in their box, which bundles are used
 * up. One lock for all of it, held for a few steps and one line of the log. What is in memory is always the last
 * snapshot plus the lines of the log behind it.
 */
public final class Desk {

    /** Where lines go. */
    public interface Log {
        void line(String line) throws IOException;
    }

    /** Why a kit cannot be claimed. */
    public enum No { COOLDOWN, ONCE, LIMIT }

    /** Whether a player may claim now. */
    public static final class Answer {
        /** Null = yes. */
        public No no;
        /** Milliseconds until it is possible again, 0 = never. */
        public long wait;
        /** Only from {@link #reserve}. */
        public Claim claim;
    }

    private static final class Account {
        String name = "";
        /** Orders everything he got, also when the clock is set back. */
        long lastTime;
        /** He was given the kits for the first join. */
        boolean first;
        /** They are still to come. */
        boolean due;
        final Map<String, Long> last = new TreeMap<>();
        /** Begin of the period and claims in it. */
        final Map<String, long[]> periods = new TreeMap<>();
        final List<Part> box = new ArrayList<>();
    }

    private final Log log;
    private final Map<UUID, Account> accounts = new HashMap<>();
    /** Reserved and written down, but nobody knows whether the money was taken: the server died. */
    private final Map<String, Claim> unsure = new LinkedHashMap<>();
    /** From before a crash: his inventory may be older than they are, then the items are gone from it. */
    private final Map<UUID, List<Delivery>> doubtful = new LinkedHashMap<>();
    /** Deliveries whose commands have not run yet: "kit, player". */
    private final Map<String, String> commands = new LinkedHashMap<>();
    /** New ids of players by their old ones: a bundle may still name the old one. */
    private final Map<UUID, UUID> moved = new HashMap<>();
    /** Who got something since he joined. */
    private final Set<UUID> fresh = new HashSet<>();
    private final Set<String> used = new HashSet<>();
    /** Ids the file of used bundles does not have yet. */
    private final List<String> usedFresh = new ArrayList<>();
    private int open;
    private boolean dirty;
    private boolean replaying;

    public Desk(Log log) {
        this.log = log;
    }

    private Account account(UUID player) {
        return accounts.computeIfAbsent(player, k -> new Account());
    }

    // ---------------------------------------------------------------- may he?

    public synchronized Answer look(UUID player, Rules r, long now) {
        Answer a = new Answer();
        Account me = accounts.get(player);
        Long last = me == null ? null : me.last.get(r.kit);
        if (last == null) {
            return a;
        }
        if (r.once) {
            a.no = No.ONCE;
            return a;
        }
        long wait = last + r.cooldown - now;
        if (r.cooldown > 0 && wait > 0) {
            a.no = No.COOLDOWN;
            a.wait = Math.min(wait, r.cooldown); // a clock that was wrong once does not lock a kit for years
            return a;
        }
        long[] p = me.periods.get(r.kit);
        if (r.limit > 0 && r.period > 0 && p != null && now - p[0] < r.period && p[1] >= r.limit) {
            a.no = No.LIMIT;
            a.wait = Math.min(r.period, p[0] + r.period - now);
        }
        return a;
    }

    /**
     * @param kind kit, or buy when he gets a bundle for money
     * @param free without cooldown and limits, and none of them starts
     */
    public synchronized Answer reserve(UUID player, String name, String id, Rules r, String kind, boolean free, long now) {
        Answer a = free ? new Answer() : look(player, r, now);
        if (a.no != null) {
            return a;
        }
        Claim c = new Claim();
        c.id = id;
        c.time = now;
        c.player = player;
        c.name = name;
        c.kit = r.kit;
        c.kind = kind;
        c.free = free;
        long[] p = accounts.containsKey(player) ? accounts.get(player).periods.get(r.kit) : null;
        c.period = p != null && (r.period <= 0 || now - p[0] < r.period && now >= p[0]) ? p[0] : now;
        begin(c);
        c.open = true;
        open++;
        a.claim = c;
        return a;
    }

    private void begin(Claim c) {
        if (c.free) {
            return;
        }
        Account me = account(c.player);
        c.oldLast = me.last.getOrDefault(c.kit, 0L);
        long[] p = me.periods.get(c.kit);
        c.oldPeriod = p == null ? null : p.clone();
        me.last.put(c.kit, c.time);
        me.periods.put(c.kit, new long[] {c.period, p != null && p[0] == c.period ? p[1] + 1 : 1});
        dirty = true;
    }

    private void undo(Claim c) {
        Account me = account(c.player);
        if (c.free || me.last.getOrDefault(c.kit, 0L) != c.time) {
            return; // another claim or a reset came in between, the later one counts
        }
        if (c.oldLast == 0) {
            me.last.remove(c.kit);
        } else {
            me.last.put(c.kit, c.oldLast);
        }
        if (c.oldPeriod == null) {
            me.periods.remove(c.kit);
        } else {
            me.periods.put(c.kit, c.oldPeriod);
        }
        dirty = true;
    }

    /** Before the money is taken. @throws IOException then nothing may happen */
    public synchronized void written(Claim c, double price, String economy, double before) throws IOException {
        c.price = price;
        c.economy = economy;
        c.before = before;
        log.line(c.line());
        c.written = true;
    }

    /** Nothing comes of it, everything is as before. */
    public synchronized void cancel(Claim c) {
        if (!c.open) {
            return;
        }
        end(c);
        undo(c);
        if (c.written) {
            write("X", c.id, c.time);
        }
    }

    private void end(Claim c) {
        if (c.open) {
            c.open = false;
            open--;
            dirty = true;
        }
    }

    /** Nobody can tell whether the money was taken. Does nothing when the claim has come to its end. */
    public synchronized void unclear(Claim c) {
        if (c.open) {
            unsure.put(c.id, c);
            end(c);
        }
    }

    // ---------------------------------------------------------------- handing over

    /** A form to fill in. */
    public synchronized Delivery delivery(UUID player, String name, String kind, String ref, String id, long now) {
        Delivery d = new Delivery();
        d.id = id;
        d.time = Math.max(now, account(player).lastTime + 1);
        d.player = player;
        d.name = name;
        d.kind = kind;
        d.ref = ref;
        return d;
    }

    /**
     * It has happened: the items are in the inventory and in the box, a bundle is used up.
     *
     * @param claim what it comes from, null when from none
     * @throws IOException then it counts as not happened, and the caller takes the items back
     */
    public synchronized void give(Delivery d, Claim claim) throws IOException {
        log.line(d.line());
        apply(d);
        if (!d.inventory.isEmpty() || d.kind.equals("bundle")) {
            fresh.add(d.player);
        }
        if (claim != null) {
            end(claim);
        }
    }

    private void apply(Delivery d) {
        Account me = account(d.player);
        me.name = d.name.isEmpty() ? me.name : d.name;
        me.lastTime = Math.max(me.lastTime, d.time);
        if (d.kind.equals("box")) {
            Part.remove(me.box, d.inventory);
        }
        me.box.addAll(d.box);
        if (d.kind.equals("bundle") && (used.add(d.ref) || !replaying)) {
            usedFresh.add(d.ref);
        }
        if (!d.commands.isEmpty()) {
            commands.put(d.id, d.commands + ", " + d.name);
        }
        unsure.remove(d.id);
        dirty = true;
    }

    /** The commands of a delivery have run. */
    public synchronized void ran(String id) {
        if (commands.remove(id) != null) {
            dirty = true;
            write("K", id);
        }
    }

    /** After a crash: nobody knows whether they have run. They are named and forgotten. */
    public synchronized List<String> lostCommands() {
        List<String> out = new ArrayList<>(commands.values());
        new ArrayList<>(commands.keySet()).forEach(this::ran);
        return out;
    }

    public synchronized List<Part> box(UUID player) {
        Account a = accounts.get(player);
        return a == null ? new ArrayList<>() : new ArrayList<>(a.box);
    }

    /** Orders everything a player got: the time of the last delivery. */
    public synchronized long last(UUID player) {
        Account a = accounts.get(player);
        return a == null ? 0 : a.lastTime;
    }

    /** He is new here: the kits for the first join are due until {@link #firstDone}. */
    public synchronized void firstDue(UUID player) {
        Account a = account(player);
        if (!a.first && !a.due) {
            a.due = true;
            dirty = true;
            write("F", player, "due");
        }
    }

    public synchronized boolean due(UUID player) {
        Account a = accounts.get(player);
        return a != null && a.due;
    }

    // ---------------------------------------------------------------- bundles

    public synchronized boolean used(String id) {
        return used.contains(id);
    }

    /** How many are known. */
    public synchronized int usedCount() {
        return used.size();
    }

    /** Only in memory until {@link #give} writes it. @return false when it was used before, also a moment ago on another thread */
    public synchronized boolean use(String id) {
        return used.add(id);
    }

    /** Nothing came of it. */
    public synchronized void unuse(String id) {
        used.remove(id);
    }

    public synchronized void loadUsed(Collection<String> ids) {
        used.addAll(ids);
    }

    /** What the file does not have yet. It is written before the next snapshot. */
    public synchronized List<String> usedFresh() {
        return new ArrayList<>(usedFresh);
    }

    public synchronized void usedSaved(Collection<String> ids) {
        usedFresh.removeAll(new HashSet<>(ids));
    }

    // ---------------------------------------------------------------- after a crash

    public synchronized List<Claim> unsure() {
        return new ArrayList<>(unsure.values());
    }

    /** The money was never taken. */
    public synchronized void dropped(Claim c) {
        if (unsure.remove(c.id) != null) {
            undo(c);
            write("X", c.id, c.time);
        }
    }

    /** One line of the time before a crash, from its beginning on: what may be missing in the inventories. */
    public synchronized void doubt(String[] f) {
        if (f[0].equals("G")) {
            Delivery d = Delivery.read(f);
            List<Delivery> mine = doubtful.computeIfAbsent(d.player, k -> new ArrayList<>());
            if (d.kind.equals("again")) { // it stands for all those before it
                mine.clear();
            }
            mine.add(d);
        } else if (f[0].equals("L")) { // the game has saved him
            doubtful.remove(UUID.fromString(f[1]));
        } else if (f[0].equals("M")) {
            moveDoubts(UUID.fromString(f[1]), UUID.fromString(f[2]));
        }
        dirty = true;
    }

    private boolean moveDoubts(UUID from, UUID to) {
        List<Delivery> old = doubtful.remove(from);
        if (old != null) {
            doubtful.computeIfAbsent(to, k -> new ArrayList<>()).addAll(old);
        }
        return old != null;
    }

    /** The oldest first. */
    public synchronized List<Delivery> doubtful(UUID player) {
        return new ArrayList<>(doubtful.getOrDefault(player, Collections.emptyList()));
    }

    /** His data are on the disk and have everything. */
    public synchronized void certain(UUID player) {
        dirty |= doubtful.remove(player) != null;
    }

    /** He left and the game has saved him. */
    public synchronized void left(UUID player) {
        if (fresh.remove(player)) {
            write("L", player);
        }
    }

    public synchronized Set<UUID> fresh() {
        return new HashSet<>(fresh);
    }

    // ---------------------------------------------------------------- admins

    /** @param kit null = all. @return whether there was something */
    public synchronized boolean reset(UUID player, String kit) {
        Account a = accounts.get(player);
        if (a == null) {
            return false;
        }
        boolean had = kit == null ? !a.last.isEmpty() || a.first : a.last.containsKey(kit);
        if (kit == null) {
            a.last.clear();
            a.periods.clear();
            a.first = false;
        } else {
            a.last.remove(kit);
            a.periods.remove(kit);
        }
        dirty = true;
        write("Z", player, kit == null ? "*" : kit);
        return had;
    }

    /** From another plugin: when he claimed it. What is known here and newer stays. @return whether it is news */
    public synchronized boolean imported(UUID player, String kit, long last) {
        Account a = account(player);
        if (a.last.getOrDefault(kit, 0L) >= last) {
            return false;
        }
        a.last.put(kit, last);
        dirty = true;
        write("I", player, kit, last);
        return true;
    }

    /** The first join is over for him, also when there was no kit for it. */
    public synchronized void firstDone(UUID player) {
        if (!account(player).first) {
            account(player).first = true;
            account(player).due = false;
            dirty = true;
            write("F", player);
        }
    }

    /** 0 = never. */
    public synchronized long claimed(UUID player, String kit) {
        Account a = accounts.get(player);
        return a == null ? 0 : a.last.getOrDefault(kit, 0L);
    }

    /** Somebody who got something, by name in any case; null when unknown. */
    public synchronized UUID find(String name) {
        for (Map.Entry<UUID, Account> e : accounts.entrySet()) {
            if (e.getValue().name.equalsIgnoreCase(name)) {
                return e.getKey();
            }
        }
        return null;
    }

    /** The player has a new id. @return whether there was anything */
    public synchronized boolean move(UUID from, UUID to) {
        boolean found = !to.equals(moved.get(from)) | moveDoubts(from, to);
        moved.remove(to);
        moved.put(from, to);
        Account old = accounts.remove(from);
        if (old != null) {
            Account now = account(to);
            now.name = now.name.isEmpty() ? old.name : now.name;
            now.lastTime = Math.max(now.lastTime, old.lastTime);
            now.first |= old.first;
            now.due = !now.first && (now.due || old.due);
            old.last.forEach((k, t) -> now.last.merge(k, t, Math::max));
            old.periods.forEach((k, p) -> now.periods.merge(k, p, (x, y) -> new long[] {Math.max(x[0], y[0]), x[1] + y[1]}));
            now.box.addAll(old.box);
            found = true;
        }
        for (Claim c : unsure.values()) {
            if (c.player.equals(from)) {
                c.player = to;
                found = true;
            }
        }
        if (found) {
            dirty = true;
            write("M", from, to);
        }
        return found;
    }

    /** Whether the second one is the same player under an older id. */
    public synchronized boolean same(UUID now, UUID before) {
        UUID at = before;
        for (int i = 0; i < 10 && at != null; i++) {
            if (at.equals(now)) {
                return true;
            }
            at = moved.get(at);
        }
        return false;
    }

    // ---------------------------------------------------------------- the log and the snapshot

    private void write(Object... fields) {
        if (replaying) {
            return;
        }
        try {
            log.line(DayLog.line(fields));
        } catch (IOException e) {
            dirty = true; // whoever writes has told the console; the next snapshot has it
        }
    }

    /** One line behind the snapshot. Kinds that are not ours are left alone. @throws RuntimeException when it is damaged */
    public synchronized void replay(String[] f) {
        replaying = true;
        try {
            switch (f[0]) {
                case "C": {
                    Claim c = Claim.read(f);
                    begin(c);
                    account(c.player).name = c.name;
                    unsure.put(c.id, c);
                    break;
                }
                case "X": {
                    Claim c = unsure.remove(f[1]);
                    if (c != null) {
                        undo(c);
                    }
                    break;
                }
                case "G":
                    apply(Delivery.read(f));
                    break;
                case "K":
                    commands.remove(f[1]);
                    break;
                case "Z":
                    reset(UUID.fromString(f[1]), f[2].equals("*") ? null : f[2]);
                    break;
                case "I":
                    imported(UUID.fromString(f[1]), f[2], Long.parseLong(f[3]));
                    break;
                case "F":
                    if (f.length > 2) {
                        firstDue(UUID.fromString(f[1]));
                    } else {
                        firstDone(UUID.fromString(f[1]));
                    }
                    break;
                case "M":
                    move(UUID.fromString(f[1]), UUID.fromString(f[2]));
                    break;
                default:
                    return;
            }
            dirty = true;
        } finally {
            replaying = false;
        }
    }

    public synchronized boolean dirty() {
        return dirty;
    }

    public synchronized void unsaved() {
        dirty = true;
    }

    /**
     * @param position asked while nothing can be written: snapshot and log fit together exactly
     * @return null when a claim is going on right now, try again
     */
    public synchronized YamlConfiguration snapshot(Supplier<String> position) {
        if (open > 0) {
            return null;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.options().header("KitFy writes this file itself. Kits are set in the folder kits.");
        y.set("log", position.get());
        accounts.forEach((id, a) -> {
            List<String> last = new ArrayList<>();
            a.last.forEach((k, t) -> last.add(k + "=" + t));
            List<String> periods = new ArrayList<>();
            a.periods.forEach((k, p) -> periods.add(k + "=" + p[0] + "/" + p[1]));
            y.set("players." + id, DayLog.line(a.name, a.lastTime, a.first ? 1 : a.due ? 2 : 0, String.join(";", last), String.join(";", periods), Part.text(a.box)));
        });
        List<String> payments = new ArrayList<>();
        unsure.values().forEach(c -> payments.add(c.line() + "\t" + DayLog.line(c.oldLast, c.oldPeriod == null ? "" : c.oldPeriod[0] + "/" + c.oldPeriod[1])));
        y.set("unsettled", payments);
        List<String> doubts = new ArrayList<>();
        doubtful.values().forEach(list -> list.forEach(d -> doubts.add(d.line())));
        y.set("doubtful", doubts);
        List<String> waiting = new ArrayList<>();
        commands.forEach((id, what) -> waiting.add(id + "=" + what));
        y.set("commands", waiting);
        moved.forEach((from, to) -> y.set("moved." + from, to.toString()));
        dirty = false;
        return y;
    }

    /** Before the log is read. @return what could not be read */
    public synchronized List<String> load(YamlConfiguration y) {
        List<String> bad = new ArrayList<>();
        ConfigurationSection players = y.getConfigurationSection("players");
        for (String key : players == null ? Collections.<String>emptySet() : players.getKeys(false)) {
            part(bad, "players: " + key, () -> {
                String[] f = String.valueOf(players.get(key)).split("\t", -1);
                Account a = new Account();
                a.name = f[0];
                a.lastTime = Long.parseLong(f[1]);
                a.first = f[2].equals("1");
                a.due = f[2].equals("2");
                for (String one : pairs(f[3])) {
                    a.last.put(one.substring(0, one.lastIndexOf('=')), Long.parseLong(one.substring(one.lastIndexOf('=') + 1)));
                }
                for (String one : pairs(f[4])) {
                    a.periods.put(one.substring(0, one.lastIndexOf('=')), period(one.substring(one.lastIndexOf('=') + 1)));
                }
                a.box.addAll(Part.read(f[5]));
                accounts.put(UUID.fromString(key), a);
            });
        }
        for (String line : y.getStringList("unsettled")) {
            part(bad, "unsettled: " + line, () -> {
                String[] f = line.split("\t", -1);
                Claim c = Claim.read(f);
                c.oldLast = Long.parseLong(f[f.length - 2]);
                c.oldPeriod = f[f.length - 1].isEmpty() ? null : period(f[f.length - 1]);
                unsure.put(c.id, c);
            });
        }
        for (String line : y.getStringList("doubtful")) {
            part(bad, "doubtful: " + line, () -> doubt(line.split("\t", -1)));
        }
        for (String line : y.getStringList("commands")) {
            part(bad, "commands: " + line, () -> commands.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1)));
        }
        ConfigurationSection ids = y.getConfigurationSection("moved");
        for (String key : ids == null ? Collections.<String>emptySet() : ids.getKeys(false)) {
            part(bad, "moved: " + key, () -> moved.put(UUID.fromString(key), UUID.fromString(ids.getString(key))));
        }
        return bad;
    }

    private static List<String> pairs(String text) {
        return text.isEmpty() ? Collections.emptyList() : Arrays.asList(text.split(";"));
    }

    private static long[] period(String text) {
        String[] f = text.split("/");
        return new long[] {Long.parseLong(f[0]), Long.parseLong(f[1])};
    }

    private static void part(List<String> bad, String what, Runnable read) {
        try {
            read.run();
        } catch (RuntimeException e) {
            bad.add(what);
        }
    }

    /** Pieces that wait in the box. */
    public synchronized int waiting(UUID player) {
        int n = 0;
        Account a = accounts.get(player);
        for (Part p : a == null ? Collections.<Part>emptyList() : a.box) {
            n += p.amount;
        }
        return n;
    }

    /** key=value pairs for support and tests. */
    public synchronized String describe(UUID player, long now) {
        Account a = accounts.getOrDefault(player, new Account());
        List<String> last = new ArrayList<>();
        a.last.forEach((k, t) -> last.add(k + "=" + (now - t) / 1000));
        return "open=" + open + " unsettled=" + unsure.size() + " used=" + used.size() + " box=" + a.box.size() + " boxpieces=" + waiting(player) + " first=" + a.first
                + " doubtful=" + doubtful.getOrDefault(player, Collections.emptyList()).size() + " claimed={" + String.join(",", last) + "}";
    }
}
