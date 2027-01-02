package me.tearsmilk.buyerfy.trade;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.hook.Pebbles;
import me.tearsmilk.buyerfy.till.Files;
import me.tearsmilk.buyerfy.till.Goods;
import me.tearsmilk.buyerfy.till.SaleBook;
import me.tearsmilk.buyerfy.till.Till;
import me.tearsmilk.buyerfy.util.Messages;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Trade: ordinary goods (refreshed every few hours) and special goods (more seldom), own goods and prices for every
 * player, slots that open with trade stages, and refreshes paid with gizmos (Systematic) or amethysts (StartyFy). Files:
 * trade.yml, trade_LANGUAGE.yml, trade.log, trade-special.log and trade-refresh.log.
 */
public final class Trade {

    private final BuyerFyPlugin plugin;
    private final Files files;
    private final Till ordinary;
    private final Till special;
    private final TradeBook refreshes;
    private final TradeMenu menu;
    private volatile TradeRules rules;

    private Trade(BuyerFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        earliest(plugin);
        this.files = new Files(plugin, "trade");
        this.ordinary = new Till(plugin, "trade.log", "last-trade");
        this.special = new Till(plugin, "trade-special.log", "last-trade-special");
        this.refreshes = new TradeBook(new File(plugin.getDataFolder(), "trade-refresh.log"), t -> plugin.getLogger().warning(t));
        this.menu = new TradeMenu(plugin, this);
    }

    /**
     * Texts saved by the very first jar with the trade page are also version 1, but differ from the version-1 originals
     * the upgrade compares with: they are first brought to those, the changes of the owner kept, so that the upgrade
     * does not take the old default lines for his own.
     */
    static void earliest(BuyerFyPlugin plugin) {
        for (String name : new String[] {"trade_ru_ru.yml", "trade_en_en.yml"}) {
            File file = new File(plugin.getDataFolder(), name);
            try {
                String own = file.exists() ? new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8) : null;
                String next = own == null ? null : earliest(own, resource(plugin, "old/trade/0/" + name), resource(plugin, "old/trade/1/" + name));
                next = own == null ? null : withoutAbout(next == null ? own : next, resource(plugin, name));
                if (next != null && !next.equals(own)) {
                    me.tearsmilk.buyerfy.util.SafeFile.write(file, next);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not bring " + name + " up to date: " + e);
            }
        }
    }

    /** The line about more volume had the worth in coins behind it once, "(≈ 10 000)", and was too long. Only where it is untouched. */
    static String withoutAbout(String own, String now) {
        String out = own;
        for (String line : now == null ? new String[0] : now.split("\r?\n")) {
            if (line.contains("+{extra}") && line.endsWith("\"")) {
                out = out.replace(line.substring(0, line.length() - 1) + " {#soft}(≈ {coins})\"", line);
            }
        }
        return out;
    }

    /** Null when the text is not from the earliest jar (it has none of the lines only that jar had). */
    static String earliest(String own, String first, String second) throws Exception {
        if (first == null || second == null || java.util.regex.Pattern.compile("(?m)^texts-version:\\s*([2-9]|\\d{2,})").matcher(own).find()) {
            return null;
        }
        boolean found = false;
        java.util.Set<String> later = new java.util.HashSet<>(java.util.Arrays.asList(second.split("\n")));
        for (String line : first.replace("\r\n", "\n").split("\n")) {
            if (!line.trim().isEmpty() && !later.contains(line) && own.replace("\r\n", "\n").contains(line + "\n")) {
                found = true;
            }
        }
        return found ? me.tearsmilk.buyerfy.util.Upgrade.merge(own, first, second, false, new ArrayList<String>()) : null;
    }

