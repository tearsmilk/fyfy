package me.tearsmilk.eventyfy.loot;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.economy.BuiltInEconomy;
import me.tearsmilk.eventyfy.economy.Economy;
import me.tearsmilk.eventyfy.util.ItemCodec;
import me.tearsmilk.eventyfy.util.Mark;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Everything the plugin owes to players, in rewards.log. Each thing is handed over exactly once, also
 * when the server dies at the worst moment:
 * <ul>
 * <li>Items: the id of the claim is written into the data of the player, which the game saves together with
 * his inventory. A claim whose id is found there has been received.</li>
 * <li>Money: the balance is written down before the payment. After a crash the balance tells whether it was made.</li>
 * <li>A seed in use is kept here from the moment it leaves the inventory until the mountain grows.</li>
 * </ul>
 */
public final class Claims implements Listener {

    /** A seed that was used. */
    private static final class Deposit {
        String id;
        volatile UUID player;
        String item;
        String source;
        /** It has really left the inventory. */
        boolean taken;
        private Consumer<String> go;

        synchronized void tell(String key) {
            Consumer<String> g = go;
            go = null;
            if (g != null) {
                g.accept(key);
            }
        }

        String line() {
            return Journal.line("D", id, player, item, source);
        }
    }

    /** Money is being taken for an item. */
    private static final class Purchase {
        double price;
        double before;
        /** Handed over once the money is taken. */
        Claim goods;
        /** Left by a crash. */
        boolean old;

        String line() {
            return Journal.line("B", goods.id, goods.player, goods.kind, goods.data, goods.currency, goods.source, goods.since, goods.label, price, before);
        }
    }

    private final EventyFyPlugin plugin;
    private final Journal journal;
    private final File file;
    private final Mark received;
    private final Mark given;
    private final Map<String, Claim> claims = new ConcurrentHashMap<>();
    private final Map<String, Deposit> deposits = new ConcurrentHashMap<>();
    private final Map<String, Purchase> purchases = new ConcurrentHashMap<>();
    /** Only while the file is read: commands that were started and not known to have finished. */
    private final Map<String, String> running = new LinkedHashMap<>();
    private final Set<UUID> buying = ConcurrentHashMap.newKeySet();
    private final Turns turns;
    private final Logger logger;
    /** Replaced in tests. */
    Function<UUID, OfflinePlayer> players = Bukkit::getOfflinePlayer;
    Function<String, Economy> economies = currency -> plugin().economy().resolve(currency);
    /** Only for the writing thread: lines the disk did not take. */
    private final List<String> unwritten = new ArrayList<>();
    private int written;

    Claims(EventyFyPlugin plugin) {
        this(plugin, new File(plugin.getDataFolder(), "rewards.log"), new Mark(plugin, "received"), new Mark(plugin, "given"), plugin.getLogger());
    }

    Claims(EventyFyPlugin plugin, File file, Mark received, Mark given, Logger logger) {
        this.logger = logger;
        this.plugin = plugin;
        this.file = file;
        this.journal = new Journal(file);
        this.received = received;
        this.given = given;
        this.turns = new Turns(step -> plugin.sched().global(step), () -> plugin.isEnabled());
    }

    private EventyFyPlugin plugin() {
        return plugin;
    }

    static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    // ---------------------------------------------------------------- the file

    void load() {
        List<String> lines;
        try {
            lines = journal.read();
        } catch (IOException e) {
            throw new IllegalStateException("rewards.log could not be read, nothing is paid until it can be", e);
        }
        int bad = 0;
        for (String line : lines) {
            try {
                apply(Journal.fields(line));
            } catch (RuntimeException e) {
                bad++;
            }
        }
        if (bad > 0) {
            File copy = new File(file.getParentFile(), "rewards-broken-" + System.currentTimeMillis() + ".log");
            try {
                Files.copy(file.toPath(), copy.toPath());
            } catch (IOException e) {
                plugin.trouble("Copying rewards.log", e);
            }
            plugin.getLogger().severe("rewards.log: " + bad + " lines could not be read. The whole file is kept as " + copy.getName());
        }
        running.values().forEach(c -> plugin.getLogger().warning(
                "The server died while this command of a reward was being run, please check whether it worked: " + c));
        running.clear();
        for (Deposit d : new ArrayList<>(deposits.values())) {
            if (d.taken) { // the volcano never came
                deposits.remove(d.id);
                Claim back = back(d);
                claims.put(back.id, back);
            }
        }
        if (!lines.isEmpty()) {
            try {
                journal.rewrite(snapshot());
            } catch (IOException e) {
                plugin.trouble("Writing rewards.log", e);
            }
        }
    }

