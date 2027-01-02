package me.tearsmilk.systematic.trade;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.exchange.TradeBook;
import me.tearsmilk.systematic.exchange.Trades;
import me.tearsmilk.systematic.money.Bank;
import me.tearsmilk.systematic.pebble.Pebble;
import me.tearsmilk.systematic.util.Login;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Trades between two players: who trades with whom, what goes into the window and out of it, and the end. Every change is
 * in the journal first, then in the inventory, then the player is saved, see {@link TradeBook}. Main thread.
 */
public final class TradeService {

    /** Saved in the same file as his inventory: which change was the last one it has. */
    private static final NamespacedKey NUMBER = new NamespacedKey("systematic", "trade-change");
    private final SystematicPlugin plugin;
    private final TradeBook book;
    private final Trades money;
    private final TradeWindow window;
    private final Map<UUID, Session> sessions = new HashMap<>();
    /** Things are read once, not every time a window is drawn. */
    private final Map<String, ItemStack> read = new HashMap<>();

    public TradeService(SystematicPlugin plugin, TradeBook book, Trades money) {
        this.plugin = plugin;
        this.book = book;
        this.money = money;
        this.window = new TradeWindow(plugin, this);
    }

    /** The server has died in these: everybody gets his own back. */
    public void start() {
        List<Long> open = book.open();
        if (!open.isEmpty()) {
            plugin.getLogger().info(open.size() + " trades were open when the server died. Everybody gets back what he has put into them");
            open.forEach(this::end);
        }
    }

    /** The plugin goes off while they are still here. */
    public void close() {
        for (Session s : List.copyOf(sessions.values())) {
            cancel(s, "trade.stopped");
        }
    }

    ConfigurationSection settings() {
        return plugin.tradeSettings();
    }

    public boolean enabled() {
        return settings().getBoolean("enabled", true) && plugin.isEnabled();
    }

    TradeBook book() {
        return book;
    }

    public Session session(Player p) {
        return sessions.get(p.getUniqueId());
    }

    double tax() {
        return Math.max(0, Math.min(100, settings().getDouble("tax", 0)));
    }

    /** 10 and not 10.0. */
    static String percent(double tax) {
        return tax == Math.rint(tax) ? String.valueOf((long) tax) : String.valueOf(tax);
    }

    private void say(Player p, String path, String... values) {
        plugin.messages().send(p, path, values);
    }

    private void broken(IOException e) {
        plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
    }

    // ---------------------------------------------------------------- who may

    /** Null when they can trade now, otherwise the text that says why not. */
    public String why(Player p, Player with) {
        if (!enabled()) {
            return "trade.off";
        }
        if (p.isDead() || with.isDead() || !Login.passed(p) || !Login.passed(with)) {
            return "trade.not-now";
        }
        for (Player one : new Player[] {p, with}) {
            if (one.getGameMode() == GameMode.SPECTATOR || one.getGameMode() == GameMode.CREATIVE && !one.hasPermission("systematic.admin")) {
                return "trade.creative";
            }
        }
        return near(p.getLocation(), with.getLocation()) ? null : "trade.far";
    }

    private boolean near(Location a, Location b) {
        double most = settings().getDouble("distance", 16);
        return most <= 0 || a.getWorld().equals(b.getWorld()) && a.distanceSquared(b) <= most * most;
    }

    /** Both have agreed. */
    public void open(Player a, Player b) {
        String why = session(a) != null || session(b) != null ? "trade.busy" : why(a, b);
        if (why != null) {
            say(a, why, "player", b.getName(), "count", String.valueOf(settings().getInt("distance", 16)));
            say(b, why, "player", a.getName(), "count", String.valueOf(settings().getInt("distance", 16)));
            return;
        }
        try {
            long id = book.start(a.getUniqueId(), a.getName(), b.getUniqueId(), b.getName());
            Session s = new Session(id, a, b, new Deal(Math.max(0, Math.round(settings().getDouble("countdown", 5) * 1000))), window);
            sessions.put(a.getUniqueId(), s);
            sessions.put(b.getUniqueId(), s);
            window.open(s);
        } catch (IOException e) {
            broken(e);
            say(a, "trade.failed");
            say(b, "trade.failed");
        }
    }

