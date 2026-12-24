package me.tearsmilk.buyerfy.gui;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.sell.Catalog;
import me.tearsmilk.buyerfy.sell.Seller;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The menus of the players: the buyer with his categories, and the goods of the season. */
public final class Menus {

    private static final int PAGE = 36;
    private static final int[] SEASON = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    /** What one player is looking at. */
    private static final class View {
        /** Empty = everything. */
        String category = "";
        String search = "";
        int page;
    }

    private final BuyerFyPlugin plugin;

    public Menus(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean may(Player p) {
        String no = p.hasPermission("buyerfy.use") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
        }
        return no == null;
    }

    public void open(Player p) {
        open(p, "", "");
    }

    /** @param category id, or empty for everything */
    public void open(Player p, String category, String search) {
        if (!may(p)) {
            return;
        }
        View v = new View();
        v.category = category;
        v.search = search;
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "buyer"), 6, true, m -> draw(m, p, v)));
    }

    private void draw(Menu m, Player p, View v) {
        long now = Clock.now();
        Market market = plugin.market();
        List<Market.Offer> all = market.offers(false, p.getUniqueId(), p.hasPermission("buyerfy.bypass.limit"), now);
        tabs(m, p, v, all);

        String words = fold(v.search);
        all.removeIf(o -> !v.category.isEmpty() && !o.goods.category.equals(v.category) || !words.isEmpty() && !found(o.goods, words));
        int pages = Math.max(1, (all.size() + PAGE - 1) / PAGE);
        v.page = Math.max(0, Math.min(v.page, pages - 1));
        Map<String, Integer> have = have(p, false);
        double rank = plugin.seller().rank(p);
        for (int i = 0; i < PAGE && v.page * PAGE + i < all.size(); i++) {
            Market.Offer o = all.get(v.page * PAGE + i);
            m.put(9 + i, goods(p, o, have, rank, now), (pl, type) -> sell(pl, o.goods.key, false, null, type));
        }

        Icons icons = plugin.icons();
        icons.fill(m, p, 45, 53);
        String[] page = {"page", String.valueOf(v.page + 1), "pages", String.valueOf(pages)};
        if (v.page > 0) {
            m.put(45, icons.button(p, "buyer", "previous", Material.ARROW, page), (pl, t) -> v.page--);
        }
        if (v.page < pages - 1) {
            m.put(53, icons.button(p, "buyer", "next", Material.ARROW, page), (pl, t) -> v.page++);
        }
        Goods hot = market.goods(market.hot(), false);
        long next = market.rotationTime(now);
        m.put(46, icons.button(p, "buyer", "clock", Material.CLOCK, "time", next == 0 ? "" : plugin.time(next),
                "next", next == 0 ? "" : plugin.messages().raw("gui.buyer.next-line", "{time}").replace("{time}", plugin.time(next)),
                "hot", hot == null ? "" : plugin.messages().raw("gui.buyer.hot-line", "{item}").replace("{item}", plugin.name(hot, false))
                        .replace("{bonus}", BuyerFyPlugin.number(plugin.catalog().rules.hotBonus)).replace("{time}", plugin.time(market.hotTime(now)))), null);
        m.put(47, icons.button(p, "buyer", v.search.isEmpty() ? "search" : "search-off", Material.COMPASS, "text", v.search), (pl, t) -> {
            if (!v.search.isEmpty()) {
                v.search = "";
            } else {
                plugin.menuListener().ask(pl, "ask.search", text -> open(pl, "", text));
            }
        });
        m.put(48, icons.button(p, "buyer", "hand", Material.HOPPER), (pl, t) -> plugin.seller().sell(pl, Seller.Ask.slot(pl.getInventory().getHeldItemSlot(), Integer.MAX_VALUE)));
        m.put(49, icons.button(p, "buyer", "all", Material.CHEST), (pl, t) -> plugin.seller().sell(pl, Seller.Ask.everything(false)));
        if (plugin.catalog().rules.season) {
            int n = market.prices(true).size();
            m.put(50, Icons.glow(icons.button(p, "buyer", "season", Material.SUNFLOWER, "time", plugin.time(market.seasonTime(now)), "count", String.valueOf(n))),
                    (pl, t) -> season(pl));
        } else {
            icons.fill(m, p, 50);
        }
        Economy e = plugin.economy().resolve("");
        Market.Booster own = market.booster(p.getUniqueId(), now);
        Market.Booster common = market.booster(Market.ALL, now);
        String boosters = line("gui.buyer.booster-line", own, now) + line("gui.buyer.booster-all-line", common, now);
        double balance = e == null ? 0 : e.balance(p);
        m.put(51, icons.button(p, "buyer", "me", Material.EMERALD, "balance", plugin.money(e, Double.isNaN(balance) ? 0 : balance),
                "multiplier", BuyerFyPlugin.number(market.multiplier(p.getUniqueId(), rank, now)), "boosters", boosters,
                "earned", plugin.money(e, e == null ? 0 : market.earned(p.getUniqueId(), e.id())), "sold", BuyerFyPlugin.number(market.sold(p.getUniqueId(), false))), null);
        StringBuilder top = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, Double> one : plugin.top()) {
            if (e == null || n == 5) {
                break;
            }
            top.append(plugin.messages().raw("top.line", "{place}. {player} {sum}").replace("{place}", String.valueOf(++n)).replace("{player}", one.getKey())
                    .replace("{sum}", plugin.money(e, one.getValue()))).append('\n');
        }
        boolean admin = p.hasPermission("buyerfy.admin");
        m.put(52, icons.button(p, "buyer", "top", Material.GOLD_INGOT, "top", n == 0 ? plugin.messages().raw("top.empty", "-") : top.toString(),
                "admin", admin ? plugin.messages().raw("gui.buyer.admin-line", "") : ""), admin ? (pl, t) -> {
                    if (t.isShiftClick()) {
                        plugin.adminMenu().open(pl);
                    }
                } : null);
    }

    private String line(String path, Market.Booster b, long now) {
        return b == null ? "" : plugin.messages().raw(path, "x{x} {time}").replace("{x}", BuyerFyPlugin.number(b.multiplier)).replace("{time}", plugin.time(b.until - now)) + "\n";
    }

    private void tabs(Menu m, Player p, View v, List<Market.Offer> all) {
        List<Catalog.Category> list = new ArrayList<>(plugin.catalog().categories.values());
        list.removeIf(c -> all.stream().noneMatch(o -> o.goods.category.equals(c.id)));
        // with more than eight the row moves along with the chosen one
        int chosen = 0;
        for (int i = 0; i < list.size(); i++) {
            chosen = list.get(i).id.equals(v.category) ? i : chosen;
        }
        int first = Math.max(0, Math.min(chosen - 4, list.size() - 8));
        plugin.icons().fill(m, p, 0, 1, 2, 3, 4, 5, 6, 7, 8);
        ItemStack any = plugin.icons().button(p, "buyer", "everything", Material.NETHER_STAR, "count", String.valueOf(all.size()));
        m.put(0, v.category.isEmpty() ? Icons.glow(any) : any, (pl, t) -> {
            v.category = "";
            v.page = 0;
        });
        for (int i = 0; i < 8 && first + i < list.size(); i++) {
            Catalog.Category c = list.get(first + i);
            ItemStack icon = plugin.icons().item(plugin.icons().ref(c.icon, Material.CHEST), p, "buyer", "category", "name", category(c), "count",
                    String.valueOf(all.stream().filter(o -> o.goods.category.equals(c.id)).count()));
            m.put(1 + i, c.id.equals(v.category) ? Icons.glow(icon) : icon, (pl, t) -> {
                v.category = c.id;
                v.search = "";
                v.page = 0;
            });
        }
    }

    String category(Catalog.Category c) {
        return c.name.isEmpty() ? plugin.messages().raw("categories." + c.id, c.id) : c.name;
    }

    private static String fold(String text) {
        return ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', text)).toLowerCase(Locale.ROOT).replace('\u0451', '\u0435').trim(); // people rarely type the Russian yo
    }

    /** Every typed word is somewhere in the name or in the id. */
    private boolean found(Goods g, String words) {
        String name = fold(plugin.name(g, false)) + " " + g.key.toLowerCase(Locale.ROOT).replace('_', ' ') + " " + g.item.toLowerCase(Locale.ROOT).replace('_', ' ');
        for (String word : words.split("[\\s_]+")) {
            if (!name.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** Pieces in the inventory by goods. */
    private Map<String, Integer> have(Player p, boolean season) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack item : p.getInventory().getStorageContents()) {
            if (item != null) {
                (season ? plugin.seasonMatcher() : plugin.matcher()).find(item).forEach(g -> out.merge(g.key, item.getAmount(), Integer::sum));
            }
        }
        return out;
    }

    private ItemStack goods(Player p, Market.Offer o, Map<String, Integer> have, double rank, long now) {
        Goods g = o.goods;
        String kind = o.season ? "season" : "buyer";
        double multiplier = o.season ? 1 : plugin.market().multiplier(p.getUniqueId(), rank, now);
        int mine = have.getOrDefault(g.key, 0);
        int can = o.left < 0 ? mine : Math.min(mine, o.left);
        String trend = o.previous <= 0 || o.previous == o.base ? "same" : o.base > o.previous ? "up" : "down";
        String percent = o.previous <= 0 ? "0" : BuyerFyPlugin.number(Math.abs(Math.round((o.base / o.previous - 1) * 1000) / 10D));
        ItemStack icon = plugin.icons().item(plugin.icons().goods(g), p, kind, "goods", "name", plugin.name(g, o.season),
                "price", plugin.money(g, o.price * multiplier),
                "stack", String.valueOf(g.stack), "stack-price", plugin.money(g, plugin.market().quote(g.key, o.season, p.getUniqueId(), rank, g.stack, now)),
                "trend", o.season ? "" : plugin.messages().raw("gui.buyer.trend." + trend, "").replace("{percent}", percent),
                "demand", o.season || !plugin.catalog().rules.demand ? "" : plugin.messages().raw("gui.buyer.demand-line", "{demand}%").replace("{demand}", BuyerFyPlugin.number(Math.floor(o.demand)))
                        .replace("{color}", o.demand > 95 ? "&a" : o.demand > 80 ? "&e" : "&c"),
                "limit", o.left < 0 ? "" : plugin.messages().raw("gui.common.limit-line", "{left}/{limit}").replace("{left}", BuyerFyPlugin.number(o.left))
                        .replace("{limit}", BuyerFyPlugin.number(o.limit > 0 ? o.limit : o.left)),
                "hot", o.hot ? plugin.messages().raw("gui.buyer.hot-goods", "").replace("{bonus}", BuyerFyPlugin.number(plugin.catalog().rules.hotBonus)) : "",
                "bonus", multiplier == 1 ? "" : plugin.messages().raw("gui.buyer.bonus-line", "x{x}").replace("{x}", BuyerFyPlugin.number(multiplier)),
                "usual", plugin.money(g, o.usual),
                "have", mine == 0 ? "" : plugin.messages().raw("gui.common.have-line", "{have}").replace("{have}", BuyerFyPlugin.number(mine))
                        .replace("{sum}", plugin.money(g, plugin.market().quote(g.key, o.season, p.getUniqueId(), rank, can, now))));
        return o.hot ? Icons.glow(icon) : icon;
    }

    /** config.yml, menu.clicks: one, stack, half, all or none. */
    private void sell(Player p, String key, boolean season, String week, ClickType type) {
        String button = type == ClickType.LEFT ? "left" : type == ClickType.RIGHT ? "right" : type == ClickType.SHIFT_LEFT ? "shift-left" : type == ClickType.SHIFT_RIGHT ? "shift-right" : null;
        Goods g = plugin.market().goods(key, season);
        if (button == null || g == null) {
            return;
        }
        String def = button.equals("left") ? "stack" : button.equals("right") ? "one" : "all";
        int amount;
        switch (plugin.getConfig().getString("menu.clicks." + button, def).toLowerCase(Locale.ROOT)) {
            case "one":
                amount = 1;
                break;
            case "stack":
                amount = g.stack;
                break;
            case "half":
                amount = (have(p, season).getOrDefault(key, 0) + 1) / 2;
                break;
            case "all":
                amount = Integer.MAX_VALUE;
                break;
            default:
                return;
        }
        plugin.seller().sell(p, Seller.Ask.one(key, season, week, Math.max(1, amount)));
    }

    // ---------------------------------------------------------------- the season

    public void season(Player p) {
        if (!may(p)) {
            return;
        }
        if (!plugin.catalog().rules.season) {
            plugin.messages().send(p, "season.off");
            return;
        }
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "season"), 6, true, m -> drawSeason(m, p)));
    }

    private void drawSeason(Menu m, Player p) {
        long now = Clock.now();
        Market market = plugin.market();
        List<Market.Offer> all;
        String week;
        synchronized (market) { // the goods and the week they belong to
            all = market.offers(true, p.getUniqueId(), p.hasPermission("buyerfy.bypass.season"), now);
            week = market.week();
        }
        int[] frame = new int[26];
        int n = 0;
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) {
                frame[n++] = i;
            }
        }
        Icons icons = plugin.icons();
        icons.fill(m, p, frame);
        m.put(4, icons.button(p, "season", "info", Material.SUNFLOWER, "time", plugin.time(market.seasonTime(now)), "count", String.valueOf(all.size())), null);
        Map<String, Integer> have = have(p, true);
        // one row in the middle looks better than one at the top
        int start = all.size() <= 7 ? 7 + (7 - all.size()) / 2 : 0;
        for (int i = 0; i < all.size() && start + i < SEASON.length; i++) {
            Market.Offer o = all.get(i);
            m.put(SEASON[start + i], goods(p, o, have, 1, now), (pl, type) -> sell(pl, o.goods.key, true, week, type));
        }
        if (all.isEmpty()) {
            m.put(22, icons.button(p, "season", "empty", Material.BARRIER), null);
        }
        m.put(45, icons.button(p, "season", "back", Material.ARROW), (pl, t) -> open(pl));
        m.put(49, icons.button(p, "season", "all", Material.CHEST), (pl, t) -> plugin.seller().sell(pl, Seller.Ask.everything(true)));
    }
}