    private void apply(String[] f) {
        String id = f[1];
        switch (f[0]) {
            case "+":
                claims.put(id, Claim.read(f));
                break;
            case "-":
                claims.remove(id);
                deposits.remove(id);
                purchases.remove(id);
                running.remove(id);
                break;
            case "M":
                claims.get(id).before = Double.parseDouble(f[2]);
                claims.get(id).state = Claim.State.UNSURE;
                break;
            case "U":
                claims.get(id).state = Claim.State.READY;
                break;
            case "C":
                running.put(id, claims.remove(id).data);
                break;
            case "D": {
                Deposit d = new Deposit();
                d.id = id;
                d.player = UUID.fromString(f[2]);
                d.item = f[3];
                d.source = f[4];
                deposits.put(id, d);
                break;
            }
            case "T":
                deposits.get(id).taken = true;
                break;
            case "B": {
                Purchase p = new Purchase();
                p.goods = Claim.read(f);
                p.price = Double.parseDouble(f[9]);
                p.before = Double.parseDouble(f[10]);
                p.old = true;
                purchases.put(id, p);
                break;
            }
            case "P":
                rename(UUID.fromString(f[1]), UUID.fromString(f[2]));
                break;
            default:
                throw new IllegalArgumentException(f[0]);
        }
    }

    // ---------------------------------------------------------------- a player with a new id

    /**
     * What waits for him gets the new id. Money that was on its way when the server died keeps the old one: only the old
     * balance tells whether it arrived. Once {@link #settle} knows, the next join of the player brings that along too.
     *
     * @return whether something belonged to the old id
     */
    private boolean rename(UUID from, UUID to) {
        boolean found = false;
        for (Claim c : claims.values()) {
            if (c.player.equals(from) && c.state != Claim.State.UNSURE) {
                c.player = to;
                found = true;
            }
        }
        for (Deposit d : deposits.values()) {
            if (d.player.equals(from)) {
                d.player = to;
                found = true;
            }
        }
        return found;
    }

    /**
     * For the writing thread, inside of {@link #calm}. One line stands for everything: whatever was written before it
     * belongs to the new id from then on, so the file and the memory agree.
     *
     * @return whether something was moved; it is on the disk then
     */
    public boolean move(UUID from, UUID to) throws IOException {
        String line = Journal.line("P", from, to);
        boolean found = rename(from, to);
        if (found) {
            unwritten.add(line);
        }
        found |= unwritten.contains(line);
        if (!unwritten.isEmpty()) { // also what the disk did not take the last time, it may be this very line
            append();
        }
        return found;
    }

    /** Runs the work on the writing thread while no money of these two players is on its way, also none from before a crash. */
    public void calm(UUID a, UUID b, Runnable work) {
        turns.both(a, b, () -> plugin.io(() -> {
            try {
                decide(a, b);
                work.run();
            } finally {
                turns.done(a);
                turns.done(b);
            }
        }));
    }

    /** He may have joined before his things had the new id. Any thread. */
    public void moved(UUID player) {
        Player p = plugin.isEnabled() ? Bukkit.getPlayer(player) : null;
        if (p != null) {
            plugin.sched().entity(p, () -> tidy(p));
        }
    }

    private void append() throws IOException {
        journal.append(unwritten);
        written += unwritten.size();
        unwritten.clear();
    }

    /** Lines that lead to the present state. */
    private List<String> snapshot() {
        List<String> out = new ArrayList<>();
        for (Claim c : claims.values()) {
            out.add(c.line());
            if (c.state == Claim.State.UNSURE) {
                out.add(Journal.line("M", c.id, c.before));
            }
        }
        for (Deposit d : deposits.values()) {
            out.add(d.line());
            if (d.taken) {
                out.add(Journal.line("T", d.id));
            }
        }
        purchases.values().forEach(p -> out.add(p.line()));
        return out;
    }