    // ---------------------------------------------------------------- things

    private static String write(ItemStack item) {
        return Base64.getEncoder().encodeToString(item.asQuantity(1).serializeAsBytes());
    }

    ItemStack read(TradeBook.Entry e) {
        ItemStack one = read.computeIfAbsent(e.item(), k -> ItemStack.deserializeBytes(Base64.getDecoder().decode(k)));
        return plugin.pebbles().fresh(one.asQuantity(e.n()));
    }

    private long number(Player p) {
        return p.getPersistentDataContainer().getOrDefault(NUMBER, PersistentDataType.LONG, 0L);
    }

    private void number(Player p, long number) {
        p.getPersistentDataContainer().set(NUMBER, PersistentDataType.LONG, number);
    }

    /** Whether the owner does not want this to be traded: a material, or "data:PLUGIN:KEY" for things another plugin has marked. */
    private boolean refused(ItemStack item) {
        for (String one : settings().getStringList("untradeable")) {
            String rule = one.trim();
            if (rule.regionMatches(true, 0, "data:", 0, 5) ? item.getPersistentDataContainer().getKeys().stream().anyMatch(k -> k.toString().equalsIgnoreCase(rule.substring(5)))
                    : item.getType().name().equalsIgnoreCase(rule)) {
                return true;
            }
        }
        return false;
    }

    /** @param seen what he has clicked on; when something else is there now nothing happens */
    void put(Session s, Player p, int slot, ItemStack seen, boolean one) {
        ItemStack item = p.getInventory().getItem(slot);
        if (item == null || item.isEmpty() || !item.equals(seen)) {
            return;
        }
        if (refused(item)) {
            say(p, "trade.untradeable");
            plugin.sound(p, "refused");
            return;
        }
        int side = s.side(p);
        List<TradeBook.Entry> offer = book.offer(s.id, p.getUniqueId());
        String text = write(item);
        int n = one ? 1 : item.getAmount();
        int most = item.getMaxStackSize();
        TradeBook.Entry into = offer.stream().filter(e -> e.item().equals(text) && e.n() + n <= most).findFirst().orElse(null);
        if (into == null && offer.size() >= TradeWindow.PLACES) {
            say(p, "trade.full");
            return;
        }
        try {
            p.saveData(); // his file has it for sure: after a crash it can be taken there
            long number = book.put(s.id, p.getUniqueId(), text, n, into == null ? 0 : into.id(), number(p));
            p.getInventory().setItem(slot, item.getAmount() == n ? null : item.asQuantity(item.getAmount() - n));
            number(p, number);
            p.saveData();
            changed(s, side);
        } catch (IOException e) {
            broken(e);
            say(p, "trade.failed");
        }
    }

    void get(Session s, Player p, long entry, boolean one) {
        TradeBook.Entry e = book.offer(s.id, p.getUniqueId()).stream().filter(x -> x.id() == entry).findFirst().orElse(null);
        if (e == null) {
            return;
        }
        int n = one ? 1 : e.n();
        ItemStack item = read(e).asQuantity(n);
        if (room(p, item) < n) {
            say(p, "trade.no-room");
            return;
        }
        try {
            long number = book.get(s.id, p.getUniqueId(), entry, n, number(p));
            if (number == 0) {
                return;
            }
            p.getInventory().addItem(item);
            number(p, number);
            p.saveData();
            changed(s, s.side(p));
        } catch (IOException x) {
            broken(x);
            say(p, "trade.failed");
        }
    }

    private static int room(Player p, ItemStack item) {
        int n = 0;
        for (ItemStack there : p.getInventory().getStorageContents()) {
            n += there == null || there.isEmpty() ? item.getMaxStackSize() : there.isSimilar(item) ? Math.max(0, item.getMaxStackSize() - there.getAmount()) : 0;
        }
        return n;
    }

    private static boolean tag(ItemStack item) {
        return me.tearsmilk.systematic.api.Systematic.titles().isTitleTag(item);
    }

