package me.tearsmilk.minesfy.gui;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.mine.Info;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.mine.MineType;
import me.tearsmilk.minesfy.mine.Rarity;
import me.tearsmilk.minesfy.shop.Buyer;
import me.tearsmilk.minesfy.util.Messages;
import me.tearsmilk.minesfy.util.Panels;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** All menus. Each method draws one screen; a click changes something and draws it again. */
public final class Menus {

    private static final int PAGE = 45;

    private final MinesFyPlugin plugin;
    private final Icons icons;
    private final Map<java.util.UUID, Long> lastPaid = new java.util.concurrent.ConcurrentHashMap<>();

    public Menus(MinesFyPlugin plugin, Icons icons) {
        this.plugin = plugin;
        this.icons = icons;
    }

    private void show(Player player, Menu menu) {
        plugin.menuListener().open(player, menu);
    }

    private interface Page {
        void open(int page);
    }

    private void pages(Player p, Menu menu, int page, int items, Page to) {
        if (page > 0) {
            menu.put(45, icons.button(p, "common", "previous", Material.ARROW), (pl, c) -> to.open(page - 1));
        }
        if (items > (page + 1) * PAGE) {
            menu.put(53, icons.button(p, "common", "next", Material.ARROW), (pl, c) -> to.open(page + 1));
        }
    }

    private String[] with(String[] base, String... extra) {
        String[] out = new String[base.length + extra.length];
        System.arraycopy(base, 0, out, 0, base.length);
        System.arraycopy(extra, 0, out, base.length, extra.length);
        return out;
    }

    private String blocks(MineType t, int max) {
        return String.join("\n", plugin.info().blocks(t, max));
    }

    private String[] typeValues(MineType t) {
        return new String[] {"type", t.name, "id", t.id, "rarity", plugin.store().rarity(t.rarity).name, "blocks", blocks(t, 8),
                "price", plugin.shop().money(plugin.shop().economy(), plugin.store().price(t)),
                "kind", plugin.messages().plain(t.lumber ? "info.kind-lumber" : "info.kind-fill")};
    }

    // ---- players -----------------------------------------------------------

    /** Every mine the player may use: teleport, shop, buyer. */
    public void mines(Player player, int page) {
        List<Mine> list = new ArrayList<>();
        for (Mine m : plugin.store().mines()) {
            if (plugin.service().mayMine(player, m) || player.hasPermission("minesfy.admin")) {
                list.add(m);
            }
        }
        Menu menu = icons.menu(player, "mines", 6);
        for (int i = 0; i < PAGE && page * PAGE + i < list.size(); i++) {
            Mine m = list.get(page * PAGE + i);
            MineType t = plugin.store().type(m.current);
            menu.put(i, icons.item(t == null ? new ItemStack(Material.STONE) : icons.type(t), player, "mines",
                    player.hasPermission("minesfy.admin") ? "mine-admin" : "mine", with(plugin.info().values(m), "blocks", blocks(t, 5))), (p, c) -> {
                if (c.isShiftClick() && p.hasPermission("minesfy.admin")) {
                    edit(p, m);
                } else if (c.isRightClick()) {
                    shop(p, m, 0);
                } else {
                    p.closeInventory();
                    plugin.teleport(p, m);
                }
            });
        }
        pages(player, menu, page, list.size(), n -> mines(player, n));
        menu.put(49, icons.button(player, "common", "close", Material.BARRIER), (p, c) -> p.closeInventory());
        show(player, menu);
    }

