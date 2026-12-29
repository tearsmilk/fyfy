package me.tearsmilk.auctionfy.gui;

import me.tearsmilk.auctionfy.AuctionFyPlugin;
import me.tearsmilk.auctionfy.command.Words;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.core.Store;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** The main menu: what is on sale, page by page, and the two lists of a player himself. */
public final class Browser {

    public enum Sort {
        CHEAP(Comparator.comparingLong(Lot::now)),
        DEAR(Comparator.comparingLong(Lot::now).reversed()),
        CHEAP_UNIT(Comparator.comparingDouble(Lot::unit)),
        DEAR_UNIT(Comparator.comparingDouble(Lot::unit).reversed()),
        NEW(Comparator.comparingLong(Lot::id).reversed()),
        OLD(Comparator.comparingLong(Lot::id));

        final Comparator<Lot> order;

        Sort(Comparator<Lot> order) {
            this.order = order.thenComparing(Comparator.comparingLong(Lot::id).reversed());
        }

        String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /** Every time the auction is opened anew it starts with the cheapest; another order lasts while he looks around. */
    static final Sort FIRST = Sort.CHEAP;

    /** How somebody looks at it. */
    static final class View {
        boolean bids;
        Sort sort = FIRST;
        /** -1 = all */
        int category = -1;
        int page;
        /** Null = everything. */
        Predicate<Lot> filter;

        /** A fresh opening: all categories, the cheapest first, the first page. The mode stays. */
        void restart(Predicate<Lot> with) {
            filter = with;
            page = 0;
            category = -1;
            sort = FIRST;
        }
    }

    /** Where a lot can stand. */
    public static final int SIZE = 45;

    private final AuctionFyPlugin plugin;
    private final Map<UUID, View> views = new HashMap<>();

    public Browser(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Icons icons() {
        return plugin.icons();
    }

    public void forget(UUID who) {
        views.remove(who);
    }

    private View view(Player p) {
        return views.computeIfAbsent(p.getUniqueId(), k -> new View());
    }

    // ---------------------------------------------------------------- ways in

    /** Everything, in the mode he had the last time, the cheapest first. */
    public void open(Player p) {
        View v = view(p);
        v.restart(null);
        show(p);
        plugin.sound(p, "open");
    }

    /** Where he was. */
    public void again(Player p) {
        show(p);
    }

    /** All words have to be in one of its names. */
    public void search(Player p, String text) {
        find(p, l -> Words.matches(plugin.goods().names(l), text));
    }

    /** The same kind of thing as this one. */
    public void like(Player p, ItemStack item) {
        boolean pebble = plugin.goods().isPebble(item);
        ItemStack copy = item.asOne();
        find(p, l -> pebble ? l.pebble() : !l.pebble() && plugin.goods().sameKind(plugin.goods().one(l), copy));
    }

    /** What one player sells. */
    public void player(Player p, String name) {
        find(p, l -> l.sellerName().equalsIgnoreCase(name));
    }

    private void find(Player p, Predicate<Lot> filter) {
        View v = view(p);
        v.restart(filter);
        Collection<Lot> all = plugin.desk().lots();
        if (all.stream().filter(this::shown).noneMatch(l -> l.bids() == v.bids && filter.test(l)) && all.stream().filter(this::shown).anyMatch(filter)) { // there are some, but in the other mode
            v.bids = !v.bids;
        }
        show(p);
        plugin.sound(p, "search");
    }

    /** Names of what is on sale, each once, sorted. */
    public List<String> onSale() {
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        plugin.desk().lots().stream().filter(this::shown).forEach(l -> out.add(plugin.goods().shown(l)));
        return new ArrayList<>(out);
    }

    public List<String> sellers() {
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        plugin.desk().lots().stream().filter(this::shown).forEach(l -> out.add(l.sellerName()));
        return new ArrayList<>(out);
    }

    // ---------------------------------------------------------------- the main menu

    private void button(Menu m, Player p, String menu, String name, int slot, Material item, Menu.Click click, String... values) {
        m.put(icons().slot(menu, name, slot), icons().button(p, menu, name, item, values), click);
    }

    /** Not when its time is over, and pebbles cannot leave their server. */
    private boolean shown(Lot l) {
        return l.ends() > System.currentTimeMillis() && (!l.pebble() || l.server().equals(plugin.server()));
    }

    private List<Lot> list(Player p, View v) {
        String category = v.category < 0 ? null : plugin.goods().categories().get(v.category);
        return plugin.desk().lots().stream().filter(l -> l.bids() == v.bids && shown(l)
                && (category == null || plugin.goods().categories(l).contains(category)) && (v.filter == null || v.filter.test(l))).sorted(v.sort.order).toList();
    }

    /** The chosen one of a list, and all others. */
    private String choices(String path, List<String> keys, int chosen) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            out.add(icons().line(i == chosen ? "gui.lines.chosen" : "gui.lines.other", "name", plugin.messages().raw(path + "." + keys.get(i), keys.get(i))));
        }
        return String.join("\n", out);
    }