    /** @param then told on the writing thread whether the lines are on the disk; may be null */
    private void write(List<String> lines, Runnable first, Consumer<Boolean> then) {
        plugin.io(() -> {
            if (first != null) {
                first.run();
            }
            boolean ok = true;
            try {
                unwritten.addAll(lines);
                append();
            } catch (IOException e) {
                ok = false;
                plugin.trouble("rewards.log could not be written, is the disk full?", e);
            }
            if (then != null) {
                then.accept(ok);
            }
        });
    }

    private void write(Consumer<Boolean> then, String... lines) {
        write(Arrays.asList(lines), null, then);
    }

    /**
     * Shorten the file. Only while nothing is on its way: then the state in memory is exactly the sum of all lines.
     */
    void compact() {
        plugin.io(() -> {
            if (written < 2000 || !unwritten.isEmpty() || !deposits.isEmpty() || !purchases.isEmpty()
                    || claims.values().stream().anyMatch(c -> c.state == Claim.State.BUSY)) {
                return;
            }
            // claims are added to the map only after they are on the disk, on this thread, so none can be missing here
            try {
                journal.rewrite(snapshot());
                written = 0;
            } catch (IOException e) {
                plugin.trouble("Writing rewards.log", e);
            }
        });
    }

    // ---------------------------------------------------------------- owing

    /** Write the claims down, then call back on the writing thread. A claim with a known id is ignored. */
    void add(Collection<Claim> all, Runnable then) {
        List<String> lines = new ArrayList<>();
        for (Claim c : all) {
            lines.add(c.line());
        }
        if (lines.isEmpty()) {
            return;
        }
        write(lines, null, ok -> {
            all.forEach(c -> claims.putIfAbsent(c.id, c));
            if (then != null) {
                then.run();
            }
        });
    }

    /** What the player can take now, the oldest first. */
    public List<Claim> of(UUID player) {
        List<Claim> out = new ArrayList<>();
        for (Claim c : claims.values()) {
            if (c.player.equals(player) && c.state == Claim.State.READY) {
                out.add(c);
            }
        }
        out.sort((a, b) -> a.since != b.since ? Long.compare(a.since, b.since) : a.id.compareTo(b.id));
        return out;
    }

    public int count(UUID player) {
        int n = 0;
        for (Claim c : claims.values()) {
            n += c.player.equals(player) && c.state == Claim.State.READY ? 1 : 0;
        }
        return n;
    }

    // ---------------------------------------------------------------- handing over

    /** On the thread of the player. @return how many things did not fit into the inventory */
    int collect(Player p, Collection<Claim> which) {
        if (!p.isOnline() || p.isDead()) {
            return which.size();
        }
        Set<String> marks = marks(p, received);
        List<Claim> done = new ArrayList<>();
        int full = 0;
        boolean changed = false;
        for (Claim c : which) {
            if (!c.player.equals(p.getUniqueId()) || claims.get(c.id) != c) {
                continue;
            }
            synchronized (c) {
                if (c.state != Claim.State.READY) {
                    continue;
                }
                c.state = Claim.State.BUSY;
            }
            if (c.kind == Claim.Kind.MONEY) {
                pay(p, c);
            } else if (c.kind == Claim.Kind.COMMAND) {
                run(c);
            } else if (marks.contains(c.id)) { // received just before a crash
                done.add(c);
            } else {
                ItemStack item = c.item();
                if (item == null || !fits(p, item)) {
                    if (item == null) {
                        plugin.getLogger().warning("An item in the storage of " + p.getName() + " cannot be read by this server, it stays there: " + c.data);
                    }
                    c.state = Claim.State.READY;
                    full++;
                    continue;
                }
                p.getInventory().addItem(item);
                marks.add(c.id);
                changed = true;
                done.add(c);
            }
        }
        if (changed) {
            marks(p, received, marks);
            p.saveData(); // inventory and marks go to the disk together
        }
        if (!done.isEmpty()) {
            List<String> lines = new ArrayList<>();
            done.forEach(c -> lines.add(Journal.line("-", c.id)));
            write(lines, null, ok -> {
                done.forEach(c -> claims.remove(c.id));
                if (ok) {
                    unmark(p, received, ids(done));
                }
            });
        }
        return full;
    }

    /** For the menu. @return how many things did not fit */
    public int take(Player p, Collection<Claim> which) {
        return collect(p, which);
    }

    private static Set<String> ids(List<Claim> list) {
        Set<String> out = new LinkedHashSet<>();
        list.forEach(c -> out.add(c.id));
        return out;
    }