    /** Free slots of his 36. */
    private static int free(Player p) {
        int n = 0;
        for (ItemStack there : p.getInventory().getStorageContents()) {
            n += there == null || there.isEmpty() ? 1 : 0;
        }
        return n;
    }

    /** Title tags among these. */
    private int tags(List<TradeBook.Entry> all) {
        int n = 0;
        for (TradeBook.Entry e : all) {
            n += tag(read(e)) ? e.n() : 0;
        }
        return n;
    }

    /**
     * What waits for him goes into his inventory, and what does not fit lies at his feet. A title tag never lies on the
     * ground: while he has no free slot for each of them, all of it waits in the box, and he is told.
     */
    private void give(Player p) {
        List<TradeBook.Entry> all = book.box(p.getUniqueId());
        if (all.isEmpty()) {
            return;
        }
        int tags = tags(all);
        if (tags > free(p)) {
            long now = System.currentTimeMillis();
            if (now - toldRoom.getOrDefault(p.getUniqueId(), 0L) > 10_000) {
                toldRoom.put(p.getUniqueId(), now);
                say(p, "trade.tag-wait", "count", String.valueOf(tags));
            }
            return;
        }
        try {
            long number = book.give(p.getUniqueId(), number(p));
            int left = 0;
            for (TradeBook.Entry e : all) {
                for (ItemStack rest : p.getInventory().addItem(read(e)).values()) {
                    left += rest.getAmount();
                    p.getWorld().dropItem(p.getLocation(), rest);
                }
            }
            number(p, number);
            p.saveData();
            if (left > 0) {
                say(p, "trade.dropped", "count", String.valueOf(left));
            }
        } catch (IOException e) {
            broken(e);
        }
    }

    // ---------------------------------------------------------------- coins and being ready

    void coins(Session s, Player p, long sum) {
        Bank bank = plugin.bank("");
        double has = bank == null ? Double.NaN : bank.balance(p.getUniqueId());
        if (Double.isNaN(has)) {
            say(p, "trade.no-money");
            return;
        }
        long most = (long) Math.floor(Math.min(Math.max(0, has), settings().getDouble("max-coins", 1e12)));
        if (sum > most) {
            say(p, "trade.poor", "balance", plugin.money(most));
        }
        int side = s.side(p);
        if (s.deal.coins(side, Math.min(sum, most))) {
            changed(s, side);
        }
    }

    /** One of them has changed his offer: both have to look again. */
    private void changed(Session s, int side) {
        if (s.deal.change(side, System.currentTimeMillis())) {
            for (Player p : s.players) {
                say(p, "trade.changed");
                plugin.sound(p, "refused");
            }
        }
        window.draw(s);
    }

    void ready(Session s, Player p) {
        if (s.deal.click(s.side(p), System.currentTimeMillis()) == Deal.Click.TOO_SOON) {
            say(p, "trade.look");
        }
        window.draw(s);
    }

    // ---------------------------------------------------------------- the end

    /** Four times a second. */
    public void tick() {
        long now = System.currentTimeMillis();
        for (Session s : new ArrayList<>(sessions.values())) {
            if (sessions.get(s.players[0].getUniqueId()) != s) {
                continue; // it was in the list twice
            }
            String why = !s.players[0].isOnline() || !s.players[1].isOnline() ? "trade.cancelled" : why(s.players[0], s.players[1]);
            for (int side = 0; why == null && side < 2; side++) {
                if (s.typing[side] != 0 && now > s.typing[side]) {
                    window.back(s, side);
                }
            }
            if (why != null) {
                cancel(s, why);
            } else if (s.deal.due(now)) {
                finish(s);
            } else if (s.shown != s.deal.seconds(now) || s.changed != (s.deal.justChanged(0, now) || s.deal.justChanged(1, now))) {
                window.draw(s);
            }
        }
    }