    private static String resource(BuyerFyPlugin plugin, String name) throws IOException {
        try (java.io.InputStream in = plugin.getResource(name)) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n >= 0; n = in.read(part)) {
                out.write(part, 0, n);
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** In onEnable, after the settings, the economy and the stages. */
    public static Trade start(BuyerFyPlugin plugin) {
        Trade t;
        try {
            t = new Trade(plugin);
        } catch (IOException e) {
            throw new IllegalStateException("trade-refresh.log cannot be read: " + e.getMessage(), e);
        }
        t.reload();
        t.settle();
        t.tick();
        t.ordinary.start();
        t.special.start();
        plugin.sched().globalTimer(t::tick, 20L);
        return t;
    }

    public void close() {
        ordinary.close();
        special.close();
        refreshes.close();
    }

    public void reload() {
        if (files.reload() || rules == null) {
            List<TradeRules.Pooled> items = new ArrayList<>();
            for (me.tearsmilk.buyerfy.core.Goods g : plugin.catalog().goods) {
                if (g.match == me.tearsmilk.buyerfy.core.Goods.Match.PLAIN && g.currency.isEmpty()) {
                    List<String> cats = new ArrayList<>();
                    cats.add(g.category.toLowerCase(Locale.ROOT));
                    items.add(new TradeRules.Pooled(g.item.toUpperCase(Locale.ROOT), g.min, g.max, -1, cats));
                }
            }
            TradeRules next = new TradeRules(files.settings(), items, k -> Goods.item(k) != null);
            next.problems.forEach(p -> plugin.getLogger().warning("trade.yml, " + p));
            rules = next;
        }
    }

    TradeRules rules() {
        return rules;
    }

    Files files() {
        return files;
    }

    Messages texts() {
        return files.texts();
    }

    /** All goods keys of the buyer's own lists: items.yml, season.yml and both pools of trade. */
    public Set<String> keys() {
        Set<String> out = new LinkedHashSet<>();
        for (me.tearsmilk.buyerfy.core.Goods g : plugin.catalog().goods) {
            out.add(g.match == me.tearsmilk.buyerfy.core.Goods.Match.PLAIN ? g.item.toUpperCase(Locale.ROOT) : g.key);
        }
        if (plugin.catalog().season != null) {
            for (me.tearsmilk.buyerfy.core.Goods g : plugin.catalog().season) {
                out.add(g.match == me.tearsmilk.buyerfy.core.Goods.Match.PLAIN ? g.item.toUpperCase(Locale.ROOT) : g.key);
            }
        }
        rules.ordinary.pool.forEach(p -> out.add(p.key));
        rules.special.pool.forEach(p -> out.add(p.key));
        return out;
    }

    // ---------------------------------------------------------------- rounds

    private void tick() {
        TradeRules r = rules;
        if (!r.enabled) {
            return;
        }
        try {
            if (ordinary.book().tick(r.ordinary.period(), Clock.now(), false)) {
                plugin.getLogger().info("Trade: round " + ordinary.book().round().id + " of the ordinary goods has begun");
            }
            if (special.book().tick(r.special.period(), Clock.now(), false)) {
                plugin.getLogger().info("Trade: round " + special.book().round().id + " of the special goods has begun");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("trade.log cannot be written: " + e.getMessage());
        }
    }

    Till till(TradeRules.Part part) {
        return part == rules.special ? special : ordinary;
    }

    SaleBook book(TradeRules.Part part) {
        return till(part).book();
    }

    /** Milliseconds until the next round of this part. */
    long rest(TradeRules.Part part, long now) {
        return Math.max(0, book(part).round().end - now);
    }

    /** His goods of this part, one per place of {@link TradeRules.Part#places()}. */
    List<TradeRules.Good> goods(UUID id, TradeRules.Part part) {
        SaleBook b = book(part);
        long round = b.round().id;
        return rules.goods(part, b.roll(id), round, refreshes.count(id, part.id, round));
    }

    /** Finished trade stages. */
    int stages(UUID id) {
        return plugin.stages() == null ? 0 : plugin.stages().finished(id);
    }

    /** Whether the place with this index is open for him. */
    boolean open(UUID id, TradeRules.Part part, int index) {
        List<Integer> places = part.places();
        if (index >= places.size()) {
            return false;
        }
        Integer need = part.locked.get(places.get(index));
        return need == null || stages(id) >= need;
    }

    /** How many of it he can still sell in this round: its amount, the bonus of the stages and the volume he has bought. */
    int left(UUID id, TradeRules.Part part, TradeRules.Good g) {
        SaleBook b = book(part);
        long round = b.round().id;
        long sold = b.sold(id, g.key).amount - refreshes.offset(id, part.id, round, g.key);
        int bonus = plugin.stages() == null ? 0 : plugin.stages().limitBonus(id);
        long bought = refreshes.extra(id, part.id, round, refreshes.count(id, part.id, round), g.key)[0];
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, g.amount + bonus + bought - Math.max(0, sold)));
    }

