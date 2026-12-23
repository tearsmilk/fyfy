package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.economy.Economy;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Phase;
import me.tearsmilk.eventyfy.event.Score;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.loot.Claim;
import me.tearsmilk.eventyfy.loot.LootTable;
import me.tearsmilk.eventyfy.loot.Seeds;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Menus for players. Each method draws one screen on the thread of the player; a click does something and draws again. */
public final class Menus {

    static final int PAGE = 28;
    private static final ThreadPoolExecutor FACES = faces();

    final EventyFyPlugin plugin;
    final Icons icons;
    final MenuListener listener;
    private final Shop shop;
    private final LootEditor editor;

    Menus(EventyFyPlugin plugin, Icons icons, MenuListener listener, Shop shop) {
        this.plugin = plugin;
        this.icons = icons;
        this.listener = listener;
        this.shop = shop;
        this.editor = new LootEditor(this);
    }

    public LootEditor editor() {
        return editor;
    }

    String text(String path, String... values) {
        return plugin.messages().get(path, values);
    }

    /** A menu that looks different for each event: "shop", for the tree "shop.tree". The same name in menus.yml and in the texts under gui. */
    static String menu(String name, EventType event) {
        return event == null || event == EventType.VOLCANO ? name : name + "." + event.key();
    }

    static String[] with(String[] base, String... extra) {
        String[] out = new String[base.length + extra.length];
        System.arraycopy(base, 0, out, 0, base.length);
        System.arraycopy(extra, 0, out, base.length, extra.length);
        return out;
    }

    /** Slots for a few icons inside the frame, split evenly over the lines and centred. */
    static int[] spread(int count, int lines, int firstRow) {
        String[] columns = {"", "4", "35", "246", "1357", "23456", "123567", "1234567"};
        int[] out = new int[count];
        int n = 0;
        for (int line = 0; line < lines; line++) {
            int here = count / lines + (line < count % lines ? 1 : 0);
            for (char column : columns[here].toCharArray()) {
                out[n++] = (firstRow + line) * 9 + column - '0';
            }
        }
        return out;
    }

    static int lines(int count) {
        return Math.max(1, Math.min(4, (count + 6) / 7));
    }

    /** One line in the middle row, more lines from the top. */
    private static int[] middle(int count, int rows) {
        int lines = count > 4 && count < 8 ? 2 : lines(count);
        int first = Math.max(1, (rows - lines) / 2);
        return spread(count, lines, first);
    }

    interface Page {
        void open(int page);
    }

    void pages(Player p, Menu menu, int page, int items, Page to) {
        int bottom = menu.size() - 9;
        if (page > 0) {
            menu.put(bottom, icons.button(p, "common", "previous", Material.ARROW), (pl, c) -> to.open(page - 1));
        }
        if (items > (page + 1) * PAGE) {
            menu.put(bottom + 8, icons.button(p, "common", "next", Material.ARROW), (pl, c) -> to.open(page + 1));
        }
    }

    void back(Player p, Menu menu, Runnable to) {
        menu.put(menu.size() - 8, icons.button(p, "common", "back", Material.ARROW), (pl, c) -> to.run());
    }

    /** Draw again after something slow, unless the player has gone elsewhere. */
    void again(Player p, Menu menu, Runnable draw) {
        if (listener.shows(p, menu)) {
            draw.run();
        }
    }