    static boolean fits(Player p, ItemStack item) {
        int left = item.getAmount();
        for (ItemStack in : p.getInventory().getStorageContents()) {
            if (in == null || in.getType() == Material.AIR) {
                left -= item.getMaxStackSize();
            } else if (in.isSimilar(item)) {
                left -= Math.max(0, in.getMaxStackSize() - in.getAmount());
            }
        }
        return left <= 0;
    }

    private void pay(Player p, Claim c) {
        UUID id = p.getUniqueId();
        turns.take(id, () -> {
            if (!c.player.equals(id)) { // he has a new id since the click and takes it with that one
                c.state = Claim.State.READY;
                turns.done(id);
                return;
            }
            Economy e = plugin.economy().resolve(c.currency);
            if (e == null) {
                c.state = Claim.State.READY;
                turns.done(id);
                plugin.messages().send(p, "rewards.no-economy", "currency", c.currency);
                return;
            }
            c.before = e.balance(p);
            write(ok -> {
                if (!ok || !plugin.isEnabled()) {
                    c.state = Claim.State.READY;
                    write(null, Journal.line("U", c.id)); // the line above may still reach the disk later
                    turns.done(id);
                    return;
                }
                plugin.sched().global(() -> {
                    if (e.deposit(p, c.amount())) {
                        finishMoney(e, Collections.singletonList(Journal.line("-", c.id)), () -> {
                            claims.remove(c.id);
                            turns.done(id);
                        });
                    } else {
                        c.state = Claim.State.READY;
                        write(ok2 -> turns.done(id), Journal.line("U", c.id));
                        plugin.messages().send(p, "rewards.no-economy", "currency", e.id());
                    }
                });
            }, Journal.line("M", c.id, c.before));
        });
    }

    /** The own economy saves once a minute; here it has to be on the disk before the claim is crossed out. */
    private void finishMoney(Economy e, List<String> lines, Runnable then) {
        write(lines, e == plugin.economy().builtIn() ? plugin.economy().builtIn()::save : null, ok -> then.run());
    }