    /** For the stages book. */
    public int volumeLimitOf(UUID id) {
        return volumeLimit(id);
    }

    /** Gizmos he may spend on volume in a round of the ordinary goods. */
    int volumeLimit(UUID id) {
        return rules.volumeLimit + (plugin.stages() == null ? 0 : plugin.stages().volumeBonus(id));
    }

    /** Gizmos he has spent on volume in this round of the ordinary goods. */
    long volumeSpent(UUID id) {
        return refreshes.spent(id, book(rules.ordinary).round().id);
    }

    private final Map<UUID, Long> lastVolume = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * More volume of one good for gizmos, until his goods change. Gizmos are held, the purchase is written down, then
     * they are taken for good; a crash in between is settled at the next start.
     */
    void buyVolume(Player p, TradeRules.Part part, String key, long round) {
        if (!rules.enabled || !till(part).may(p)) {
            return;
        }
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = lastVolume.get(id);
        if (last != null && now - last < 1000) {
            return; // a double click buys once
        }
        lastVolume.put(id, now);
        List<TradeRules.Good> all = goods(id, part);
        TradeRules.Good g = null;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).key.equals(key) && open(id, part, i)) {
                g = all.get(i);
            }
        }
        if (g == null || round != book(part).round().id) {
            refuse(p, "changed");
            return;
        }
        int pebbles = rules.volumePebbles;
        long limitRound = book(rules.ordinary).round().id;
        long spent = refreshes.spent(id, limitRound);
        int limit = volumeLimit(id);
        if (spent + pebbles > limit) {
            refuse(p, "volume-limit", "spent", String.valueOf(spent), "limit", String.valueOf(limit), "time", plugin.time(rest(rules.ordinary, Clock.now())));
            return;
        }
        if (!Pebbles.ready()) {
            refuse(p, "no-pebbles");
            return;
        }
        long hold = Pebbles.hold(p, pebbles, "BuyerFy: more volume of " + key);
        if (hold == 0) {
            refuse(p, "volume-no-pebbles", "n", String.valueOf(pebbles));
            return;
        }
        long pieces = rules.volume(g);
        int refresh = refreshes.count(id, part.id, round);
        long n;
        try {
            n = refreshes.volume(id, part.id, round, refresh, key, pieces, hold, pebbles, limitRound);
        } catch (IOException e) {
            Pebbles.release(hold);
            plugin.getLogger().warning("trade-refresh.log cannot be written, the gizmos of " + p.getName() + " are given back: " + e.getMessage());
            refuse(p, "failed");
            return;
        }
        if (!Pebbles.confirm(hold)) {
            drop(n);
            refuse(p, "failed");
            return;
        }
        try {
            refreshes.done(n);
        } catch (IOException e) {
            plugin.getLogger().warning("trade-refresh.log: the volume of " + p.getName() + " counts after the next start: " + e.getMessage());
        }
        plugin.sound(p, "sold");
        texts().send(p, "volume-bought", "item", files.name(key), "pieces", String.valueOf(pieces), "n", String.valueOf(pebbles), "spent", String.valueOf(spent + pebbles),
                "limit", String.valueOf(limit));
    }

    Economy economy() {
        return plugin.economy().resolve(rules.currency);
    }

    /** The price of so many pieces with all his multipliers; a multiplier only for the pieces it has left. */
    double price(Player p, TradeRules.Good g, int amount) {
        double m = plugin.stages() != null ? plugin.stages().multiplier(p, Goods.material(g.key), g.key, amount)
                : plugin.market().multiplier(p.getUniqueId(), plugin.seller().rank(p), Clock.now());
        return Math.floor(g.price * amount * m * 100) / 100;
    }

    // ---------------------------------------------------------------- selling

    private void refuse(Player p, String path, String... values) {
        texts().send(p, path, values);
        plugin.sound(p, "refused");
    }

    /** Where this good stands for him now: ordinary first. Null = not his, or its place is not open. */
    private Object[] find(UUID id, String key) {
        for (TradeRules.Part part : new TradeRules.Part[] {rules.ordinary, rules.special}) {
            List<TradeRules.Good> all = goods(id, part);
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).key.equalsIgnoreCase(key) && open(id, part, i)) {
                    return new Object[] {part, all.get(i)};
                }
            }
        }
        return null;
    }

    /**
     * On the thread of the player.
     *
     * @param round the one he has seen
     * @param wish  how many; fewer when he has fewer or nothing more is available
     * @return whether something was sold
     */
    boolean sell(Player p, TradeRules.Part part, String key, long round, int wish) {
        if (!rules.enabled || !till(part).may(p)) {
            return false;
        }
        UUID id = p.getUniqueId();
        List<TradeRules.Good> all = goods(id, part);
        TradeRules.Good g = null;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).key.equals(key) && open(id, part, i)) {
                g = all.get(i);
            }
        }
        if (g == null || round != book(part).round().id) {
            refuse(p, "changed");
            return false;
        }
        int left = left(id, part, g);
        if (left == 0) {
            refuse(p, "limit", "item", files.name(key), "time", plugin.time(rest(part, Clock.now())));
            return false;
        }
        int amount = Math.min(Math.min(wish, left), Goods.count(p, key));
        if (amount < 1) {
            refuse(p, "none", "item", files.name(key));
            return false;
        }
        double sum = price(p, g, amount);
        String currency = rules.currency;
        int rest = left - amount;
        boolean[] done = {false};
        till(part).sell(p, key, round, amount, sum, currency, economy -> {
            done[0] = true;
            texts().send(p, "sold", "item", files.name(key), "amount", String.valueOf(amount), "price", plugin.money(economy, sum), "left", String.valueOf(rest));
            // daily deal, stages and the multipliers he has used up
            plugin.dailyDeal().sold(p, Goods.material(key), key, sum, currency, amount);
        });
        return done[0];
    }

    /** /buyer sell: hand, all or a good, with one, stack, all or a number. */
    public void sellCommand(Player p, String what, int amount) {
        UUID id = p.getUniqueId();
        List<String> keys = new ArrayList<>();
        if (what.equalsIgnoreCase("all")) {
            for (TradeRules.Part part : new TradeRules.Part[] {rules.ordinary, rules.special}) {
                List<TradeRules.Good> all = goods(id, part);
                for (int i = 0; i < all.size(); i++) {
                    if (open(id, part, i) && !keys.contains(all.get(i).key)) {
                        keys.add(all.get(i).key);
                    }
                }
            }
        } else if (what.equalsIgnoreCase("hand")) {
            keys.add(p.getInventory().getItemInMainHand().getType().name());
        } else {
            keys.add(what.toUpperCase(Locale.ROOT));
        }
        boolean known = false;
        for (String key : keys) {
            Object[] at = find(id, key);
            if (at == null || keys.size() > 1 && Goods.count(p, key) == 0) {
                continue;
            }
            known = true;
            TradeRules.Part part = (TradeRules.Part) at[0];
            sell(p, part, key, book(part).round().id, amount);
        }
        if (!known) {
            refuse(p, keys.size() > 1 ? "nothing" : "not-his", "item", keys.isEmpty() ? "-" : files.name(keys.get(0)));
        }
    }

    /** Tab words: his goods that are open. */
    public List<String> words(Player p) {
        List<String> out = new ArrayList<>();
        for (TradeRules.Part part : new TradeRules.Part[] {rules.ordinary, rules.special}) {
            List<TradeRules.Good> all = goods(p.getUniqueId(), part);
            for (int i = 0; i < all.size(); i++) {
                if (open(p.getUniqueId(), part, i)) {
                    out.add(all.get(i).key.toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- refresh

    /** What his next refresh of this part costs. */
    long cost(UUID id, TradeRules.Part part, boolean amethysts) {
        long round = book(part).round().id;
        return rules.cost(amethysts ? part.amethysts : part.pebbles, refreshes.count(id, part.id, round));
    }

    /**
     * A new set of goods for him in this round, paid with gizmos or amethysts. Gizmos are held, the refresh is written down,
     * then they are taken for good; amethysts are taken, then the refresh is written down, and given back when it cannot be.
     */
    void refresh(Player p, TradeRules.Part part, boolean amethysts) {
        if (!rules.enabled || !till(part).may(p)) {
            return;
        }
        UUID id = p.getUniqueId();
        SaleBook b = book(part);
        long round = b.round().id;
        long cost = cost(id, part, amethysts);
        Map<String, Long> sold = new LinkedHashMap<>();
        for (TradeRules.Pooled g : part.pool) {
            long n = b.sold(id, g.key).amount;
            if (n > 0) {
                sold.put(g.key, n);
            }
        }
        String what = Messages.plurals(texts().raw(amethysts ? "price-amethysts" : "price-pebbles", "{n}"), "n", String.valueOf(cost)).replace("{n}", String.valueOf(cost));
        if (amethysts) {
            Economy e = plugin.economy().resolve("rubies");
            if (e == null || !e.available()) {
                refuse(p, "no-amethysts");
                return;
            }
            double before = e.balance(p);
            if (cost > 0 && (Double.isNaN(before) || before < cost)) {
                refuse(p, "too-poor", "price", what);
                return;
            }
            long n;
            try {
                n = refreshes.paying(id, part.id, round, cost, "amethysts", 0, before, sold); // a crash from here on is settled at the next start
            } catch (IOException ex) {
                plugin.getLogger().warning("trade-refresh.log cannot be written: " + ex.getMessage());
                refuse(p, "failed");
                return;
            }
            if (cost > 0 && !e.withdraw(p, cost)) {
                drop(n);
                refuse(p, "too-poor", "price", what);
                return;
            }
            try {
                refreshes.done(n);
            } catch (IOException ex) {
                e.deposit(p, cost);
                drop(n);
                plugin.getLogger().warning("trade-refresh.log cannot be written, the amethysts of " + p.getName() + " are given back: " + ex.getMessage());
                refuse(p, "failed");
                return;
            }
        } else {
            long hold = 0;
            if (cost > 0) {
                if (!Pebbles.ready()) {
                    refuse(p, "no-pebbles");
                    return;
                }
                hold = Pebbles.hold(p, (int) Math.min(Integer.MAX_VALUE, cost), "BuyerFy: refresh of the trade");
                if (hold == 0) {
                    refuse(p, "too-poor", "price", what);
                    return;
                }
            }
            long n;
            try {
                n = refreshes.paying(id, part.id, round, cost, "pebbles", hold, 0, sold); // a crash from here on is settled at the next start
            } catch (IOException ex) {
                Pebbles.release(hold);
                plugin.getLogger().warning("trade-refresh.log cannot be written, the gizmos of " + p.getName() + " are given back: " + ex.getMessage());
                refuse(p, "failed");
                return;
            }
            if (hold != 0 && !Pebbles.confirm(hold)) {
                drop(n);
                refuse(p, "failed");
                return;
            }
            try {
                refreshes.done(n);
            } catch (IOException ex) {
                // the gizmos are taken and the P line is there: the next start finds the hold confirmed and lets the refresh count
                plugin.getLogger().warning("trade-refresh.log: the refresh of " + p.getName() + " counts after the next start: " + ex.getMessage());
            }
        }
        plugin.sound(p, "sold");
        texts().send(p, part == rules.special ? "refreshed-special" : "refreshed", "price", what);
    }

    private void drop(long n) {
        try {
            refreshes.drop(n);
        } catch (IOException e) {
            plugin.getLogger().warning("trade-refresh.log: " + e.getMessage());
        }
    }

    /** What to do with a refresh whose payment was not settled when the server stopped. */
    enum Settle { COUNT, FORGET, REFUND }

    /**
     * @param confirmed gizmos: whether Systematic says the hold was paid (it gives back every open hold when it starts)
     * @param balance   amethysts: his balance now, NaN = unknown
     */
    static Settle settle(TradeBook.Pending p, boolean confirmed, double balance) {
        if (p.paid <= 0) {
            return Settle.COUNT;
        }
        if (p.currency.equals("pebbles")) {
            return confirmed ? Settle.COUNT : Settle.FORGET;
        }
        if (!Double.isNaN(balance) && Math.abs(balance - (p.before - p.paid)) < 0.5) {
            return Settle.REFUND; // taken, but the refresh was never written
        }
        return Settle.FORGET;
    }

    /** At the start: refreshes and volume a crash has left half paid. */
    private void settle() {
        for (TradeBook.Volume v : refreshes.volumes()) {
            try {
                if (Pebbles.wasConfirmed(v.hold)) {
                    refreshes.done(v.id);
                    plugin.getLogger().info("Trade: more volume of " + v.key + " for " + v.player + " was paid before the server stopped, it counts");
                } else {
                    refreshes.drop(v.id);
                    plugin.getLogger().info("Trade: more volume of " + v.key + " for " + v.player + " was not paid before the server stopped, it is forgotten");
                }
            } catch (IOException e) {
                plugin.getLogger().warning("trade-refresh.log: " + e.getMessage());
            }
        }
        for (TradeBook.Pending p : refreshes.pending()) {
            Economy e = p.currency.equals("amethysts") ? plugin.economy().resolve("rubies") : null;
            if (p.currency.equals("amethysts") && (e == null || !e.available())) {
                continue; // StartyFy is not there yet: the next start
            }
            OfflinePlayer o = org.bukkit.Bukkit.getOfflinePlayer(p.player);
            Settle what = settle(p, Pebbles.wasConfirmed(p.hold), e == null ? Double.NaN : e.balance(o));
            try {
                switch (what) {
                    case COUNT:
                        refreshes.done(p.id);
                        plugin.getLogger().info("Trade: a refresh of " + p.player + " was paid before the server stopped, it counts");
                        break;
                    case REFUND:
                        if (e.deposit(o, p.paid)) {
                            refreshes.drop(p.id);
                            plugin.getLogger().info("Trade: " + p.player + " gets back " + p.paid + " amethysts for a refresh the server did not finish");
                        }
                        break;
                    default:
                        refreshes.drop(p.id);
                        plugin.getLogger().info("Trade: a refresh of " + p.player + " was not paid before the server stopped, it is forgotten");
                }
            } catch (IOException ex) {
                plugin.getLogger().warning("trade-refresh.log: " + ex.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- the way in

    public void open(Player p) {
        String no = p.hasPermission("buyerfy.use") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
        } else if (!rules.enabled) {
            texts().send(p, "off");
        } else {
            book(rules.ordinary).seen(p.getUniqueId());
            book(rules.special).seen(p.getUniqueId());
            menu.open(p);
        }
    }

    public boolean move(UUID from, UUID to) {
        boolean a = ordinary.move(from, to);
        boolean b = special.move(from, to);
        boolean c;
        try {
            c = refreshes.move(from, to);
        } catch (IOException e) {
            plugin.getLogger().warning("trade-refresh.log: " + e.getMessage());
            c = false;
        }
        return a || b || c;
    }

    /** trade_time, trade_special_time, trade_left_KEY, trade_price_KEY (one piece). Null when there is no such. */
    public String placeholder(OfflinePlayer p, String params) {
        String what = params.toLowerCase(Locale.ROOT);
        long now = Clock.now();
        if (what.equals("time")) {
            return plugin.time(rest(rules.ordinary, now));
        }
        if (what.equals("special_time")) {
            return plugin.time(rest(rules.special, now));
        }
        if (p == null || !(what.startsWith("left_") || what.startsWith("price_"))) {
            return null;
        }
        String key = params.substring(params.indexOf('_') + 1).toUpperCase(Locale.ROOT);
        Object[] at = find(p.getUniqueId(), key);
        if (at == null) {
            return "-";
        }
        TradeRules.Part part = (TradeRules.Part) at[0];
        TradeRules.Good g = (TradeRules.Good) at[1];
        return what.startsWith("left_") ? String.valueOf(left(p.getUniqueId(), part, g)) : BuyerFyPlugin.number(g.price);
    }
}
