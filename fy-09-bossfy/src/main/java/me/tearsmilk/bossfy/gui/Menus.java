package me.tearsmilk.bossfy.gui;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.boss.AbilitySlot;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.PhaseType;
import me.tearsmilk.bossfy.economy.Economy;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.service.Claim;
import me.tearsmilk.bossfy.service.Cores;
import me.tearsmilk.bossfy.service.Loot;
import me.tearsmilk.bossfy.service.ServiceModule;
import me.tearsmilk.bossfy.service.Stats;
import me.tearsmilk.bossfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** All menus. Each method draws one screen on the thread of the player; a click does something and draws again. */
public final class Menus {

    private static final int PAGE = 28;
    private static final ThreadPoolExecutor FACES = faces();

    private final BossFyPlugin plugin;
    private final ServiceModule service;
    private final Icons icons;
    private final MenuListener listener;

    public Menus(BossFyPlugin plugin, ServiceModule service, Icons icons, MenuListener listener) {
        this.plugin = plugin;
        this.service = service;
        this.icons = icons;
        this.listener = listener;
    }

    private String text(String path, String... values) {
        return plugin.messages().get(path, values);
    }

    private static String[] with(String[] base, String... extra) {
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

    private static int lines(int count) {
        return Math.max(1, Math.min(4, (count + 6) / 7));
    }

    private interface Page {
        void open(int page);
    }

    private void pages(Player p, Menu menu, int page, int items, Page to) {
        int bottom = menu.size() - 9;
        if (page > 0) {
            menu.put(bottom, icons.button(p, "common", "previous", Material.ARROW), (pl, c) -> to.open(page - 1));
        }
        if (items > (page + 1) * PAGE) {
            menu.put(bottom + 8, icons.button(p, "common", "next", Material.ARROW), (pl, c) -> to.open(page + 1));
        }
    }

    /** Back to the main menu, or the given screen. */
    private void back(Player p, Menu menu, Runnable to) {
        menu.put(menu.size() - 8, icons.button(p, "common", "back", Material.ARROW), (pl, c) -> to.run());
    }

    /**
     * Puts a head and gives it the face of the player a moment later. Old servers (1.16) ask the skin service over the
     * network on the calling thread when a head without a skin is turned into a server item, so that is done aside.
     */
    private void face(Player viewer, Menu menu, int slot, ItemStack item, org.bukkit.OfflinePlayer owner) {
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
            Thread thread = new Thread(task, "BossFy faces");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.DiscardPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private String[] me(Player p) {
        Stats.Row r = service.stats().of(p.getUniqueId(), p.getName());
        Economy e = service.shop().economy("default");
        Messages m = plugin.messages();
        return new String[] {"player", p.getName(), "balance", e == null ? "-" : service.shop().money(e, e.balance(p)), "kills", String.valueOf(r.kills),
                "wins", String.valueOf(r.wins), "last-hits", String.valueOf(r.lastHits), "damage", m.number(r.damage),
                "rewards", String.valueOf(service.claims().count(p.getUniqueId()))};
    }

    private void head(Player p, Menu menu, int slot) {
        face(p, menu, slot, icons.button(p, "common", "me", Material.PLAYER_HEAD, me(p)), p);
    }

    // ---------------------------------------------------------------- main

    public void main(Player player) {
        String[] me = me(player);
        Menu menu = icons.menu(player, "main", 5);
        Fight fight = null;
        for (Fight f : plugin.fights().all()) {
            fight = fight == null || f.active() && !fight.active() ? f : fight;
        }
        if (fight != null) {
            Fight f = fight;
            ItemStack icon = Icons.look(f.type.icon, Material.NETHER_STAR);
            String mine = f.ledger.share(player.getUniqueId()) == null ? "" : plugin.messages().raw("gui.main.fight.share", "")
                    .replace("{percent}", plugin.messages().percent(f.ledger.share(player.getUniqueId()).part));
            menu.put(4, Icons.glow(icons.text(icon, player, "main", "fight", with(f.values(), "state", service.places().state(f.arena.id), "share", mine))), (p, c) -> {
                p.closeInventory();
                p.performCommand("bossfy:boss join " + f.arena.id);
            });
        } else {
            menu.put(4, icons.button(player, "main", "next", Material.CLOCK, "state", service.places().state(null),
                    "queue", String.valueOf(plugin.fights().queue().size())), (p, c) -> main(p));
        }
        menu.put(20, icons.button(player, "main", "catalog", Material.KNOWLEDGE_BOOK, "count", String.valueOf(plugin.bosses().all().size())), (p, c) -> themes(p));
        menu.put(22, icons.button(player, "main", "shop", Material.NETHER_STAR, me), (p, c) -> shop(p));
        menu.put(24, icons.button(player, "main", "top", Material.GOLDEN_HELMET, me), (p, c) -> top(p, Stats.Order.KILLS));
        int waiting = service.claims().count(player.getUniqueId());
        ItemStack chest = icons.button(player, "main", "rewards", Material.CHEST, me);
        menu.put(31, waiting > 0 ? Icons.glow(chest) : chest, (p, c) -> rewards(p, 0));
        head(player, menu, 40);
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- the catalogue

    private List<BossType> bosses(String theme) {
        List<BossType> out = new ArrayList<>();
        for (BossType b : plugin.bosses().all()) {
            if (b.theme.equals(theme)) {
                out.add(b);
            }
        }
        return out;
    }

    private ItemStack themeIcon(String theme) {
        List<BossType> of = bosses(theme);
        return Icons.look(icons.theme(theme) != null ? icons.theme(theme) : of.isEmpty() ? null : of.get(0).icon, Material.BOOK);
    }

    private List<String> themesWithBosses() {
        List<String> out = new ArrayList<>(plugin.bosses().themes().keySet());
        out.removeIf(t -> bosses(t).isEmpty());
        return out.size() > PAGE ? out.subList(0, PAGE) : out;
    }

    public void themes(Player player) {
        Menu menu = icons.menu(player, "catalog", 5);
        List<String> themes = themesWithBosses();
        int[] slots = spread(themes.size(), themes.size() < 4 ? 1 : Math.max(2, lines(themes.size())), themes.size() < 4 ? 2 : 1);
        for (int i = 0; i < slots.length; i++) {
            String t = themes.get(i);
            StringBuilder names = new StringBuilder();
            for (BossType b : bosses(t)) {
                names.append(names.length() == 0 ? "" : "\n").append(b.name);
            }
            menu.put(slots[i], icons.text(themeIcon(t), player, "catalog", "theme", "theme", plugin.bosses().themes().get(t), "bosses", names.toString()),
                    (p, c) -> bosses(p, t, 0));
        }
        back(player, menu, () -> main(player));
        listener.open(player, menu);
    }

    private String[] values(Player player, BossType b) {
        Messages m = plugin.messages();
        Stats.Record r = service.stats().record(b.id);
        Cores.Core core = service.cores().get(b.id);
        return new String[] {"boss", b.name, "id", b.id, "theme", plugin.bosses().themes().getOrDefault(b.theme, b.theme),
                "description", String.join("\n", b.description), "health", m.number(b.health), "per-fighter", m.number(b.healthPerFighter),
                "phases", String.valueOf(b.phases.size()), "kills", String.valueOf(r == null ? 0 : r.kills),
                "record", r == null ? text("gui.boss.no-record") : text("gui.boss.record", "time", m.time(r.seconds), "player", r.best, "players", String.valueOf(r.players)),
                "price", core == null || !core.sold ? text("shop.not-for-sale") : service.shop().price(core)};
    }

    public void bosses(Player player, String theme, int page) {
        List<BossType> all = bosses(theme);
        int here = Math.max(0, Math.min(PAGE, all.size() - page * PAGE));
        int lines = here > 4 && here < 8 ? 2 : lines(here);
        Menu menu = icons.menu(player, "bosses", lines > 3 ? 6 : 5, "theme", plugin.bosses().themes().getOrDefault(theme, theme));
        int[] slots = spread(here, lines, lines == 1 ? 2 : 1);
        for (int i = 0; i < slots.length; i++) {
            BossType b = all.get(page * PAGE + i);
            menu.put(slots[i], icons.text(Icons.look(b.icon, Material.NETHER_STAR), player, "bosses", "boss", values(player, b)), (p, c) -> boss(p, b.id));
        }
        pages(player, menu, page, all.size(), n -> bosses(player, theme, n));
        back(player, menu, () -> themes(player));
        listener.open(player, menu);
    }

    /** One boss: phases with abilities, what it drops, the core. */
    public void boss(Player player, String id) {
        BossType b = plugin.bosses().get(id);
        if (b == null) { // removed by a reload while the menu was open
            themes(player);
            return;
        }
        String[] values = values(player, b);
        Menu menu = icons.menu(player, "boss", 6, values);
        menu.put(4, icons.text(Icons.look(b.icon, Material.NETHER_STAR), player, "boss", "info", values), null);
        int n = Math.min(7, b.phases.size());
        int[] slots = spread(n, 1, 1);
        for (int i = 0; i < n; i++) {
            PhaseType ph = b.phases.get(i);
            Set<String> seen = new LinkedHashSet<>();
            for (AbilitySlot a : ph.abilities) {
                seen.add(plugin.messages().raw("abilities." + a.type, a.type.replace('_', ' ')));
            }
            ItemStack icon = icons.button(player, "boss", "phase", Material.BLAZE_POWDER, "number", String.valueOf(i + 1),
                    "phase", ph.name.isEmpty() ? "" : ph.name, "percent", String.valueOf(Math.round(ph.at * 100)), "abilities", String.join("\n", seen));
            icon.setAmount(i + 1);
            menu.put(slots[i], icon, null);
        }
        drops(player, menu, b);
        back(player, menu, () -> bosses(player, b.theme, 0));
        Cores.Core core = service.cores().get(b.id);
        if (core != null && core.sold && plugin.getConfig().getBoolean("cores.shop")) {
            menu.put(menu.size() - 5, sale(player, core), (p, c) -> service.shop().buy(p, core, () -> again(p, menu, () -> boss(p, id))));
        }
        listener.open(player, menu);
    }

    /** Draw again after something slow, unless the player has gone elsewhere. */
    private void again(Player p, Menu menu, Runnable draw) {
        if (listener.shows(p, menu)) {
            draw.run();
        }
    }

    private void drops(Player player, Menu menu, BossType b) {
        Loot l = service.rewards().of(b);
        if (l == null) {
            return;
        }
        List<ItemStack> out = new ArrayList<>();
        Economy e = service.shop().economy(l.poolCurrency);
        if (l.pool + l.poolPerFighter > 0) {
            out.add(icons.button(player, "boss", "pool", Material.GOLD_INGOT, "money", service.shop().money(e, l.pool), "more", service.shop().money(e, l.poolPerFighter)));
        }
        l.top.forEach((place, list) -> list.forEach(x -> drop(out, player, b, x, text("gui.boss.for-place", "place", String.valueOf(place)))));
        l.lastHit.forEach(x -> drop(out, player, b, x, text("gui.boss.for-last-hit")));
        double weights = l.items.stream().mapToDouble(x -> x.weight).sum();
        l.items.forEach(x -> {
            if (x.weight > 0) {
                drop(out, player, b, x, text("gui.boss.for-roll", "percent", plugin.messages().number(Math.max(0.1, x.weight / weights * x.chance))));
            }
        });
        l.everyone.forEach(x -> drop(out, player, b, x, text("gui.boss.for-everyone", "percent", plugin.messages().number(x.chance))));
        List<ItemStack> shown = out.size() > 21 ? out.subList(0, 21) : out;
        int lines = Math.max(1, Math.min(3, (shown.size() + 6) / 7));
        int[] slots = spread(shown.size(), lines, 2);
        for (int i = 0; i < slots.length; i++) {
            menu.put(slots[i], shown.get(i), null);
        }
    }

    private void drop(List<ItemStack> to, Player player, BossType b, Loot.Entry x, String how) {
        ItemStack item = service.rewards().item(x, b);
        List<String> lore = new ArrayList<>();
        if (item == null) {
            if (x.item != null || x.core != null || x.command != null && x.label.isEmpty()) {
                return; // unknown here, or a command without a text for players
            }
            Economy e = service.shop().economy(x.currency);
            String name = !x.label.isEmpty() ? x.label : x.money[0] == x.money[1] ? service.shop().money(e, x.money[0])
                    : service.shop().money(e, x.money[0]) + " &7- " + service.shop().money(e, x.money[1]);
            item = icons.button(player, "boss", x.money != null ? "money" : "special", x.money != null ? Material.SUNFLOWER : Material.PAPER, "what", name);
        } else if (x.max > 1) {
            lore.add(text("gui.boss.amount", "amount", x.min == x.max ? String.valueOf(x.min) : x.min + "-" + x.max));
        }
        lore.add(how);
        to.add(Icons.more(item, lore));
    }

    // ---------------------------------------------------------------- the shop

    /** A core with its price and what is missing. */
    private ItemStack sale(Player player, Cores.Core core) {
        Economy e = service.shop().economy(core.currency);
        double price = service.shop().price(core, e);
        double have = e == null ? 0 : e.balance(player);
        String action = e == null ? plugin.messages().plain("shop.no-economy") : have >= price ? plugin.messages().plain("gui.shop.can-buy")
                : plugin.messages().plain("gui.shop.too-expensive").replace("{missing}", service.shop().money(e, price - have));
        ItemStack icon = core.boss != null ? Icons.look(core.boss.icon, Material.NETHER_STAR) : core.theme != null ? themeIcon(core.theme)
                : icons.button(player, "shop", "random", Material.ENDER_EYE);
        return icons.text(icon, player, "shop", core.boss != null ? "boss" : core.theme != null ? "theme" : "any", "core", service.cores().name(core),
                "target", core.target, "price", service.shop().money(e, price), "action", action);
    }

    /** Random and theme cores; a right click on a theme shows its bosses. */
    public void shop(Player player) {
        if (!plugin.getConfig().getBoolean("cores.shop")) {
            main(player);
            return;
        }
        Menu menu = icons.menu(player, "shop", 5);
        Cores.Core any = service.cores().get("random");
        if (any.sold) {
            menu.put(4, sale(player, any), (p, c) -> service.shop().buy(p, any, () -> again(p, menu, () -> shop(p))));
        }
        List<String> themes = themesWithBosses();
        int[] slots = spread(themes.size(), themes.size() < 4 ? 1 : Math.max(2, lines(themes.size())), themes.size() < 4 ? 2 : 1);
        for (int i = 0; i < slots.length; i++) {
            String t = themes.get(i);
            Cores.Core core = service.cores().get("theme:" + t);
            menu.put(slots[i], core.sold ? sale(player, core) : icons.text(themeIcon(t), player, "shop", "theme-only", "target", core.target), (p, c) -> {
                if (c.isRightClick() || !core.sold) {
                    shop(p, t, 0);
                } else {
                    service.shop().buy(p, core, () -> again(p, menu, () -> shop(p)));
                }
            });
        }
        back(player, menu, () -> main(player));
        head(player, menu, menu.size() - 5);
        menu.put(menu.size() - 3, icons.button(player, "shop", "help", Material.BOOK), null);
        listener.open(player, menu);
    }

    private void shop(Player player, String theme, int page) {
        List<Cores.Core> all = new ArrayList<>();
        for (Cores.Core c : service.cores().all()) {
            if (c.boss != null && c.sold && c.boss.theme.equals(theme)) {
                all.add(c);
            }
        }
        all.sort((a, b) -> Double.compare(a.price, b.price));
        int here = Math.max(0, Math.min(PAGE, all.size() - page * PAGE));
        int lines = here > 4 && here < 8 ? 2 : lines(here);
        Menu menu = icons.menu(player, "shop", lines > 3 ? 6 : 5);
        int[] slots = spread(here, lines, lines == 1 ? 2 : 1);
        for (int i = 0; i < slots.length; i++) {
            Cores.Core core = all.get(page * PAGE + i);
            menu.put(slots[i], sale(player, core), (p, c) -> {
                if (c.isRightClick()) {
                    boss(p, core.id);
                } else {
                    service.shop().buy(p, core, () -> again(p, menu, () -> shop(p, theme, page)));
                }
            });
        }
        pages(player, menu, page, all.size(), n -> shop(player, theme, n));
        back(player, menu, () -> shop(player));
        head(player, menu, menu.size() - 5);
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- the best

    public void top(Player player, Stats.Order order) {
        Menu menu = icons.menu(player, "top", 6);
        List<Stats.Row> all = service.stats().top(order);
        int n = Math.min(PAGE, all.size());
        int[] slots = spread(n, lines(n), n <= 7 ? 2 : 1);
        for (int i = 0; i < n; i++) {
            Stats.Row r = all.get(i);
            ItemStack head = icons.button(player, "top", "player", Material.PLAYER_HEAD, "place", String.valueOf(i + 1), "player", r.name,
                    "kills", String.valueOf(r.kills), "wins", String.valueOf(r.wins), "last-hits", String.valueOf(r.lastHits), "damage", plugin.messages().number(r.damage));
            head.setAmount(i + 1);
            face(player, menu, slots[i], head, Bukkit.getOfflinePlayer(r.id));
        }
        if (n == 0) {
            menu.put(22, icons.button(player, "top", "nobody", Material.SKELETON_SKULL), null);
        }
        back(player, menu, () -> main(player));
        int bottom = menu.size() - 9;
        Material[] looks = {Material.DIAMOND_SWORD, Material.GOLDEN_HELMET, Material.REDSTONE};
        for (Stats.Order o : Stats.Order.values()) {
            String key = o.name().toLowerCase(Locale.ROOT);
            int place = service.stats().place(player.getUniqueId(), o);
            ItemStack b = icons.button(player, "top", key, looks[o.ordinal()], "place", place == 0 ? "-" : String.valueOf(place));
            menu.put(bottom + 3 + o.ordinal(), o == order ? Icons.glow(b) : b, (p, c) -> top(p, o));
        }
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- the storage

    public void rewards(Player player, int page) {
        List<Claim> all = service.claims().of(player.getUniqueId());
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
                take(p, service.claims().of(p.getUniqueId()));
                rewards(p, 0);
            });
        }
        pages(player, menu, page, all.size(), x -> rewards(player, x));
        back(player, menu, () -> main(player));
        listener.open(player, menu);
    }

    private ItemStack icon(Player player, Claim c) {
        String source = c.source.startsWith("shop.") ? plugin.messages().raw(c.source, "") : c.source;
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("gui.rewards.item.lore")) {
            lore.add(Messages.format(player, line, "source", source, "ago", plugin.messages().time((System.currentTimeMillis() - c.since) / 1000)));
        }
        ItemStack item = c.kind == Claim.Kind.ITEM ? c.item() : null;
        if (item == null) {
            item = c.kind == Claim.Kind.MONEY ? icons.button(player, "rewards", "money", Material.GOLD_INGOT, "money",
                    service.shop().money(service.shop().economy(c.currency), c.amount()))
                    : icons.button(player, "rewards", "special", Material.PAPER, "what", c.label.isEmpty() ? plugin.messages().plain("rewards.special") : c.label);
        }
        return Icons.more(item, lore);
    }

    /** Also for /boss rewards take. */
    public void take(Player p, List<Claim> which) {
        int left = service.claims().take(p, which);
        if (left > 0) {
            plugin.messages().send(p, "rewards.full", "count", String.valueOf(left));
        }
    }
}