    /** Buying the next spawn and a reset. */
    public void shop(Player player, Mine m, int page) {
        Economy economy = plugin.shop().economy();
        List<MineType> list = new ArrayList<>();
        for (MineType t : plugin.store().types()) {
            if (t.usable() && (m.types.containsKey(t.id) || plugin.getConfig().getBoolean("shop.sell-all-types", false))) {
                list.add(t);
            }
        }
        list.sort(java.util.Comparator.comparingDouble(t -> plugin.store().price(t)));
        double money = economy == null ? 0 : economy.balance(player);
        double resetPrice = plugin.shop().resetPrice(m);
        String[] info = with(plugin.info().values(m), "balance", economy == null ? "-" : plugin.shop().money(economy, money),
                "price", plugin.shop().money(economy, resetPrice), "action", action(economy, money, resetPrice));
        Set<String> queued = new java.util.HashSet<>();
        String current;
        synchronized (m) {
            current = m.current;
            for (Mine.Order o : m.queue) {
                queued.add(o.type);
            }
        }
        int size = 28;
        int[] slots = spread(Math.min(list.size() - page * size, size), Math.max(1, Math.min(4, (list.size() + 6) / 7)));
        Menu menu = icons.menu(player, "shop", list.size() > 21 ? 6 : 5, info).whileTrue(() -> plugin.store().registered(m));
        frame(player, menu, "shop", Material.LIGHT_BLUE_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE, "");
        for (int i = 0; i < slots.length; i++) {
            MineType t = list.get(page * size + i);
            String state = queued.contains(t.id) ? "queued" : t.id.equals(current) ? "now" : "free";
            ItemStack icon = icons.item(icons.type(t), player, "shop", "type", with(typeValues(t),
                    "state", plugin.messages().plain("gui.shop.state-" + state), "action", action(economy, money, plugin.store().price(t))));
            menu.put(slots[i], state.equals("free") ? icon : Icons.glow(icon), (p, c) -> {
                if (paying(p, c)) {
                    plugin.shop().buyType(p, m, t);
                }
                shop(p, m, page);
            });
        }
        int bottom = menu.size() - 9;
        if (page > 0) {
            menu.put(bottom, icons.button(player, "common", "previous", Material.ARROW), (p, c) -> shop(p, m, page - 1));
        }
        if (list.size() > (page + 1) * size) {
            menu.put(bottom + 8, icons.button(player, "common", "next", Material.ARROW), (p, c) -> shop(p, m, page + 1));
        }
        MineType now = plugin.store().type(current);
        menu.put(4, icons.item(now == null ? new ItemStack(Material.STONE) : icons.type(now), player, "shop", "info", info), (p, c) -> shop(p, m, page));
        menu.put(bottom + 1, icons.button(player, "common", "back", Material.ARROW), (p, c) -> mines(p, 0));
        menu.put(bottom + 3, owned(icons.button(player, "shop", "balance", Material.PLAYER_HEAD, info), player), null);
        menu.put(bottom + 5, icons.button(player, "shop", "reset", Material.TNT, info), (p, c) -> {
            if (paying(p, c) && plugin.shop().buyReset(p, m)) {
                p.closeInventory();
            } else {
                shop(p, m, page);
            }
        });
        menu.put(bottom + 7, icons.button(player, "shop", "buyer", Material.EMERALD, info), (p, c) -> buyer(p, m));
        show(player, menu);
    }

    /** The last line of something for sale: buy it, or how much is missing. */
    private String action(Economy economy, double balance, double price) {
        return economy == null || balance >= price ? plugin.messages().plain("gui.shop.can-buy")
                : plugin.messages().plain("gui.shop.too-expensive").replace("{missing}", plugin.shop().money(economy, price - balance));
    }

    /** Only plain clicks buy, and not faster than one purchase per second: a double click means one. */
    private boolean paying(Player p, ClickType c) {
        long now = System.currentTimeMillis();
        if (c != ClickType.LEFT && c != ClickType.RIGHT || now - lastPaid.getOrDefault(p.getUniqueId(), 0L) < 1000L) {
            return false;
        }
        lastPaid.put(p.getUniqueId(), now);
        return true;
    }