    private void show(Player viewer) {
        View v = view(viewer);
        int pages = pages(list(viewer, v).size());
        v.page = Math.max(0, Math.min(v.page, pages - 1));
        int page = v.page;
        // the title of an open window cannot change, so another number of pages is seen with the next click
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, v.bids ? "main-bids" : "main", "page", String.valueOf(page + 1), "pages", String.valueOf(pages)), 6, true, m -> {
            List<Lot> all = list(viewer, v);
            int first = page * SIZE;
            for (int i = 0; i < SIZE && first + i < all.size(); i++) {
                Lot l = all.get(first + i);
                List<String> lines = new ArrayList<>(l.bids() ? plugin.bids().lines(viewer, l) : plugin.market().lines(viewer, l));
                m.put(i, Goods.withLines(plugin.goods().icon(l), viewer, lines), (p, t) -> {
                    if (l.bids()) {
                        plugin.bids().click(p, l, t);
                    } else {
                        plugin.market().click(p, l, t);
                    }
                });
            }
            icons().rest(m, viewer, "main", "bottom", Material.LIGHT_GRAY_STAINED_GLASS_PANE, SIZE);
            UUID me = viewer.getUniqueId();
            button(m, viewer, "main", "own", 45, Material.ENDER_CHEST, (p, t) -> own(p), "n", String.valueOf(own(me).size()), "max", String.valueOf(plugin.limits().lots(viewer)));
            button(m, viewer, "main", "box", 46, Material.CHEST, (p, t) -> box(p), "n", String.valueOf(plugin.desk().box(me).size()));
            button(m, viewer, "main", "refresh", 47, Material.EMERALD, (p, t) -> {
                plugin.sound(p, "refresh");
                plugin.desk().poll();
                show(p);
            });
            button(m, viewer, "main", "previous", 48, Material.GRAY_DYE, page == 0 ? null : (p, t) -> turn(p, page - 1, "page"));
            button(m, viewer, "main", v.bids ? "to-market" : "to-bids", 49, Material.NETHER_STAR, (p, t) -> {
                v.bids = !v.bids;
                turn(p, 0, "mode");
            });
            button(m, viewer, "main", "next", 50, Material.LIME_DYE, first + SIZE >= all.size() ? null : (p, t) -> turn(p, page + 1, "page"));
            button(m, viewer, "main", v.bids ? "help-bids" : "help", 51, Material.PAPER, (p, t) -> plugin.sound(p, "help"));
            Sort[] sorts = Sort.values();
            button(m, viewer, "main", "sort", 52, Material.HOPPER, (p, t) -> {
                v.sort = sorts[Math.floorMod(v.sort.ordinal() + (t.isRightClick() ? -1 : 1), sorts.length)];
                turn(p, 0, "sort");
            }, "list", choices("sorts", java.util.Arrays.stream(sorts).map(Sort::key).toList(), v.sort.ordinal()));
            List<String> categories = new ArrayList<>(plugin.goods().categories());
            int n = categories.size() + 1;
            categories.add(0, "all");
            button(m, viewer, "main", "category", 53, Material.CHEST_MINECART, (p, t) -> {
                v.category = Math.floorMod(v.category + 1 + (t.isRightClick() ? -1 : 1), n) - 1;
                turn(p, 0, "category");
            }, "list", choices("categories", categories, v.category + 1));
        }));
    }

    private static int pages(int n) {
        return Math.max(1, (n + SIZE - 1) / SIZE);
    }

    private void turn(Player p, int page, String sound) {
        view(p).page = page;
        plugin.sound(p, sound);
        show(p);
    }

    // ---------------------------------------------------------------- his own things

    private List<Lot> own(UUID who) {
        long now = System.currentTimeMillis();
        return plugin.desk().lots().stream().filter(l -> l.seller().equals(who) && l.ends() > now).sorted(Sort.NEW.order).toList();
    }

    /** One of the two lists: pages, a book, a way back. */
    private void list(Menu m, Player viewer, String menu, int page, int n, IntConsumer turn, Icon icon) {
        for (int i = 0; i < SIZE && page * SIZE + i < n; i++) {
            icon.put(m, i, page * SIZE + i);
        }
        icons().rest(m, viewer, menu, "bottom", Material.LIGHT_GRAY_STAINED_GLASS_PANE, SIZE);
        button(m, viewer, menu, "back", 45, Material.ARROW, (p, t) -> {
            plugin.sound(p, "back");
            again(p);
        });
        button(m, viewer, menu, "previous", 48, Material.GRAY_DYE, page == 0 ? null : (p, t) -> turn.accept(page - 1));
        button(m, viewer, menu, "next", 50, Material.LIME_DYE, (page + 1) * SIZE >= n ? null : (p, t) -> turn.accept(page + 1));
        button(m, viewer, menu, "book", 53, Material.BOOK, null);
    }

    private interface Icon {
        void put(Menu m, int slot, int index);
    }

    public void own(Player viewer) {
        own(viewer, 0);
    }

    private void own(Player viewer, int wanted) {
        UUID me = viewer.getUniqueId();
        int page = Math.max(0, Math.min(wanted, pages(own(me).size()) - 1));
        plugin.sound(viewer, wanted == 0 ? "own" : "page");
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "own", "page", String.valueOf(page + 1), "pages", String.valueOf(pages(own(me).size()))), 6, true, m -> {
            List<Lot> all = own(me);
            list(m, viewer, "own", page, all.size(), n -> own(viewer, n), (menu, slot, i) -> {
                Lot l = all.get(i);
                List<String> lines = icons().lines(l.bids() ? l.top() == null ? "gui.own.bids" : "gui.own.bids-taken" : "gui.own.lot", "price", plugin.money(l.now()), "left", plugin.left(l.ends() - System.currentTimeMillis()),
                        "player", l.top() == null ? "" : l.top().name());
                menu.put(slot, Goods.withLines(plugin.goods().icon(l), viewer, lines), (p, t) -> plugin.desk().off(me, l.id()));
            });
        }));
    }

    public void box(Player viewer) {
        box(viewer, 0);
    }

    private void box(Player viewer, int wanted) {
        UUID me = viewer.getUniqueId();
        int page = Math.max(0, Math.min(wanted, pages(plugin.desk().box(me).size()) - 1));
        plugin.sound(viewer, wanted == 0 ? "box" : "page");
        plugin.menuListener().open(viewer, new Menu(icons().title(viewer, "box", "page", String.valueOf(page + 1), "pages", String.valueOf(pages(plugin.desk().box(me).size()))), 6, true, m -> {
            List<Store.Box> all = plugin.desk().box(me);
            list(m, viewer, "box", page, all.size(), n -> box(viewer, n), (menu, slot, i) -> {
                Store.Box b = all.get(i);
                List<String> lines = icons().lines(b.kind() == Store.Kind.EXPIRED ? b.until() == 0 ? "gui.box.expired-stays" : "gui.box.expired" : "gui.box.paid", "left", b.until() == 0 ? "" : plugin.left(b.until() - System.currentTimeMillis()));
                menu.put(slot, Goods.withLines(plugin.goods().icon(b), viewer, lines), (p, t) -> plugin.desk().take(me, b.id(), false));
            });
        }));
    }
}