    /** Every second: what waits for somebody, and what could not be written. */
    public void second() {
        for (long id : book.open()) {
            if (sessions.values().stream().noneMatch(s -> s.id == id)) {
                end(id);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (session(p) == null && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && Login.passed(p)) {
                give(p);
            }
        }
        if (sessions.isEmpty()) {
            read.clear();
        }
    }

    private void end(long id) {
        try {
            book.end(id);
        } catch (IOException e) {
            broken(e);
        }
    }

    private void leave(Session s) {
        for (Player p : s.players) {
            sessions.remove(p.getUniqueId(), s);
        }
        for (int i = 0; i < 2; i++) {
            if (s.players[i].getOpenInventory().getTopInventory().equals(s.windows[i])) {
                s.players[i].closeInventory();
            }
        }
    }

    /** /trade cancel. @return whether he was trading */
    public boolean stop(Player p) {
        Session s = session(p);
        if (s != null) {
            cancel(s, "trade.cancelled");
        }
        return s != null;
    }

    /** Everybody gets his own back at once. Who is dead gets it with his death, see {@link #death}. */
    void cancel(Session s, String why) {
        if (sessions.get(s.players[0].getUniqueId()) != s) {
            return;
        }
        end(s.id);
        leave(s);
        for (int i = 0; i < 2; i++) {
            Player p = s.players[i];
            if (!p.isDead()) {
                give(p);
            }
            say(p, why, "player", s.players[1 - i].getName(), "count", String.valueOf(settings().getInt("distance", 16)));
        }
        money.payAll();
    }

    private final Map<UUID, Long> toldRoom = new java.util.concurrent.ConcurrentHashMap<>();

    /** Only the difference of the coins moves. It is taken first; if that does not work, nothing has happened. */
    private void finish(Session s) {
        for (int i = 0; i < 2; i++) { // a title tag must find a free slot: it is never dropped
            int tags = tags(book.offer(s.id, s.players[1 - i].getUniqueId()));
            if (tags > free(s.players[i])) {
                s.deal.change(1 - i, System.currentTimeMillis());
                say(s.players[i], "trade.tag-room", "count", String.valueOf(tags));
                say(s.players[1 - i], "trade.tag-room-other", "player", s.players[i].getName(), "count", String.valueOf(tags));
                window.draw(s);
                return;
            }
        }
        double tax = tax();
        long[] net = {s.deal.net(0, tax), s.deal.net(1, tax)};
        for (int i = 0; i < 2; i++) {
            if (net[i] < 0 && !money.take(s.id, s.players[i].getUniqueId(), -net[i] * 100)) {
                say(s.players[i], "trade.poor-now");
                cancel(s, "trade.no-coins");
                return;
            }
        }
        List<List<TradeBook.Entry>> gave = List.of(book.offer(s.id, s.players[0].getUniqueId()), book.offer(s.id, s.players[1].getUniqueId()));
        try {
            book.swap(s.id, Math.max(0, net[0]) * 100, Math.max(0, net[1]) * 100);
        } catch (IOException e) {
            broken(e);
            cancel(s, "trade.failed");
            return;
        }
        leave(s);
        for (int i = 0; i < 2; i++) { // a title tag belongs to the one who got it
            for (TradeBook.Entry e : gave.get(1 - i)) {
                ItemStack item = read(e);
                if (tag(item)) {
                    me.tearsmilk.systematic.api.Systematic.titles().transfer(item, s.players[i].getUniqueId(), s.players[i].getName(), "/trade with " + s.players[1 - i].getName());
                }
            }
        }
        for (int i = 0; i < 2; i++) {
            Player p = s.players[i];
            give(p);
            say(p, "trade.done", "player", s.players[1 - i].getName());
            list(p, "trade.gave", gave.get(i), s.deal.coins(i));
            list(p, "trade.got", gave.get(1 - i), Deal.after(s.deal.coins(1 - i), tax));
            plugin.sound(p, "done");
        }
        money.payAll();
        String line = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS) + "  " + s.players[0].getName() + " gave: " + plain(gave.get(0), s.deal.coins(0)) + "  |  " + s.players[1].getName() + " gave: "
                + plain(gave.get(1), s.deal.coins(1)) + (tax > 0 ? "  |  tax " + percent(tax) + "%" : "");
        plugin.write(() -> {
            File file = new File(plugin.getDataFolder(), "logs/trades.txt");
            Files.createDirectories(file.getParentFile().toPath());
            Files.writeString(file.toPath(), line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        });
    }

    private String plain(List<TradeBook.Entry> all, long coins) {
        String things = all.stream().map(e -> {
            ItemStack item = read(e);
            String name = item.getItemMeta().hasDisplayName() ? " \"" + PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().displayName()) + "\"" : "";
            return e.n() + " " + item.getType().getKey().getKey() + name;
        }).collect(Collectors.joining(", "));
        return (things.isEmpty() ? "nothing" : things) + (coins > 0 ? ", " + coins + " coins" : "");
    }