    /** The buyer: its categories. With a mine it uses the multiplier of that mine. */
    public void buyer(Player player, Mine m) {
        if (!player.hasPermission("minesfy.sell")) {
            plugin.messages().send(player, "general.no-permission");
            return;
        }
        List<Buyer.Category> list = plugin.buyer().categories();
        int lines = Math.min(4, (list.size() + 6) / 7);
        Menu menu = icons.menu(player, "buyer", lines > 3 ? 6 : 5, "mine", m == null ? "" : m.name);
        frame(player, menu, "buyer", Material.LIME_STAINED_GLASS_PANE, Material.GREEN_STAINED_GLASS_PANE, "");
        int[] slots = spread(Math.min(list.size(), 28), lines);
        for (int i = 0; i < slots.length; i++) {
            Buyer.Category category = list.get(i);
            Stock stock = new Stock(player, m, category.items);
            ItemStack icon = icons.item(icons.custom(category.icon, category.items.iterator().next()), player, "buyer", "category", stock.values(category.name));
            menu.put(slots[i], stock.count > 0 ? Icons.glow(icon) : icon, (p, c) -> {
                if (c.isShiftClick()) {
                    plugin.buyer().sell(p, m, category.items);
                    buyer(p, m);
                } else {
                    category(p, m, category, 0);
                }
            });
        }
        int bottom = menu.size() - 9;
        menu.put(bottom + 2, balance(player, m), null);
        menu.put(bottom + 4, sellAll(player, m), (p, c) -> {
            plugin.buyer().sell(p, m, null);
            buyer(p, m);
        });
        menu.put(bottom + 6, icons.button(player, "buyer", "info", Material.BOOK), null);
        show(player, menu);
    }

    private void category(Player player, Mine m, Buyer.Category category, int page) {
        Economy economy = plugin.buyer().economy();
        double multiplier = plugin.buyer().multiplier(player, m);
        List<Material> list = new ArrayList<>(category.items);
        int rows = Math.min(4, (list.size() + 6) / 7);
        int size = rows * 7;
        Menu menu = icons.titled(player, plugin.messages().plain("buyer.category-title"), rows + 2,
                "category", ChatColor.stripColor(Messages.format(null, category.name)), "mine", m == null ? "" : m.name);
        frame(player, menu, "buyer", Material.LIME_STAINED_GLASS_PANE, Material.GREEN_STAINED_GLASS_PANE, category.frame);
        for (int i = 0; i < size && page * size + i < list.size(); i++) {
            Material material = list.get(page * size + i);
            double price = plugin.buyer().prices().getOrDefault(material, 0D) * multiplier;
            int have = plugin.buyer().count(player, material);
            ItemStack icon = icons.item(new ItemStack(material, Math.max(1, Math.min(material.getMaxStackSize(), have))), player, "buyer", "item",
                    "item", plugin.info().name(material.name()), "price", money(economy, price), "count", String.valueOf(have),
                    "sum", money(economy, price * have));
            menu.put(10 + i / 7 * 9 + i % 7, have > 0 ? Icons.glow(icon) : icon, (p, c) -> {
                plugin.buyer().sell(p, m, Collections.singleton(material));
                category(p, m, category, page);
            });
        }
        int bottom = menu.size() - 9;
        if (page > 0) {
            menu.put(bottom, icons.button(player, "common", "previous", Material.ARROW), (p, c) -> category(p, m, category, page - 1));
        }
        if (list.size() > (page + 1) * size) {
            menu.put(bottom + 8, icons.button(player, "common", "next", Material.ARROW), (p, c) -> category(p, m, category, page + 1));
        }
        menu.put(bottom + 1, icons.button(player, "common", "back", Material.ARROW), (p, c) -> buyer(p, m));
        menu.put(bottom + 3, balance(player, m), null);
        menu.put(bottom + 5, icons.button(player, "buyer", "sell-category", Material.HOPPER, new Stock(player, m, category.items).values(category.name)), (p, c) -> {
            plugin.buyer().sell(p, m, category.items);
            category(p, m, category, page);
        });
        menu.put(bottom + 7, sellAll(player, m), (p, c) -> {
            plugin.buyer().sell(p, m, null);
            category(p, m, category, page);
        });
        show(player, menu);
    }