    private void run(Claim c) {
        write(ok -> {
            if (!ok || !plugin.isEnabled()) {
                c.state = Claim.State.READY;
                write(null, Journal.line("-", c.id), c.line());
                return;
            }
            plugin.sched().global(() -> {
                claims.remove(c.id);
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.data);
                } catch (RuntimeException e) {
                    plugin.trouble("Command of a reward: " + c.data, e);
                }
                Player p = Bukkit.getPlayer(c.player);
                if (p == null) {
                    write(null, Journal.line("-", c.id));
                    return;
                }
                // what the command gave has to be on the disk before the claim is crossed out
                plugin.sched().with(p, () -> {
                    p.saveData();
                    write(null, Journal.line("-", c.id));
                });
            });
        }, Journal.line("C", c.id));
    }

    // ---------------------------------------------------------------- buying

    /**
     * Take the money and hand the item over. One purchase per player at a time.
     *
     * @param done told on the thread of the player: null when it worked, "busy" while an earlier one is not finished, otherwise a key under "shop."
     */
    public void buy(Player p, ItemStack item, double price, Economy e, String source, Consumer<String> done) {
        if (!buying.add(p.getUniqueId())) {
            done.accept("busy");
            return;
        }
        Purchase buy = new Purchase();
        buy.price = price;
        buy.goods = new Claim(newId(), p.getUniqueId(), Claim.Kind.ITEM, ItemCodec.write(item), e.id(), source, System.currentTimeMillis(), "");
        Consumer<String> end = problem -> {
            buying.remove(p.getUniqueId());
            turns.done(p.getUniqueId());
            if (plugin.isEnabled()) {
                plugin.sched().entity(p, () -> done.accept(problem));
            }
        };
        turns.take(p.getUniqueId(), () -> {
            buy.before = e.balance(p);
            if (buy.before < price || !p.isOnline()) { // he may have left for a new id, and his money with him
                end.accept("no-money");
                return;
            }
            purchases.put(buy.goods.id, buy);
            write(ok -> {
                if (!ok || !plugin.isEnabled()) {
                    purchases.remove(buy.goods.id);
                    write(null, Journal.line("-", buy.goods.id));
                    buying.remove(p.getUniqueId());
                    turns.done(p.getUniqueId());
                    return;
                }
                plugin.sched().global(() -> {
                    if (!e.withdraw(p, price)) {
                        purchases.remove(buy.goods.id);
                        write(ok2 -> end.accept("no-money"), Journal.line("-", buy.goods.id));
                        return;
                    }
                    finishMoney(e, Arrays.asList(Journal.line("-", buy.goods.id), buy.goods.line()), () -> {
                        claims.put(buy.goods.id, buy.goods);
                        purchases.remove(buy.goods.id);
                        end.accept(null);
                        if (plugin.isEnabled()) {
                            plugin.sched().entity(p, () -> {
                                if (collect(p, Collections.singletonList(buy.goods)) > 0) {
                                    plugin.messages().send(p, "rewards.stored", "count", String.valueOf(count(p.getUniqueId())));
                                }
                            });
                        }
                    });
                });
            }, buy.line());
        });
    }

    /** Money that was on its way when the server died. Global thread, repeated until every economy has answered. */
    void settle() {
        List<String> lines = settle(id -> true, false);
        if (!lines.isEmpty()) {
            write(lines, null, null);
        }
    }

    /**
     * On the writing thread, before the own money of these two changes in any other way than by a payment: afterwards the
     * balance would tell nothing. The next {@link #move} writes it down first.
     */
    void decide(UUID a, UUID b) {
        unwritten.addAll(settle(id -> id.equals(a) || id.equals(b), true));
    }

    /** One at a time, so that nothing is decided twice. @return the lines that say what was found out */
    private synchronized List<String> settle(Predicate<UUID> whose, boolean own) {
        List<String> lines = new ArrayList<>();
        for (Claim c : claims.values()) {
            Economy e = c.state == Claim.State.UNSURE && whose.test(c.player) ? economies.apply(c.currency) : null;
            if (e != null && (!own || e instanceof BuiltInEconomy)) {
                boolean paid = e.balance(players.apply(c.player)) >= c.before + rounded(e, c.amount()) - 0.005;
                logger.info("Reward of " + c.data + " (" + e.id() + ") for " + c.player + " was being paid when the server died: "
                        + (paid ? "it had arrived" : "it had not arrived and can be taken again"));
                if (paid) {
                    claims.remove(c.id);
                    lines.add(Journal.line("-", c.id));
                } else {
                    c.state = Claim.State.READY;
                    lines.add(Journal.line("U", c.id));
                }
            }
        }
        for (Purchase b : purchases.values()) {
            Economy e = b.old && whose.test(b.goods.player) ? economies.apply(b.goods.currency) : null;
            if (e != null && (!own || e instanceof BuiltInEconomy)) {
                boolean taken = b.price > 0 && e.balance(players.apply(b.goods.player)) <= b.before - b.price + 0.005;
                logger.info("A purchase of " + b.goods.player + " was going on when the server died: "
                        + (taken ? "it was paid, the item waits in /event rewards" : "no money had been taken"));
                purchases.remove(b.goods.id);
                lines.add(Journal.line("-", b.goods.id));
                if (taken) {
                    claims.put(b.goods.id, b.goods);
                    lines.add(b.goods.line());
                }
            }
        }
        return lines;
    }

    private static double rounded(Economy e, double amount) {
        return e.whole() ? Math.floor(amount) : amount;
    }

    // ---------------------------------------------------------------- seeds in use

    /**
     * Take one item out of the main hand and keep it until {@link #used} or {@link #back}. On the thread of the player.
     *
     * @param go the key of the item that is ours now, or null when nothing was taken
     */
    void deposit(Player p, String source, Consumer<String> go) {
        ItemStack one = p.getInventory().getItemInMainHand().clone();
        one.setAmount(1);
        Deposit d = new Deposit();
        d.id = newId();
        d.player = p.getUniqueId();
        d.item = ItemCodec.write(one);
        d.source = source;
        d.go = go;
        deposits.put(d.id, d);
        write(ok -> {
            if (!ok || !plugin.isEnabled() || !p.isOnline()) {
                d.tell(null); // what is written down is settled when the player joins
                return;
            }
            plugin.sched().entity(p, () -> {
                if (!p.isOnline() || deposits.get(d.id) != d) {
                    d.tell(null);
                    return;
                }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (p.isDead() || !hand.isSimilar(one)) {
                    deposits.remove(d.id);
                    write(null, Journal.line("-", d.id));
                    d.tell(null);
                    return;
                }
                hand.setAmount(hand.getAmount() - 1);
                p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
                Set<String> marks = marks(p, given);
                marks.add(d.id);
                marks(p, given, marks);
                p.saveData();
                d.taken = true;
                write(null, Journal.line("T", d.id));
                d.tell(d.id);
            });
        }, d.line());
    }

    /** The mountain grows: the seed is gone for good. Any thread. */
    void used(String id) {
        Deposit d = deposits.get(id);
        if (d != null) {
            write(ok -> {
                deposits.remove(id);
                if (ok) {
                    unmark(d.player, id);
                }
            }, Journal.line("-", id));
        }
    }

    private static Claim back(Deposit d) {
        return new Claim("c" + d.id, d.player, Claim.Kind.ITEM, d.item, "", d.source, System.currentTimeMillis(), "");
    }

    /** There will be no volcano: the seed goes back, into the hands of its owner if he is here. Any thread. */
    void back(String id, Runnable told) {
        Deposit d = deposits.get(id);
        if (d == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        Claim[] made = new Claim[1];
        write(lines, () -> { // his id may have changed until now
            if (deposits.get(id) == d) {
                made[0] = back(d);
                lines.add(Journal.line("-", id));
                lines.add(made[0].line());
            }
        }, ok -> {
            Claim c = made[0];
            if (c == null) {
                return; // it is back already
            }
            deposits.remove(id);
            claims.put(c.id, c);
            if (ok) {
                unmark(d.player, id);
            }
            Player p = plugin.isEnabled() ? Bukkit.getPlayer(d.player) : null;
            if (p != null) {
                plugin.sched().entity(p, () -> {
                    told.run();
                    if (collect(p, Collections.singletonList(c)) > 0) {
                        plugin.messages().send(p, "rewards.stored", "count", String.valueOf(count(p.getUniqueId())));
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- marks in the data of a player

    private Set<String> marks(Player p, Mark key) {
        String s = key.get(p.getPersistentDataContainer(), PersistentDataType.STRING);
        return s == null || s.isEmpty() ? new LinkedHashSet<>() : new LinkedHashSet<>(Arrays.asList(s.split(",")));
    }

    private void marks(Player p, Mark key, Set<String> ids) {
        PersistentDataContainer data = p.getPersistentDataContainer();
        if (ids.isEmpty()) {
            key.remove(data);
        } else {
            key.set(data, PersistentDataType.STRING, String.join(",", ids));
        }
    }

    private void unmark(Player p, Mark key, Collection<String> ids) {
        if (plugin.isEnabled()) {
            plugin.sched().entity(p, () -> {
                Set<String> marks = marks(p, key);
                if (marks.removeAll(ids)) {
                    marks(p, key, marks);
                }
            });
        }
    }

    private void unmark(UUID player, String id) {
        Player p = plugin.isEnabled() ? Bukkit.getPlayer(player) : null;
        if (p != null) {
            unmark(p, given, Collections.singleton(id));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        welcome(event.getPlayer());
    }

    /** Compare the marks with the file, on the thread of the player. */
    void welcome(Player p) {
        tidy(p);
        plugin.sched().entityLater(p, () -> {
            int n = count(p.getUniqueId());
            if (n > 0) {
                plugin.messages().send(p, "rewards.waiting", "count", String.valueOf(n));
            }
        }, 60);
    }

    private void tidy(Player p) {
        Set<String> gave = marks(p, given);
        for (Deposit d : new ArrayList<>(deposits.values())) {
            if (d.player.equals(p.getUniqueId()) && !d.taken) {
                d.tell(null);
                if (gave.contains(d.id)) {
                    back(d.id, () -> { });
                } else {
                    deposits.remove(d.id);
                    write(null, Journal.line("-", d.id));
                }
            }
        }
        if (gave.removeIf(id -> !deposits.containsKey(id))) {
            marks(p, given, gave);
        }
        Set<String> got = marks(p, received);
        List<Claim> old = new ArrayList<>();
        boolean cleaned = got.removeIf(id -> {
            Claim c = claims.get(id);
            if (c != null) {
                old.add(c);
            }
            return c == null;
        });
        if (cleaned) {
            marks(p, received, got);
        }
        collect(p, old);
    }

    Map<String, Integer> sizes() {
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("claims", claims.size());
        out.put("deposits", deposits.size());
        out.put("purchases", purchases.size());
        return out;
    }
}
