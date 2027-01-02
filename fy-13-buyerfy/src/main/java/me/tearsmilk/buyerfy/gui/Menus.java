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

/** The menus of the players: the choice of a category, the goods of one, and the goods of the season. */
public final class Menus {

    /** Goods stand inside of a frame. */
    private static final int[] GOODS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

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

    private static boolean noLimit(Player p, boolean season) {
        return p.hasPermission(season ? "buyerfy.bypass.season" : "buyerfy.bypass.limit");
    }

    private void frame(Menu m, Player p) {
        int[] frame = new int[26];
        int n = 0;
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) {
                frame[n++] = i;
            }
        }
        plugin.icons().fill(m, p, "filler", frame);
        plugin.icons().fill(m, p, "corner", 0, 1, 7, 8, 9, 17, 36, 44, 45, 46, 52, 53);
    }

    /** Its place comes from menus.yml, -1 = the owner does not want it. */
    private void button(Menu m, Player p, String menu, String button, int slot, Material icon, Menu.Click click, String... values) {
        int at = plugin.icons().slot(menu, button, slot);
        if (at >= 0) {
            m.put(at, plugin.icons().button(p, menu, button, icon, values), click);
        }
    }

    // ---------------------------------------------------------------- the main page

    /** The first page of the buyer. */
    public void open(Player p) {
        if (may(p)) {
            plugin.hub().open(p);
        }
    }

    /** Trading: the new page of trade; the old choice of a category only without it. */
    public void trade(Player p) {
        if (plugin.trade() != null) {
            plugin.trade().open(p);
            return;
        }
        if (may(p)) {
            int[] page = {0};
            plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "main"), 6, true, m -> drawMain(m, p, page)));
        }
    }

    /** Categories with something to sell now, in the order of the file. */
    static List<Catalog.Category> filled(Catalog catalog, List<Market.Offer> offers) {
        List<Catalog.Category> out = new ArrayList<>(catalog.categories.values());
        out.removeIf(c -> offers.stream().noneMatch(o -> o.goods.category.equals(c.id)));
        return out;
    }

    private void drawMain(Menu m, Player p, int[] page) {
        long now = Clock.now();
        Market market = plugin.market();
        List<Market.Offer> all = market.offers(false, p.getUniqueId(), noLimit(p, false), now);
        frame(m, p);

        List<Catalog.Category> list = filled(plugin.catalog(), all);
        int per = plugin.icons().tiles().length > 0 ? plugin.icons().tiles().length : Tiles.MOST;
        int pages = Math.max(1, (list.size() + per - 1) / per);
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        list = list.subList(page[0] * per, Math.min(list.size(), (page[0] + 1) * per));
        int[] slots = plugin.icons().tiles().length > 0 ? plugin.icons().tiles() : Tiles.slots(list.size());
        Map<String, Integer> have = have(p, false);
        double rank = plugin.seller().rank(p);
        double multiplier = market.multiplier(p.getUniqueId(), rank, now);
        for (int i = 0; i < list.size(); i++) {
            Catalog.Category c = list.get(i);
            m.put(slots[i], tile(p, c, all, have, rank, multiplier, now), (pl, t) -> open(pl, c.id, ""));
        }
        String[] numbers = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
        if (page[0] > 0) {
            button(m, p, "main", "previous", 27, Material.ARROW, (pl, t) -> page[0]--, numbers);
        }
        if (page[0] < pages - 1) {
            button(m, p, "main", "next", 35, Material.ARROW, (pl, t) -> page[0]++, numbers);
        }

        if (plugin.catalog().rules.season) {
            button(m, p, "main", "season", 40, Material.SUNFLOWER, (pl, t) -> season(pl), "time", plugin.time(market.seasonTime(now)), "count",
                    String.valueOf(market.prices(true).size()));
        }
        button(m, p, "main", "back", 45, Material.ARROW, (pl, t) -> open(pl));
        me(m, p, "main", 46, rank, now);
        top(m, p, 47);
        button(m, p, "main", "hand", 48, Material.HOPPER, (pl, t) -> plugin.seller().sell(pl, Seller.Ask.slot(pl.getInventory().getHeldItemSlot(), Integer.MAX_VALUE)));
        button(m, p, "main", "all", 49, Material.CHEST, (pl, t) -> plugin.seller().sell(pl, Seller.Ask.everything(false)));
        button(m, p, "main", "search", 50, Material.COMPASS, (pl, t) -> search(pl));
        clock(m, p, "main", 51, now);
        if (p.hasPermission("buyerfy.admin")) {
            button(m, p, "main", "admin", 52, Material.COMPARATOR, (pl, t) -> plugin.adminMenu().open(pl));
        }
    }

    private ItemStack tile(Player p, Catalog.Category c, List<Market.Offer> all, Map<String, Integer> have, double rank, double multiplier, long now) {
        int count = 0;
        int closed = 0;
        double worth = 0;
        Market.Offer best = null;
        Market.Offer hot = null;
        for (Market.Offer o : all) {
            if (!o.goods.category.equals(c.id)) {
                continue;
            }
            count++;
            closed += o.left == 0 ? 1 : 0;
            best = best == null || o.price > best.price ? o : best;
            hot = o.hot ? o : hot;
            int mine = have.getOrDefault(o.goods.key, 0);
            worth += plugin.market().quote(o.goods.key, false, p.getUniqueId(), rank, o.left < 0 ? mine : Math.min(mine, o.left), now);
        }
        Icons icons = plugin.icons();
        ItemStack icon = icons.item(icons.ref(c.icon, Material.CHEST), p, "main", "category", "name", category(c), "count", String.valueOf(count),
                "best", best == null ? "" : plugin.name(best.goods, false), "best-price", best == null ? "" : plugin.money(best.goods, best.price * multiplier),
                "hot", hot == null ? "" : icons.line("gui.main.hot-line", "item", plugin.name(hot.goods, false), "bonus", BuyerFyPlugin.number(plugin.catalog().rules.hotBonus)),
                "closed", closed == 0 ? "" : icons.line("gui.main.closed-line", "closed", String.valueOf(closed), "count", String.valueOf(count)),
                "have", worth <= 0 ? "" : icons.line("gui.main.have-line", "sum", plugin.money(plugin.economy().resolve(""), worth)));
        return hot != null ? Icons.glow(icon) : icon;
    }

    String category(Catalog.Category c) {
        return c.name.isEmpty() ? plugin.messages().raw("categories." + c.id, c.id) : c.name;
    }

    private void me(Menu m, Player p, String menu, int slot, double rank, long now) {
        Market market = plugin.market();
        Economy e = plugin.economy().resolve("");
        double balance = e == null ? 0 : e.balance(p);
        button(m, p, menu, "me", slot, Material.EMERALD, null, "balance", plugin.money(e, Double.isNaN(balance) ? 0 : balance),
                "multiplier", BuyerFyPlugin.number(market.multiplier(p.getUniqueId(), rank, now)),
                "boosters", booster("gui.common.booster-line", market.booster(p.getUniqueId(), now), now) + booster("gui.common.booster-all-line", market.booster(Market.ALL, now), now),
                "earned", plugin.money(e, e == null ? 0 : market.earned(p.getUniqueId(), e.id())), "sold", BuyerFyPlugin.number(market.sold(p.getUniqueId(), false)));
    }

    private String booster(String path, Market.Booster b, long now) {
        return b == null ? "" : plugin.icons().line(path, "x", BuyerFyPlugin.number(b.multiplier), "time", plugin.time(b.until - now)) + "\n";
    }

    private void top(Menu m, Player p, int slot) {
        Economy e = plugin.economy().resolve("");
        StringBuilder top = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, Double> one : plugin.top()) {
            if (e == null || n == 5) {
                break;
            }
            top.append(plugin.icons().line("top.line", "place", String.valueOf(++n), "player", one.getKey(), "sum", plugin.money(e, one.getValue()))).append('\n');
        }
        button(m, p, "main", "top", slot, Material.GOLD_INGOT, null, "top", n == 0 ? plugin.messages().raw("top.empty", "-") : top.toString());
    }

    private void clock(Menu m, Player p, String menu, int slot, long now) {
        Market market = plugin.market();
        Goods hot = market.goods(market.hot(), false);
        long next = market.rotationTime(now);
        button(m, p, menu, "clock", slot, Material.CLOCK, null, "next", next == 0 ? "" : plugin.icons().line("gui.common.next-line", "time", plugin.time(next)),
                "hot", hot == null ? "" : plugin.icons().line("gui.common.hot-line", "item", plugin.name(hot, false), "bonus",
                        BuyerFyPlugin.number(plugin.catalog().rules.hotBonus), "time", plugin.time(market.hotTime(now))));
    }

    private void search(Player p) {
        plugin.menuListener().ask(p, "ask.search", text -> {
            String words = text.replaceAll("[%&<>{}\u00a7]", ""); // it stands in the title: no codes and placeholders of a player
            open(p, "", words.length() > 24 ? words.substring(0, 24) : words);
        });
    }

    // ---------------------------------------------------------------- the goods of a category

    /**
     * @param category id; empty = all, which only a search uses. A category nobody knows opens the main page
     * @param search   words to look for in all goods, empty = none
     */
    public void open(Player p, String category, String search) {
        if (!may(p)) {
            return;
        }
        Catalog.Category c = plugin.catalog().categories.values().stream().filter(x -> x.id.equalsIgnoreCase(category)).findFirst().orElse(null);
        if (c == null && search.isEmpty()) {
            trade(p);
            return;
        }
        int[] page = {0};
        String title = c != null ? plugin.icons().title(p, "goods", "category", ChatColor.stripColor(me.tearsmilk.buyerfy.util.Messages.format(p, category(c))))
                : plugin.icons().title(p, "found", "text", search);
        plugin.menuListener().open(p, new Menu(title, 6, true, m -> drawGoods(m, p, c == null ? "" : c.id, search, page)));
    }

    private void drawGoods(Menu m, Player p, String category, String search, int[] page) {
        long now = Clock.now();
        Market market = plugin.market();
        List<Market.Offer> all = market.offers(false, p.getUniqueId(), noLimit(p, false), now);
        String words = fold(search);
        all.removeIf(o -> !category.isEmpty() && !o.goods.category.equals(category) || !words.isEmpty() && !found(o.goods, words));
        frame(m, p);
        int pages = Math.max(1, (all.size() + GOODS.length - 1) / GOODS.length);
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        Map<String, Integer> have = have(p, false);
        double rank = plugin.seller().rank(p);
        for (int i = 0; i < GOODS.length && page[0] * GOODS.length + i < all.size(); i++) {
            Market.Offer o = all.get(page[0] * GOODS.length + i);
            m.put(GOODS[i], goods(p, o, have, rank, now), (pl, type) -> sell(pl, o.goods.key, false, null, type));
        }
        if (all.isEmpty()) {
            button(m, p, "goods", search.isEmpty() ? "empty" : "nothing", 22, Material.BARRIER, null, "text", search);
        }
        String[] numbers = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
        button(m, p, "goods", "back", 45, Material.ARROW, (pl, t) -> trade(pl));
        button(m, p, "goods", "search", 46, Material.COMPASS, (pl, t) -> search(pl));
        button(m, p, "goods", "hand", 47, Material.HOPPER, (pl, t) -> plugin.seller().sell(pl, Seller.Ask.slot(pl.getInventory().getHeldItemSlot(), Integer.MAX_VALUE)));
        if (page[0] > 0) {
            button(m, p, "goods", "previous", 48, Material.ARROW, (pl, t) -> page[0]--, numbers);
        }
        if (!category.isEmpty()) {
            button(m, p, "goods", "all", 49, Material.CHEST, (pl, t) -> plugin.seller().sell(pl, Seller.Ask.category(category)),
                    "category", category(plugin.catalog().categories.getOrDefault(category, new Catalog.Category(category, "", ""))));
        }
        if (page[0] < pages - 1) {
            button(m, p, "goods", "next", 50, Material.ARROW, (pl, t) -> page[0]++, numbers);
        }
        clock(m, p, "goods", 51, now);
        me(m, p, "goods", 52, rank, now);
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
        Icons icons = plugin.icons();
        String kind = o.season ? "season" : "goods";
        double multiplier = o.season ? 1 : plugin.market().multiplier(p.getUniqueId(), rank, now);
        int mine = have.getOrDefault(g.key, 0);
        int can = o.left < 0 ? mine : Math.min(mine, o.left);
        String trend = o.previous <= 0 || o.previous == o.base ? "same" : o.base > o.previous ? "up" : "down";
        String percent = o.previous <= 0 ? "0" : BuyerFyPlugin.number(Math.abs(Math.round((o.base / o.previous - 1) * 1000) / 10D));
        String bonus = BuyerFyPlugin.number(plugin.catalog().rules.hotBonus);
        ItemStack icon = icons.item(icons.goods(g), p, kind, "one", "name", plugin.name(g, o.season),
                "price", plugin.money(g, o.price * multiplier),
                "stack", String.valueOf(g.stack), "stack-price", plugin.money(g, plugin.market().quote(g.key, o.season, p.getUniqueId(), rank, g.stack, now)),
                "trend", o.season ? "" : icons.line("gui.goods.trend." + trend, "percent", percent),
                "demand", o.season || !plugin.catalog().rules.demand ? "" : icons.line("gui.goods.demand-line", "demand", BuyerFyPlugin.number(Math.floor(o.demand)),
                        "color", o.demand > 95 ? "{#good}" : o.demand > 80 ? "{#main}" : "{#bad}"),
                "limit", o.left < 0 ? "" : icons.line(o.left == 0 ? "gui.common.limit-over" : "gui.common.limit-line", "left", BuyerFyPlugin.number(o.left),
                        "limit", BuyerFyPlugin.number(o.limit > 0 ? o.limit : o.left)),
                "hot", o.hot ? icons.line("gui.goods.hot-goods", "bonus", bonus) : "",
                "bonus", multiplier == 1 ? "" : icons.line("gui.goods.bonus-line", "x", BuyerFyPlugin.number(multiplier)),
                "usual", plugin.money(g, o.usual),
                "have", mine == 0 ? "" : icons.line("gui.common.have-line", "have", BuyerFyPlugin.number(mine), "sum",
                        plugin.money(g, plugin.market().quote(g.key, o.season, p.getUniqueId(), rank, can, now))));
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
        int[] page = {0};
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "season"), 6, true, m -> drawSeason(m, p, page)));
    }

    private void drawSeason(Menu m, Player p, int[] page) {
        long now = Clock.now();
        Market market = plugin.market();
        List<Market.Offer> all;
        String week;
        synchronized (market) { // the goods and the week they belong to
            all = market.offers(true, p.getUniqueId(), noLimit(p, true), now);
            week = market.week();
        }
        frame(m, p);
        button(m, p, "season", "info", 4, Material.SUNFLOWER, null, "time", plugin.time(market.seasonTime(now)), "count", String.valueOf(all.size()));
        Map<String, Integer> have = have(p, true);
        int pages = Math.max(1, (all.size() + GOODS.length - 1) / GOODS.length);
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        // one row in the middle looks better than one at the top
        int start = all.size() <= 7 ? 7 + (7 - all.size()) / 2 : 0;
        for (int i = 0; start + i < GOODS.length && page[0] * GOODS.length + i < all.size(); i++) {
            Market.Offer o = all.get(page[0] * GOODS.length + i);
            m.put(GOODS[start + i], goods(p, o, have, 1, now), (pl, type) -> sell(pl, o.goods.key, true, week, type));
        }
        if (all.isEmpty()) {
            button(m, p, "season", "empty", 22, Material.BARRIER, null);
        }
        String[] numbers = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
        button(m, p, "season", "back", 45, Material.ARROW, (pl, t) -> trade(pl));
        if (page[0] > 0) {
            button(m, p, "season", "previous", 48, Material.ARROW, (pl, t) -> page[0]--, numbers);
        }
        button(m, p, "season", "all", 49, Material.CHEST, (pl, t) -> plugin.seller().sell(pl, Seller.Ask.everything(true)));
        if (page[0] < pages - 1) {
            button(m, p, "season", "next", 50, Material.ARROW, (pl, t) -> page[0]++, numbers);
        }
    }
}