    private ItemStack sellAll(Player player, Mine m) {
        return icons.button(player, "buyer", "all", Material.CHEST, with(new Stock(player, m, plugin.buyer().prices().keySet()).values(""), wallet(player, m)));
    }

    private ItemStack balance(Player player, Mine m) {
        return owned(icons.button(player, "buyer", "balance", Material.PLAYER_HEAD, wallet(player, m)), player);
    }

    /** A head gets the face of the player. */
    private static ItemStack owned(ItemStack item, Player player) {
        if (item.getItemMeta() instanceof SkullMeta) {
            SkullMeta meta = (SkullMeta) item.getItemMeta();
            meta.setOwningPlayer(player);
            item.setItemMeta(meta);
        }
        return item;
    }

    private String[] wallet(Player player, Mine m) {
        Economy economy = plugin.buyer().economy();
        return new String[] {"balance", economy == null ? "-" : money(economy, economy.balance(player)),
                "multiplier", Info.number(plugin.buyer().multiplier(player, m))};
    }

    /** What the player carries of these materials and what it is worth. */
    private final class Stock {
        private static final int SHOWN = 4;

        final int kinds;
        int count;
        String sum;
        final List<String> have = new ArrayList<>();

        Stock(Player player, Mine m, Set<Material> items) {
            kinds = items.size();
            double worth = 0;
            int more = 0;
            for (Material material : items) {
                int n = plugin.buyer().count(player, material);
                count += n;
                worth += n * plugin.buyer().prices().getOrDefault(material, 0D);
                if (n > 0 && have.size() < SHOWN) {
                    have.add(plugin.messages().plain("gui.buyer.category.have").replace("{item}", plugin.info().name(material.name())).replace("{count}", String.valueOf(n)));
                } else if (n > 0) {
                    more++;
                }
            }
            if (more > 0) {
                have.add(plugin.messages().plain("gui.buyer.category.more").replace("{count}", String.valueOf(more)));
            }
            sum = money(plugin.buyer().economy(), worth * plugin.buyer().multiplier(player, m));
        }

        String[] values(String name) {
            return new String[] {"category", name, "kinds", String.valueOf(kinds), "count", String.valueOf(count), "sum", sum,
                    "blocks", String.join("\n", have)};
        }
    }

    /** A border of panes with darker corners. @param ref the pane of a category, or empty */
    private void frame(Player player, Menu menu, String key, Material sides, Material corners, String ref) {
        ItemStack side = icons.pane(player, ref, key + ".frame", sides);
        ItemStack corner = icons.pane(player, "", key + ".corner", corners);
        int last = menu.size() - 9;
        for (int slot = 0; slot < menu.size(); slot++) {
            int column = slot % 9;
            if (slot < 9 || slot >= last || column == 0 || column == 8) {
                boolean outer = (slot < 9 || slot >= last) && (column == 0 || column == 8);
                menu.put(slot, outer && ref.isEmpty() ? corner : side, null);
            }
        }
    }

    /** Slots for a few icons inside the frame, split evenly over the lines and centred. */
    private static int[] spread(int count, int lines) {
        String[] columns = {"", "4", "35", "246", "1357", "23456", "123567", "1234567"};
        int[] out = new int[count];
        int n = 0;
        for (int line = 0; line < lines; line++) {
            int here = count / lines + (line < count % lines ? 1 : 0);
            int row = lines == 1 ? 2 : lines == 2 ? 1 + line * 2 : 1 + line;
            for (char column : columns[here].toCharArray()) {
                out[n++] = row * 9 + column - '0';
            }
        }
        return out;
    }

    private String money(Economy economy, double amount) {
        double v = economy != null && economy.whole() ? Math.floor(amount * 100) / 100 : amount;
        String s = String.format(Locale.US, v == Math.rint(v) ? "%,.0f" : "%,.2f", v).replace(',', ' ');
        String format = plugin.getConfig().getString("economy.format." + (economy == null ? "vault" : economy.id())); // an older file does not know all of them, the jar does
        if ("&#FF4D6D{amount} ♦".equals(format)) {
            format = "&#B57EDC{amount} ✦"; // the untouched old look of rubies: they are amethysts now
        }
        return (format == null ? "{amount}$" : format).replace("{amount}", s);
    }

