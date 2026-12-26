package me.tearsmilk.kitfy.gui;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.economy.Economy;
import me.tearsmilk.kitfy.kit.Claims;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.kit.Version;
import me.tearsmilk.kitfy.util.Messages;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The menus of the players: categories, the kits of one, and what is in a kit. */
public final class Menus {

    /** Kits stand inside of a frame. */
    private static final int[] INNER = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    private final KitFyPlugin plugin;

    public Menus(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Whether the player gets to see this kit in lists. */
    public static boolean visible(Player p, Kit k) {
        return k.enabled && k.version != null && (!k.hidden || k.may(p));
    }

    /** Kits by category, the categories of config.yml first and in its order. */
    static Map<String, List<Kit>> sorted(ConfigurationSection categories, Iterable<Kit> kits) {
        Map<String, List<Kit>> out = new LinkedHashMap<>();
        for (String id : categories == null ? new ArrayList<String>() : new ArrayList<>(categories.getKeys(false))) {
            out.put(id, new ArrayList<>());
        }
        kits.forEach(k -> out.computeIfAbsent(k.category, x -> new ArrayList<>()).add(k));
        out.values().removeIf(List::isEmpty);
        return out;
    }

    private Map<String, List<Kit>> categories(Player p) {
        List<Kit> mine = new ArrayList<>();
        plugin.kits().all().stream().filter(k -> visible(p, k)).forEach(mine::add);
        return sorted(plugin.getConfig().getConfigurationSection("categories"), mine);
    }

    public String category(String id) {
        String own = plugin.getConfig().getString("categories." + id + ".name", "");
        return own.isEmpty() ? plugin.messages().raw("categories." + id, id) : own;
    }

    /** Without a default of its own: a file of the first days does not know all categories, the jar does. */
    private String icon(String category) {
        String icon = plugin.getConfig().getString("categories." + category + ".icon");
        return icon == null ? "" : icon;
    }

    private boolean may(Player p) {
        String no = !p.hasPermission("kitfy.use") ? "general.no-permission" : !plugin.kits().ready() ? "kit.loading" : null;
        if (no != null) {
            plugin.messages().send(p, no);
        }
        return no == null;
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

    /** What every page has at the bottom. */
    private void bottom(Menu m, Player p, String menu) {
        Economy e = plugin.economy().resolve("");
        double balance = e == null ? 0 : e.balance(p);
        long now = Clock.now();
        long can = plugin.kits().all().stream().filter(k -> visible(p, k) && plugin.claims().why(p, k) == null && plugin.desk().look(p.getUniqueId(), k.rules, now).no == null).count();
        button(m, p, menu, "me", 47, Material.EMERALD, null, "balance", plugin.money(e, Double.isNaN(balance) ? 0 : balance), "count", String.valueOf(can));
        int waiting = plugin.desk().waiting(p.getUniqueId());
        button(m, p, menu, waiting > 0 ? "box" : "box-empty", 49, waiting > 0 ? Material.CHEST_MINECART : Material.MINECART, (pl, t) -> plugin.claims().box(pl), "count", String.valueOf(waiting));
        if (p.hasPermission("kitfy.admin")) {
            button(m, p, menu, "admin", 51, Material.COMPARATOR, (pl, t) -> plugin.adminMenu().open(pl));
        }
    }

    // ---------------------------------------------------------------- the main page

    public void open(Player p) {
        if (!may(p)) {
            return;
        }
        Map<String, List<Kit>> all = categories(p);
        if (all.size() == 1 && plugin.getConfig().getBoolean("menu.skip-single-category", true)) {
            open(p, all.keySet().iterator().next());
            return;
        }
        int[] page = {0};
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "main"), 6, true, m -> drawMain(m, p, page)));
    }

    private void drawMain(Menu m, Player p, int[] page) {
        frame(m, p);
        Map<String, List<Kit>> all = categories(p);
        List<String> ids = new ArrayList<>(all.keySet());
        int[] own = plugin.icons().tiles();
        int per = own.length > 0 ? own.length : Tiles.MOST;
        int pages = Math.max(1, (ids.size() + per - 1) / per);
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        ids = ids.subList(page[0] * per, Math.min(ids.size(), (page[0] + 1) * per));
        int[] slots = own.length > 0 ? own : Tiles.slots(ids.size());
        long now = Clock.now();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            long can = all.get(id).stream().filter(k -> plugin.claims().why(p, k) == null && plugin.desk().look(p.getUniqueId(), k.rules, now).no == null).count();
            ItemStack icon = plugin.icons().item(Icons.ref(icon(id), Material.CHEST), p, "main", "category", "name", category(id),
                    "count", String.valueOf(all.get(id).size()), "ready", can == 0 ? "" : plugin.icons().line("gui.main.ready-line", "ready", String.valueOf(can)));
            m.put(slots[i], can > 0 ? Icons.glow(icon) : icon, (pl, t) -> open(pl, id));
        }
        if (ids.isEmpty()) {
            button(m, p, "main", "empty", 22, Material.BARRIER, null);
        }
        pages(m, p, "main", page, pages);
        bottom(m, p, "main");
    }

    private void pages(Menu m, Player p, String menu, int[] page, int pages) {
        String[] numbers = {"page", String.valueOf(page[0] + 1), "pages", String.valueOf(pages)};
        if (page[0] > 0) {
            button(m, p, menu, "previous", 48, Material.ARROW, (pl, t) -> page[0]--, numbers);
        }
        if (page[0] < pages - 1) {
            button(m, p, menu, "next", 50, Material.ARROW, (pl, t) -> page[0]++, numbers);
        }
    }

    // ---------------------------------------------------------------- the kits of a category

    public void open(Player p, String category) {
        if (!may(p)) {
            return;
        }
        String id = categories(p).keySet().stream().filter(c -> c.equalsIgnoreCase(category)).findFirst().orElse(null);
        if (id == null) {
            plugin.messages().send(p, "kit.none");
            return;
        }
        int[] page = {0};
        String title = plugin.icons().title(p, "kits", "category", ChatColor.stripColor(Messages.format(p, category(id))));
        plugin.menuListener().open(p, new Menu(title, 6, true, m -> drawKits(m, p, id, page)));
    }

    private void drawKits(Menu m, Player p, String category, int[] page) {
        frame(m, p);
        Map<String, List<Kit>> all = categories(p);
        List<Kit> kits = all.getOrDefault(category, new ArrayList<>());
        int pages = Math.max(1, (kits.size() + INNER.length - 1) / INNER.length);
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        // up to one page of tiles is centred like the categories
        int[] slots = kits.size() <= Tiles.MOST ? Tiles.slots(kits.size()) : INNER;
        for (int i = 0; i < slots.length && page[0] * INNER.length + i < kits.size(); i++) {
            Kit k = kits.get(page[0] * INNER.length + i);
            m.put(slots[i], icon(p, k), (pl, type) -> {
                if (type.isRightClick()) {
                    preview(pl, k.id);
                } else if (type.isShiftClick()) {
                    plugin.claims().claim(pl, plugin.kits().get(k.id), "buy");
                } else {
                    plugin.claims().claim(pl, plugin.kits().get(k.id), "kit");
                }
            });
        }
        if (kits.isEmpty()) {
            button(m, p, "main", "empty", 22, Material.BARRIER, null);
        }
        if (all.size() > 1 || !plugin.getConfig().getBoolean("menu.skip-single-category", true)) {
            button(m, p, "kits", "back", 45, Material.ARROW, (pl, t) -> open(pl));
        }
        pages(m, p, "kits", page, pages);
        bottom(m, p, "kits");
    }

    /** What the kit looks like in a list. */
    ItemStack look(Kit k) {
        if (!k.icon.isEmpty()) {
            return Icons.ref(k.icon, Material.CHEST);
        }
        for (Version.Entry e : k.version == null ? new ArrayList<Version.Entry>() : k.version.entries) {
            ItemStack item = e.item();
            if (item != null) {
                return new ItemStack(item.getType());
            }
        }
        return new ItemStack(Material.CHEST);
    }

    private ItemStack icon(Player p, Kit k) {
        Icons icons = plugin.icons();
        String no = plugin.claims().why(p, k);
        Desk.Answer a = plugin.desk().look(p.getUniqueId(), k.rules, Clock.now());
        boolean free = p.hasPermission("kitfy.bypass.cooldown");
        String state;
        if (no != null) {
            state = icons.line(no.equals("kit.no-permission") ? "gui.kits.locked" : no.equals("kit.playtime") ? "gui.kits.playtime" : "gui.kits.closed",
                    "time", plugin.time(Math.max(0, k.playtime - Claims.played(p)) * 1000));
        } else if (a.no != null && !free) {
            state = icons.line(a.no == Desk.No.ONCE ? "gui.kits.once" : a.no == Desk.No.LIMIT ? "gui.kits.limit" : "gui.kits.wait", "time", plugin.time(a.wait));
        } else {
            state = icons.line("gui.kits.ready");
        }
        Economy e = k.price > 0 || k.bundle.sell ? plugin.economy().resolve(k.currency) : null;
        int stacks = 0;
        for (Version.Entry x : k.version.entries) {
            stacks += x.item() == null ? 0 : 1;
        }
        StringBuilder text = new StringBuilder();
        k.description.forEach(line -> text.append(icons.line("gui.kits.description-line", "line", line)).append('\n'));
        ItemStack icon = icons.item(look(k), p, "kits", "kit", "name", plugin.name(k), "state", state, "description", text.toString(), "count", String.valueOf(stacks),
                "price", k.price > 0 ? icons.line("gui.kits.price-line", "price", plugin.money(e, k.price)) : "",
                "cooldown", k.rules.once ? icons.line("gui.kits.once-line") : k.rules.cooldown > 0 ? icons.line("gui.kits.cooldown-line", "time", plugin.time(k.rules.cooldown)) : "",
                "bundle", k.bundle.sell ? icons.line("gui.kits.bundle-line", "price", plugin.money(e, k.bundle.price)) : "");
        return no == null && (a.no == null || free) ? Icons.glow(icon) : icon;
    }

    // ---------------------------------------------------------------- what is in it

    /** @param id a kit, or "?name" for a list of kits by chance */
    public void preview(Player p, String id) {
        if (id.startsWith("?")) {
            mystery(p, id.substring(1));
            return;
        }
        Kit k = plugin.kits().get(id);
        if (!p.hasPermission("kitfy.preview") || k == null || k.version == null || !k.enabled && !p.hasPermission("kitfy.admin")) {
            plugin.messages().send(p, p.hasPermission("kitfy.preview") ? "kit.unknown" : "general.no-permission");
            return;
        }
        String title = plugin.icons().title(p, "preview", "name", ChatColor.stripColor(Messages.format(p, plugin.name(k))));
        plugin.menuListener().open(p, new Menu(title, 6, false, m -> {
            plugin.icons().fill(m, p, "filler", 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53);
            for (Map.Entry<Integer, ItemStack> e : places(k.version).entrySet()) {
                m.put(e.getKey(), e.getValue(), null);
            }
            button(m, p, "preview", "back", 45, Material.ARROW, (pl, t) -> open(pl, k.category));
            if (visible(p, k)) {
                button(m, p, "preview", "claim", 49, Material.LIME_DYE, (pl, t) -> plugin.claims().claim(pl, plugin.kits().get(k.id), "kit"));
            }
        }));
    }

    /** Slots of the menu: the three rows of the inventory, the hotbar below, then boots to helmet and the off hand. */
    static int place(int slot) {
        return slot >= 9 && slot < 36 ? slot - 9 : slot >= 0 && slot < 9 ? slot + 27 : slot;
    }

    private static Map<Integer, ItemStack> places(Version v) {
        Map<Integer, ItemStack> out = new LinkedHashMap<>();
        List<ItemStack> rest = new ArrayList<>();
        for (Version.Entry e : v.entries) {
            ItemStack item = e.item();
            if (item != null && (e.slot < 0 || e.slot > 40 || out.putIfAbsent(place(e.slot), item) != null)) {
                rest.add(item);
            }
        }
        for (int i = 0; i < 45 && !rest.isEmpty(); i++) {
            if (!out.containsKey(i)) {
                out.put(i, rest.remove(0));
            }
        }
        return out;
    }

    private void mystery(Player p, String list) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("mystery." + list + ".kits");
        Map<Kit, Double> kits = new LinkedHashMap<>();
        for (String id : s == null ? new ArrayList<String>() : new ArrayList<>(s.getKeys(false))) {
            Kit k = plugin.kits().get(id);
            if (k != null && k.version != null && s.getDouble(id) > 0) {
                kits.put(k, s.getDouble(id));
            }
        }
        if (kits.isEmpty()) {
            plugin.messages().send(p, "kit.unknown");
            return;
        }
        double all = kits.values().stream().mapToDouble(Double::doubleValue).sum();
        plugin.menuListener().open(p, new Menu(plugin.icons().title(p, "mystery"), 6, false, m -> {
            frame(m, p);
            int i = 0;
            int[] slots = kits.size() <= Tiles.MOST ? Tiles.slots(kits.size()) : INNER;
            for (Map.Entry<Kit, Double> e : kits.entrySet()) {
                if (i < slots.length) {
                    m.put(slots[i++], plugin.icons().item(look(e.getKey()), p, "mystery", "kit", "name", plugin.name(e.getKey()), "chance", KitFyPlugin.number(e.getValue() * 100 / all)),
                            (pl, t) -> preview(pl, e.getKey().id));
                }
            }
        }));
    }

    /** The names of kits a player sees, for the chat. */
    public List<Kit> list(Player p) {
        List<Kit> out = new ArrayList<>();
        plugin.kits().all().stream().filter(k -> p == null ? k.version != null : visible(p, k)).forEach(out::add);
        return out;
    }

}