    /** With the names as his game shows them; the mouse on one shows the thing itself. */
    private void list(Player p, String path, List<TradeBook.Entry> all, long coins) {
        String text = plugin.messages().raw(path, "");
        if (text.isEmpty()) {
            return;
        }
        List<Component> parts = new ArrayList<>();
        for (TradeBook.Entry e : all) {
            ItemStack item = read(e);
            parts.add(Pebble.component(plugin.messages().raw("trade.thing", "{count} x ").replace("{count}", String.valueOf(e.n()))).append(item.effectiveName()).hoverEvent(item.asHoverEvent()));
        }
        if (coins > 0) {
            parts.add(Pebble.component(plugin.messages().raw("trade.coins", "{price}").replace("{price}", plugin.money(coins))));
        }
        if (parts.isEmpty()) {
            parts.add(Pebble.component(plugin.messages().raw("trade.nothing", "-")));
        }
        Component line = Pebble.component(text);
        for (int i = 0; i < parts.size(); i++) {
            line = line.append(i == 0 ? parts.get(i) : Component.text(", ").append(parts.get(i)));
        }
        p.sendMessage(line);
    }

    // ---------------------------------------------------------------- coming, going, dying

    /** His inventory may be older than the journal when the server has died. Before anything else changes it. */
    void join(Player p) {
        UUID id = p.getUniqueId();
        for (TradeBook.Op o : book.open(id, number(p))) {
            if (o.put()) { // still in his file, but he has put it away
                for (TradeBook.Entry e : o.things()) {
                    int missing = p.getInventory().removeItem(read(e)).values().stream().mapToInt(ItemStack::getAmount).sum();
                    if (missing > 0) {
                        plugin.getLogger().warning(p.getName() + " has put " + e.n() + " " + read(e).getType() + " into a trade before the server died, but " + missing + " of them are not in his saved inventory");
                    }
                }
                number(p, o.seq());
                p.saveData();
            } else {
                try {
                    book.undo(id, o);
                } catch (IOException e) {
                    broken(e);
                    return;
                }
            }
        }
    }

    /** @return what was in the window or waits for him: it falls with the rest of his things */
    List<ItemStack> death(Player p, boolean keeps) {
        Session s = session(p);
        if (s != null) {
            cancel(s, "trade.cancelled");
        }
        List<TradeBook.Entry> all = keeps ? List.of() : book.box(p.getUniqueId());
        if (all.isEmpty() || tags(all) > 0) { // with a title tag in it all of it waits until he lives again: a tag never falls
            return List.of();
        }
        try {
            number(p, book.give(p.getUniqueId(), number(p)));
        } catch (IOException e) {
            broken(e); // he gets it when he lives again
            return List.of();
        }
        return all.stream().map(this::read).toList();
    }

    /** Two players and their windows. */
    public static final class Session {
        final long id;
        final Player[] players;
        final Deal deal;
        final Inventory[] windows = new Inventory[2];
        /** The entries at the places of the own half, as they were drawn. */
        final long[][] places = new long[2][TradeWindow.PLACES];
        /** Until when he types a sum in the chat, 0 = he does not. */
        final long[] typing = new long[2];
        int shown;
        boolean changed;

        Session(long id, Player a, Player b, Deal deal, TradeWindow window) {
            this.window = window;
            this.id = id;
            this.players = new Player[] {a, b};
            this.deal = deal;
        }

        private final TradeWindow window;

        int side(Player p) {
            return players[0].equals(p) ? 0 : 1;
        }

        TradeWindow window() {
            return window;
        }

        Player other(Player p) {
            return players[1 - side(p)];
        }
    }
}