    // ---- admin: a mine -----------------------------------------------------

    public void edit(Player player, Mine m) {
        String[] info = with(plugin.info().values(m), "interval", m.intervalSeconds <= 0 ? plugin.messages().plain("info.never") : Info.time(m.intervalSeconds),
                "mode", plugin.messages().plain("info.mode-" + m.mode.name().toLowerCase(Locale.ROOT)),
                "region", plugin.messages().plain("info.region-" + m.region.name().toLowerCase(Locale.ROOT)),
                "permission", plugin.messages().plain(m.needsPermission ? "info.enabled" : "info.disabled"),
                "shop", plugin.messages().plain(m.shop ? "info.enabled" : "info.disabled"), "multiplier", Info.number(m.buyerMultiplier),
                "hologram", plugin.messages().plain(m.hologram != null ? "info.enabled" : "info.disabled"),
                "hologram-type", plugin.messages().plain("info.look-" + m.look.name().toLowerCase(Locale.ROOT)),
                "hologram-turn", plugin.messages().plain("info.turn-" + m.turn.name().toLowerCase(Locale.ROOT)),
                "buyer", plugin.messages().plain(m.buyer != null ? "info.enabled" : "info.disabled"),
                "size", (m.box.maxX - m.box.minX + 1) + "x" + (m.box.maxY - m.box.minY + 1) + "x" + (m.box.maxZ - m.box.minZ + 1),
                "chances", chances(m));
        Menu menu = icons.menu(player, "edit", 5, info).whileTrue(() -> plugin.store().registered(m));
        menu.put(10, icons.button(player, "edit", "types", Material.DIAMOND_ORE, info), (p, c) -> types(p, m, 0));
        menu.put(11, icons.button(player, "edit", "mode", Material.COMPARATOR, info), (p, c) -> {
            m.mode = m.mode == Mine.Mode.RANDOM ? Mine.Mode.SEQUENCE : Mine.Mode.RANDOM;
            saved(p, m);
        });
        menu.put(12, icons.button(player, "edit", "interval", Material.CLOCK, info), (p, c) -> {
            int step = c.isShiftClick() ? 600 : 60;
            m.intervalSeconds = Math.max(0, m.intervalSeconds + (c.isRightClick() ? -step : step));
            synchronized (m) {
                m.nextReset = System.currentTimeMillis() + m.intervalSeconds * 1000L;
            }
            saved(p, m);
        });
        menu.put(13, icons.button(player, "edit", "threshold", Material.HOPPER, info), (p, c) -> {
            int step = c.isShiftClick() ? 10 : 1;
            m.threshold = Math.max(0, Math.min(99, m.threshold + (c.isRightClick() ? -step : step)));
            saved(p, m);
        });
        menu.put(14, icons.button(player, "edit", "region", Material.SHIELD, info), (p, c) -> {
            Mine.Region[] all = Mine.Region.values();
            plugin.setRegion(p, m, all[(m.region.ordinal() + 1) % all.length]);
            saved(p, m);
        });
        menu.put(15, icons.button(player, "edit", "permission", Material.NAME_TAG, info), (p, c) -> {
            m.needsPermission = !m.needsPermission;
            saved(p, m);
        });
        menu.put(16, icons.button(player, "edit", "shop", Material.GOLD_INGOT, info), (p, c) -> {
            m.shop = !m.shop;
            saved(p, m);
        });
        menu.put(19, icons.button(player, "edit", "hologram", Material.ARMOR_STAND, info), (p, c) -> {
            Location at = c.isRightClick() ? null : place(p, m, m.hologram, 0.2);
            if (at != null && at != m.hologram) { // the middle of the block, straight or diagonal
                at.setX(at.getBlockX() + 0.5);
                at.setZ(at.getBlockZ() + 0.5);
                at.setYaw(snap(at.getYaw(), 45));
            }
            m.hologram = at;
            saved(p, m);
        });
        menu.put(28, icons.button(player, "edit", "hologram-type", Material.PAINTING, info), (p, c) -> {
            if (Panels.supported()) {
                Mine.Look[] all = Mine.Look.values();
                m.look = all[(m.look.ordinal() + 1) % all.length];
            } else {
                plugin.messages().send(p, "edit.no-displays");
            }
            saved(p, m);
        });
        menu.put(29, icons.button(player, "edit", "hologram-turn", Material.COMPASS, info), (p, c) -> {
            Location at = m.hologram;
            if (!c.isRightClick()) {
                Mine.Turn[] all = Mine.Turn.values();
                m.turn = all[(m.turn.ordinal() + 1) % all.length];
            } else if (at != null) {
                Location turned = at.clone();
                turned.setYaw(snap(at.getYaw(), 15) + (c.isShiftClick() ? 15 : 45));
                m.hologram = turned;
            }
            saved(p, m);
        });
        menu.put(20, icons.button(player, "edit", "buyer", Material.EMERALD, info), (p, c) -> {
            m.buyer = c.isRightClick() ? null : place(p, m, m.buyer, 0);
            saved(p, m);
        });
        menu.put(21, icons.button(player, "edit", "multiplier", Material.EXPERIENCE_BOTTLE, info), (p, c) -> {
            m.buyerMultiplier = Math.max(0.1, Math.round((m.buyerMultiplier + (c.isRightClick() ? -0.1 : 0.1)) * 10) / 10D);
            saved(p, m);
        });
        menu.put(22, icons.button(player, "edit", "spawn", Material.ENDER_PEARL, info), (p, c) -> {
            m.spawn = c.isRightClick() ? null : place(p, m, m.spawn, 0);
            saved(p, m);
        });
        menu.put(23, icons.button(player, "edit", "name", Material.WRITABLE_BOOK, info), (p, c) ->
                plugin.menuListener().ask(p, "edit.ask-name", text -> {
                    if (!text.isEmpty()) {
                        m.name = text;
                    }
                    saved(p, m);
                }));
        menu.put(25, icons.button(player, "edit", "reset", Material.TNT, info), (p, c) -> {
            if (!plugin.service().reset(m, null)) {
                plugin.messages().send(p, m.types.isEmpty() ? "edit.no-types" : "shop.reset-busy");
            }
            p.closeInventory();
        });
        menu.put(40, icons.button(player, "common", "back", Material.ARROW), (p, c) -> mines(p, 0));
        menu.put(44, icons.button(player, "edit", "delete", Material.LAVA_BUCKET, info), (p, c) -> {
            if (c == ClickType.SHIFT_RIGHT) {
                plugin.deleteMine(p, m);
                mines(p, 0);
            } else {
                edit(p, m);
            }
        });
        show(player, menu);
    }