    /**
     * Puts a head and gives it the face of the player a moment later. Old servers (1.16) ask the skin service over the
     * network on the calling thread when a head without a skin is turned into a server item, so that is done aside.
     */
    private void face(Player viewer, Menu menu, int slot, ItemStack item, OfflinePlayer owner) {
        menu.put(slot, item, null);
        if (!(item.getItemMeta() instanceof SkullMeta)) {
            return;
        }
        ItemStack copy = item.clone();
        FACES.execute(() -> {
            try {
                SkullMeta meta = (SkullMeta) copy.getItemMeta();
                meta.setOwningPlayer(owner);
                copy.setItemMeta(meta);
                ItemStack ready = (ItemStack) Class.forName(Bukkit.getServer().getClass().getPackage().getName() + ".inventory.CraftItemStack")
                        .getMethod("asCraftCopy", ItemStack.class).invoke(null, copy);
                if (plugin.isEnabled()) {
                    plugin.sched().entity(viewer, () -> menu.put(slot, ready, null));
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                plugin.getLogger().fine("No face for a head: " + e);
            }
        });
    }

    private static ThreadPoolExecutor faces() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100), task -> {
            Thread thread = new Thread(task, "EventyFy faces");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.DiscardPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private String[] me(Player p) {
        Economy e = shop.economy("default");
        Stats s = plugin.stats();
        Messages m = plugin.messages();
        List<String> out = new ArrayList<>();
        Collections.addAll(out, "player", p.getName(), "balance", e == null ? "-" : shop.money(e, e.balance(p)),
                "rewards", String.valueOf(plugin.loot().claims().count(p.getUniqueId())));
        for (Stats.Stat stat : Stats.Stat.values()) {
            Collections.addAll(out, stat.key(), stat == Stats.Stat.MONEY ? shop.money(e, s.get(p.getUniqueId(), stat)) : m.number(s.get(p.getUniqueId(), stat)));
        }
        return out.toArray(new String[0]);
    }

    private void head(Player p, Menu menu, int slot) {
        face(p, menu, slot, icons.button(p, "common", "me", Material.PLAYER_HEAD, me(p)), p);
    }

    // ---------------------------------------------------------------- main

    /** What goes on now, in one line: for the menu, holograms and %eventyfy_state%. */
    String state() {
        Volcano v = plugin.volcanoes().current();
        if (v != null && v.phase() != Phase.SEARCHING && v.phase() != Phase.OVER) {
            return Messages.shared(plugin.messages().raw(v.kind == null ? null : v.kind.event, "state." + v.phase().key(), ""), plugin.volcanoes().values(v));
        }
        long next = plugin.cycle().nextIn();
        return plugin.cycle().waiting() ? text("state.waiting", "count", String.valueOf(plugin.getConfig().getInt("schedule.min-players")))
                : next >= 0 ? text("state.next", "time", plugin.messages().time(next)) : text("state.none");
    }

    public void main(Player player) {
        String[] me = me(player);
        Menu menu = icons.menu(player, "main", 5);
        Volcano v = plugin.volcanoes().current();
        if (v != null && v.place() != null && v.phase() != Phase.OVER) {
            Score.Row mine = v.score.of(player.getUniqueId());
            List<Score.Row> top = v.score.top();
            boolean tp = plugin.teleports().open(v) && player.hasPermission("eventyfy.tp");
            String[] values = plugin.volcanoes().values(v);
            for (int i = 0; i < values.length; i += 2) {
                if (values[i].equals("time") && v.secondsLeft() == 0) {
                    values[i + 1] = ""; // this phase has no clock, the line is left out
                }
            }
            ItemStack icon = icons.text(Icons.look(v.kind.icon, Material.MAGMA_BLOCK), player, "main", "active", with(values,
                    "state", state(), "loot", String.valueOf(mine == null ? 0 : mine.loot),
                    "leader", top.isEmpty() ? "" : plugin.messages().raw("gui.main.active.leader", "").replace("{name}", top.get(0).name).replace("{loot}", String.valueOf(top.get(0).loot)),
                    "action", plugin.messages().plain(tp ? "gui.main.active.go" : "gui.main.active.stay")));
            menu.put(4, Icons.glow(icon), (p, c) -> {
                if (tp) {
                    p.closeInventory();
                    plugin.teleports().request(p);
                } else {
                    main(p);
                }
            });
        } else {
            menu.put(4, icons.button(player, "main", "quiet", Material.CLOCK, "state", state()), (p, c) -> main(p));
        }
        boolean volcanoes = has(EventType.VOLCANO);
        boolean trees = has(EventType.TREE);
        int[] slots = spread((volcanoes ? 1 : 0) + (trees ? 1 : 0) + (shop.open() ? 1 : 0), 1, 2);
        int n = 0;
        if (volcanoes) {
            menu.put(slots[n++], icons.button(player, "main", "catalog", Material.MAGMA_BLOCK, "count", count(EventType.VOLCANO)), (p, c) -> catalog(p, EventType.VOLCANO, 0));
        }
        if (shop.open()) {
            menu.put(slots[n++], icons.button(player, "main", "shop", Material.FIRE_CHARGE, me), (p, c) -> shop(p, null, 0));
        }
        if (trees) {
            menu.put(slots[n], icons.button(player, "main", "trees", Material.SPRUCE_SAPLING, "count", count(EventType.TREE)), (p, c) -> catalog(p, EventType.TREE, 0));
        }
        menu.put(30, icons.button(player, "main", "top", Material.GOLDEN_HELMET, me), (p, c) -> top(p, Stats.Stat.LOOT));
        ItemStack chest = icons.button(player, "main", "rewards", Material.CHEST, me);
        menu.put(32, plugin.loot().claims().count(player.getUniqueId()) > 0 ? Icons.glow(chest) : chest, (p, c) -> rewards(p, 0));
        head(player, menu, 40);
        if (player.hasPermission("eventyfy.admin")) {
            menu.put(43, icons.button(player, "main", "loot", Material.COMPARATOR), (p, c) -> editor.tables(p, 0));
        }
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- the catalogue

    boolean has(EventType event) {
        return plugin.kinds().events().contains(event);
    }

    private String count(EventType event) {
        return String.valueOf(plugin.kinds().all(event).size());
    }

    private String[] values(VolcanoKind k) {
        Seeds.Seed seed = plugin.loot().seeds().get(k.id);
        return new String[] {"kind", k.name, "id", k.id, "lore", String.join("\n", k.lore),
                "width", String.valueOf(k.mountain.reach() * 2 + 1), "height", String.valueOf(k.mountain.height()), "waves", waves(k),
                "price", seed == null || !seed.sold || !shop.open() ? text("shop.not-for-sale") : shop.price(seed)};
    }

    /** Empty = the line is left out. */
    private static String waves(VolcanoKind k) {
        return k.eruption != null ? String.valueOf(k.eruption.waves) : "";
    }

    public void catalog(Player player, EventType event, int page) {
        List<VolcanoKind> all = new ArrayList<>(plugin.kinds().all(event));
        int here = Math.max(0, Math.min(PAGE, all.size() - page * PAGE));
        int rows = lines(here) > 3 ? 6 : 5;
        Menu menu = icons.menu(player, menu("catalog", event), rows);
        int[] slots = middle(here, rows);
        for (int i = 0; i < here; i++) {
            VolcanoKind k = all.get(page * PAGE + i);
            menu.put(slots[i], icons.text(Icons.look(k.icon, Material.MAGMA_BLOCK), player, menu("catalog", event), "kind", values(k)), (p, c) -> kind(p, k.id, 0));
        }
        pages(player, menu, page, all.size(), n -> catalog(player, event, n));
        back(player, menu, () -> main(player));
        listener.open(player, menu);
    }

    /** One kind: what it is, all it can throw out, its heart and its seed. */
    public void kind(Player player, String id, int page) {
        VolcanoKind k = plugin.kinds().get(id);
        if (k == null) { // removed by a reload while the menu was open
            main(player);
            return;
        }
        Menu menu = icons.menu(player, menu("kind", k.event), 6, values(k));
        menu.put(4, icons.text(Icons.look(k.icon, Material.MAGMA_BLOCK), player, menu("kind", k.event), "info", values(k)), null);
        List<ItemStack> drops = new ArrayList<>();
        for (Source s : Source.of(plugin, k)) {
            drops(drops, player, s.table, s.line);
        }
        int here = Math.max(0, Math.min(PAGE, drops.size() - page * PAGE));
        for (int i = 0; i < here; i++) {
            menu.put(10 + i / 7 * 9 + i % 7, drops.get(page * PAGE + i), null);
        }
        pages(player, menu, page, drops.size(), n -> kind(player, id, n));
        back(player, menu, () -> catalog(player, k.event, 0));
        Seeds.Seed seed = plugin.loot().seeds().get(k.id);
        if (seed != null && seed.sold && shop.open()) {
            menu.put(menu.size() - 5, sale(player, seed, false), (p, c) -> shop.buy(p, seed.id, () -> again(p, menu, () -> kind(p, id, page))));
        }
        listener.open(player, menu);
    }

    private void drops(List<ItemStack> to, Player player, String table, String from) {
        LootTable t = plugin.loot().tables().get(table);
        if (t == null) {
            return;
        }
        List<Map.Entry<LootTable.Entry, Double>> all = new ArrayList<>(t.all(plugin.loot().tables()::get).entrySet());
        all.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        for (Map.Entry<LootTable.Entry, Double> e : all) {
            LootTable.Entry x = e.getKey();
            if (x.command != null && x.label.isEmpty()) {
                continue; // nothing to tell the players about it
            }
            if (x.item != null && plugin.loot().tables().icon(x).getType() == Material.BARRIER) {
                continue; // this server does not know the item
            }
            to.add(Icons.more(entry(player, x), Collections.singletonList(Messages.format(null, from, "percent", percent(e.getValue())))));
        }
    }

    static String percent(double part) {
        double p = part * 100;
        String s = String.format(java.util.Locale.ROOT, p >= 10 ? "%.0f" : p >= 0.1 ? "%.1f" : "%.2f", p);
        return s.contains(".") ? s.replaceAll("\\.?0+$", "") : s;
    }

    /** How one line of a list of loot looks: the item with everything on it, money, or the text of a command. */
    ItemStack entry(Player player, LootTable.Entry x) {
        ItemStack item = plugin.loot().tables().icon(x);
        if (x.money != null) {
            Economy e = shop.economy(x.currency);
            String sum = x.money[0] == x.money[1] ? shop.money(e, x.money[0]) : shop.money(e, x.money[0]) + " &7- &e" + shop.money(e, x.money[1]);
            return icons.text(item, player, "kind", "money", "money", x.label.isEmpty() ? sum : x.label);
        }
        if (x.command != null) {
            return icons.text(item, player, "kind", "special", "what", x.label.isEmpty() ? "/" + x.command : x.label);
        }
        List<String> lore = new ArrayList<>();
        if (x.max > 1) {
            lore.add(text("gui.kind.amount", "amount", x.min == x.max ? String.valueOf(x.min) : x.min + "-" + x.max));
        }
        if (x.rare) {
            lore.add(text("gui.kind.rare"));
        }
        return Icons.more(item, lore);
    }

    // ---------------------------------------------------------------- the shop

    /** A seed with its price and what is missing. */
    private ItemStack sale(Player player, Seeds.Seed seed, boolean more) {
        Economy e = shop.economy(seed.currency);
        double price = shop.price(seed, e);
        double have = e == null ? 0 : e.balance(player);
        String action = e == null ? plugin.messages().plain("shop.no-economy") : have >= price ? plugin.messages().plain("gui.shop.can-buy")
                : plugin.messages().plain("gui.shop.too-expensive").replace("{missing}", shop.money(e, price - have));
        if (seed.kind != null) {
            return icons.text(Icons.look(seed.kind.icon, Material.MAGMA_BLOCK), player, "shop", "seed", "seed", shop.name(seed),
                    "lore", String.join("\n", seed.kind.lore), "price", shop.money(e, price), "action", action,
                    "more", more ? plugin.messages().plain("gui.shop.more") : "");
        }
        String[] values = {"seed", shop.name(seed), "price", shop.money(e, price), "action", action};
        EventType event = shop.event(seed);
        if (event == null) { // any event
            return icons.button(player, "shop", "both", Material.FIREWORK_ROCKET, values);
        }
        ItemStack icon = icons.button(player, menu("shop", event), "random", Material.FIRE_CHARGE);
        return icons.text(icon, player, menu("shop", event), "any", values);
    }

/** @param event whose seeds; null = of the event that goes on now, or the first one that has seeds on sale */
    public void shop(Player player, EventType event, int page) {
        if (!shop.open()) {
            main(player);
            return;
        }
        List<EventType> tabs = shop.events();
        if (!tabs.contains(event)) {
            Volcano now = plugin.volcanoes().current();
            EventType wanted = now == null || now.kind == null ? null : now.kind.event;
            if (tabs.isEmpty() || tabs.contains(wanted)) {
                event = tabs.isEmpty() ? EventType.VOLCANO : wanted;
            } else {
                event = tabs.get(0);
            }
        }
        shopOf(player, event, tabs, page);
    }

    private void shopOf(Player player, EventType event, List<EventType> tabs, int page) {
        List<Seeds.Seed> all = shop.seeds(event);
        int here = Math.max(0, Math.min(PAGE, all.size() - page * PAGE));
        int rows = lines(here) > 3 ? 6 : 5;
        Menu menu = icons.menu(player, menu("shop", event), rows);
        if (tabs.size() > 1) {
            menu.put(2, tab(icons.button(player, "shop", "tab-volcano", Material.MAGMA_BLOCK, action(event == EventType.VOLCANO)), event == EventType.VOLCANO),
                    (p, c) -> shop(p, EventType.VOLCANO, 0));
            menu.put(6, tab(icons.button(player, "shop", "tab-tree", Material.SPRUCE_SAPLING, action(event == EventType.TREE)), event == EventType.TREE),
                    (p, c) -> shop(p, EventType.TREE, 0));
        }
        Seeds.Seed any = shop.random(event);
        if (any != null) {
            menu.put(4, sale(player, any, false), (p, c) -> shop.buy(p, any.id, () -> again(p, menu, () -> shop(p, event, page))));
        }
        Seeds.Seed both = tabs.size() > 1 ? shop.random(null) : null;
        if (both != null && both != any) {
            menu.put(menu.size() - 7, sale(player, both, false), (p, c) -> shop.buy(p, both.id, () -> again(p, menu, () -> shop(p, event, page))));
        }
        int[] slots = middle(here, rows);
        for (int i = 0; i < here; i++) {
            Seeds.Seed s = all.get(page * PAGE + i);
            menu.put(slots[i], sale(player, s, true), (p, c) -> {
                if (c.isRightClick()) {
                    kind(p, s.id, 0);
                } else {
                    shop.buy(p, s.id, () -> again(p, menu, () -> shop(p, event, page)));
                }
            });
        }
        pages(player, menu, page, all.size(), n -> shop(player, event, n));
        back(player, menu, () -> main(player));
        head(player, menu, menu.size() - 5);
        menu.put(menu.size() - 3, icons.button(player, "shop", "help", Material.BOOK), null);
        listener.open(player, menu);
    }

    private String[] action(boolean here) {
        return new String[] {"action", plugin.messages().plain(here ? "gui.shop.tab-here" : "gui.shop.tab-open")};
    }

    private static ItemStack tab(ItemStack item, boolean here) {
        return here ? Icons.glow(item) : item;
    }

    // ---------------------------------------------------------------- the best

    private static final Stats.Stat[] SHOWN = {Stats.Stat.LOOT, Stats.Stat.HEARTS, Stats.Stat.PRESENTS, Stats.Stat.BIG, Stats.Stat.WINS, Stats.Stat.KILLS, Stats.Stat.MONEY};
    private static final Material[] LOOKS = {Material.CHEST, Material.MAGMA_CREAM, Material.RED_SHULKER_BOX, Material.YELLOW_SHULKER_BOX, Material.GOLDEN_HELMET, Material.IRON_SWORD, Material.GOLD_INGOT};

    /** A number of a top as players read it. */
    String value(Stats.Stat stat, double value) {
        return stat == Stats.Stat.MONEY ? shop.money(shop.economy("default"), value) : plugin.messages().number(value);
    }

    public void top(Player player, Stats.Stat stat) {
        Menu menu = icons.menu(player, "top", 6, "stat", plugin.messages().plain("stats." + stat.key()));
        List<Stats.Row> all = plugin.stats().top(stat);
        int n = Math.min(PAGE, all.size());
        int[] slots = spread(n, lines(n), n <= 7 ? 2 : 1);
        for (int i = 0; i < n; i++) {
            Stats.Row r = all.get(i);
            ItemStack head = icons.button(player, "top", "player", Material.PLAYER_HEAD, "place", String.valueOf(i + 1), "player", r.name,
                    "stat", plugin.messages().plain("stats." + stat.key()), "value", value(stat, r.value));
            head.setAmount(i + 1);
            face(player, menu, slots[i], head, Bukkit.getOfflinePlayer(r.player));
        }
        if (n == 0) {
            menu.put(22, icons.button(player, "top", "nobody", Material.SKELETON_SKULL), null);
        }
        back(player, menu, () -> main(player));
        int slot = menu.size() - 7;
        for (int i = 0; i < SHOWN.length; i++) {
            Stats.Stat s = SHOWN[i];
            if (s == Stats.Stat.HEARTS && !has(EventType.VOLCANO) || (s == Stats.Stat.PRESENTS || s == Stats.Stat.BIG) && !has(EventType.TREE)) {
                continue; // this event does not come here
            }
            int place = plugin.stats().place(player.getUniqueId(), s);
            ItemStack b = icons.button(player, "top", s.key(), LOOKS[i], "place", place == 0 ? "-" : String.valueOf(place),
                    "value", value(s, plugin.stats().get(player.getUniqueId(), s)));
            menu.put(slot++, s == stat ? Icons.glow(b) : b, (p, c) -> top(p, s));
        }
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- the storage

    public void rewards(Player player, int page) {
        List<Claim> all = plugin.loot().claims().of(player.getUniqueId());
        if (page > 0 && page * PAGE >= all.size()) {
            rewards(player, page - 1);
            return;
        }
        Menu menu = icons.menu(player, "rewards", 6);
        int n = Math.min(PAGE, all.size() - page * PAGE);
        for (int i = 0; i < n; i++) {
            Claim claim = all.get(page * PAGE + i);
            menu.put(10 + i / 7 * 9 + i % 7, icon(player, claim), (p, c) -> {
                take(p, Collections.singletonList(claim));
                rewards(p, page);
            });
        }
        if (n <= 0) {
            menu.put(22, icons.button(player, "rewards", "empty", Material.MINECART), null);
        } else {
            menu.put(menu.size() - 5, icons.button(player, "rewards", "all", Material.HOPPER, "count", String.valueOf(all.size())), (p, c) -> {
                take(p, plugin.loot().claims().of(p.getUniqueId()));
                rewards(p, 0);
            });
        }
        pages(player, menu, page, all.size(), x -> rewards(player, x));
        back(player, menu, () -> main(player));
        listener.open(player, menu);
    }

    private ItemStack icon(Player player, Claim c) {
        String source = c.source.matches("[a-z.-]+") ? plugin.messages().raw(c.source, c.source) : c.source;
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("gui.rewards.item.lore")) {
            lore.add(Messages.format(player, line, "source", source, "ago", plugin.messages().time((System.currentTimeMillis() - c.since) / 1000)));
        }
        ItemStack item = c.kind == Claim.Kind.ITEM ? c.item() : null;
        if (item == null) {
            item = c.kind == Claim.Kind.MONEY ? icons.button(player, "rewards", "money", Material.GOLD_INGOT, "money", shop.money(shop.economy(c.currency), c.amount()))
                    : icons.button(player, "rewards", "special", Material.PAPER, "what", c.label.isEmpty() ? plugin.messages().plain("rewards.special") : c.label);
        }
        return Icons.more(item, lore);
    }

    /** Also for /volcano rewards take. */
    void take(Player p, List<Claim> which) {
        int left = plugin.loot().claims().take(p, which);
        if (left > 0) {
            plugin.messages().send(p, "rewards.full", "count", String.valueOf(left));
        }
    }
}