    private String chances(Mine m) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<MineType, Double> e : plugin.service().chances(m).entrySet()) {
            if (out.size() == 10) {
                out.add("...");
                break;
            }
            out.add(e.getKey().name + " &7" + Info.number(Math.round(e.getValue() * 100) / 100D) + "%");
        }
        return String.join("\n", out);
    }

    /** The nearest multiple of the step, from 0 to 359. */
    private static float snap(float yaw, int step) {
        return Math.floorMod(Math.round(yaw / step) * step, 360);
    }

    private Location place(Player p, Mine m, Location old, double up) {
        if (!p.getWorld().getName().equals(m.world)) {
            plugin.messages().send(p, "edit.other-world");
            return old;
        }
        Location at = p.getLocation().add(0, up, 0);
        at.setPitch(0);
        return at;
    }

    private void saved(Player p, Mine m) {
        if (!plugin.store().registered(m)) {
            p.closeInventory();
            plugin.messages().send(p, "general.no-mine");
            return;
        }
        plugin.store().saveMine(m);
        plugin.displays().update(m);
        edit(p, m);
    }

    // ---- admin: types of a mine --------------------------------------------

    public void types(Player player, Mine m, int page) {
        List<MineType> list = plugin.store().types();
        Map<MineType, Double> chances = plugin.service().chances(m);
        Menu menu = icons.menu(player, "types", 6, "mine", m.name).whileTrue(() -> plugin.store().registered(m));
        for (int i = 0; i < PAGE && page * PAGE + i < list.size(); i++) {
            MineType t = list.get(page * PAGE + i);
            Double own = m.types.get(t.id);
            ItemStack icon = icons.type(t);
            if (own != null) {
                Icons.glow(icon);
            }
            menu.put(i, icons.item(icon, player, "types", own == null ? "available" : "added", with(typeValues(t),
                    "chance", own == null ? "0" : Info.number(Math.round(chances.getOrDefault(t, 0D) * 100) / 100D),
                    "weight", own == null || own <= 0 ? plugin.messages().plain("info.by-rarity") : Info.number(own))), (p, c) -> {
                if (c == ClickType.SHIFT_LEFT) {
                    composition(p, t.id, m);
                    return;
                }
                Map<String, Double> next = new LinkedHashMap<>(m.types);
                if (c == ClickType.LEFT) {
                    if (next.remove(t.id) == null) {
                        next.put(t.id, 0D);
                    }
                } else if (own != null && (c == ClickType.RIGHT || c == ClickType.SHIFT_RIGHT)) {
                    next.put(t.id, c == ClickType.RIGHT ? own + 1 : Math.max(0, own - 1));
                } else {
                    types(p, m, page);
                    return;
                }
                m.types = next;
                plugin.store().saveMine(m);
                types(p, m, page);
            });
        }
        pages(player, menu, page, list.size(), n -> types(player, m, n));
        menu.put(48, icons.button(player, "common", "back", Material.ARROW), (p, c) -> edit(p, m));
        menu.put(50, icons.button(player, "types", "create", Material.CRAFTING_TABLE), (p, c) ->
                plugin.menuListener().ask(p, "edit.ask-type", text -> {
                    String id = text.toLowerCase(Locale.ROOT).replace(' ', '_');
                    if (plugin.createType(p, id, null)) {
                        Map<String, Double> next = new LinkedHashMap<>(m.types);
                        next.put(id, 0D);
                        m.types = next;
                        plugin.store().saveMine(m);
                        composition(p, id, m);
                    }
                }));
        show(player, menu);
    }

    // ---- admin: blocks of a type -------------------------------------------

    /**
     * Blocks are laid out by hand: put a block on the cursor onto the menu, or
     * shift-click it in the own inventory. The item itself is not taken.
     */
    public void composition(Player player, String typeId, Mine back) {
        MineType t = plugin.store().type(typeId);
        if (t == null) {
            return;
        }
        List<String> keys = new ArrayList<>(t.blocks.keySet());
        double sum = t.sum();
        String[] info = with(typeValues(t), "sum", Info.number(Math.round(sum * 100) / 100D));
        Menu menu = icons.menu(player, "blocks", 6, info).whileTrue(() -> plugin.store().type(typeId) != null);
        for (int i = 0; i < PAGE && i < keys.size(); i++) {
            String key = keys.get(i);
            BlockData data = MineType.parse(key);
            double share = t.blocks.get(key);
            menu.put(i, icons.item(Icons.block(data, data == null ? Material.BARRIER : Material.PAPER), player, "blocks",
                    data == null ? "unknown" : "block", "block", data == null ? key : plugin.info().name(data.getMaterial().name()),
                    "percent", Info.number(share), "real", Info.number(sum <= 0 ? 0 : Math.round(share * 10000 / sum) / 100D)), (p, c) -> {
                if (c == ClickType.SWAP_OFFHAND) {
                    plugin.menuListener().ask(p, "edit.ask-percent", text -> {
                        try {
                            share(p, typeId, key, Double.parseDouble(text.replace(',', '.').replace("%", "")));
                        } catch (NumberFormatException e) {
                            plugin.messages().send(p, "edit.bad-number");
                        }
                        composition(p, typeId, back);
                    });
                    return;
                }
                if (c == ClickType.DROP || c == ClickType.CONTROL_DROP) {
                    share(p, typeId, key, -1);
                } else if (c.isLeftClick() || c.isRightClick()) {
                    share(p, typeId, key, Math.max(0, share + (c.isRightClick() ? -1 : 1) * (c.isShiftClick() ? 10 : 1)));
                }
                composition(p, typeId, back);
            });
        }
        menu.onOffer((p, item, c) -> {
            MineType now = plugin.store().type(typeId);
            BlockData data = item.getType().isBlock() ? MineType.parse(item.getType().getKey().toString()) : null;
            if (now == null || data == null) {
                plugin.messages().send(p, "edit.not-a-block");
                composition(p, typeId, back);
                return;
            }
            String key = item.getType().getKey().getKey();
            if (now.blocks.size() >= PAGE || now.blocks.containsKey(key)) {
                plugin.messages().send(p, "edit.already-there");
                composition(p, typeId, back);
                return;
            }
            share(p, typeId, key, 10);
            // The cursor would be dropped back into the inventory by reopening; that is what we want: nothing is consumed.
            composition(p, typeId, back);
        });
        if (back != null) {
            menu.put(45, icons.button(player, "common", "back", Material.ARROW), (p, c) -> types(p, back, 0));
        }
        menu.put(47, icons.button(player, "blocks", "rarity", Material.NETHER_STAR, info), (p, c) -> {
            List<Rarity> all = new ArrayList<>(plugin.store().rarities());
            int i = all.indexOf(plugin.store().rarity(plugin.store().type(typeId).rarity));
            plugin.store().saveType(plugin.store().type(typeId).withRarity(all.get(Math.floorMod(i + (c.isRightClick() ? -1 : 1), all.size())).id));
            composition(p, typeId, back);
        });
        menu.put(48, icons.button(player, "blocks", "kind", Material.OAK_LOG, info), (p, c) -> {
            MineType now = plugin.store().type(typeId);
            plugin.store().saveType(now.withLumber(!now.lumber));
            composition(p, typeId, back);
        });
        menu.put(49, icons.button(player, "blocks", "help", Material.BOOK, info), null);
        menu.put(50, icons.button(player, "blocks", "normalize", Material.ANVIL, info), (p, c) -> {
            MineType now = plugin.store().type(typeId);
            Map<String, Double> next = new LinkedHashMap<>();
            for (Map.Entry<String, Double> e : now.blocks.entrySet()) {
                next.put(e.getKey(), now.sum() <= 0 ? 0 : Math.round(e.getValue() * 10000 / now.sum()) / 100D);
            }
            plugin.store().saveType(now.withBlocks(next));
            composition(p, typeId, back);
        });
        menu.put(51, icons.button(player, "blocks", "price", Material.GOLD_INGOT, info), (p, c) ->
                plugin.menuListener().ask(p, "edit.ask-price", text -> {
                    try {
                        double price = Double.parseDouble(text.replace(',', '.'));
                        MineType now = plugin.store().type(typeId);
                        if (now != null && !Double.isNaN(price) && !Double.isInfinite(price)) {
                            plugin.store().saveType(now.withPrice(price));
                        }
                    } catch (NumberFormatException e) {
                        plugin.messages().send(p, "edit.bad-number");
                    }
                    composition(p, typeId, back);
                }));
        show(player, menu);
    }

    /** Set the share of a block; below zero removes it. */
    private void share(Player p, String typeId, String key, double value) {
        MineType now = plugin.store().type(typeId);
        if (now == null || Double.isNaN(value) || value > 1_000_000) {
            plugin.messages().send(p, "edit.bad-number");
            return;
        }
        Map<String, Double> next = new LinkedHashMap<>(now.blocks);
        if (value < 0) {
            next.remove(key);
        } else {
            next.put(key, Math.round(value * 1000) / 1000D);
        }
        plugin.store().saveType(now.withBlocks(next));
    }
}
