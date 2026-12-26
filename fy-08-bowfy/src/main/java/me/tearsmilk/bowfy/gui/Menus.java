package me.tearsmilk.bowfy.gui;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.bow.BowType.Stat;
import me.tearsmilk.bowfy.bow.BowType.Upgrade;
import me.tearsmilk.bowfy.bow.BowType.Wear;
import me.tearsmilk.bowfy.economy.Economy;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Compat;
import me.tearsmilk.bowfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Shop, upgrades and the wheel of modes. Looks and slots: menus.yml, texts: gui.* of the language file. */
public final class Menus {

    private final BowFyPlugin plugin;
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public Menus(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    // ------------------------------------------------------------------ building

    private Menu menu(Player player, String key, String... values) {
        int size = Math.max(1, Math.min(6, yaml.getInt(key + ".rows", 6))) * 9;
        String title = Messages.format(player, plugin.messages().raw("gui." + key + ".title", key), values);
        Menu menu = new Menu(Bukkit.createInventory(null, size, title));
        if (yaml.getBoolean("filler.enabled", true)) {
            ItemStack glass = look("filler", Material.GRAY_STAINED_GLASS_PANE);
            text(glass, player, " ", new ArrayList<>());
            for (int i = 0; i < size; i++) {
                menu.put(i, glass, null);
            }
        }
        if (yaml.getBoolean(key + ".frame", false)) {
            ItemStack side = text(look("frame", Material.LIGHT_BLUE_STAINED_GLASS_PANE), player, " ", new ArrayList<>());
            ItemStack corner = text(look("corners", Material.PURPLE_STAINED_GLASS_PANE), player, " ", new ArrayList<>());
            for (int i = 0; i < size; i++) {
                boolean edge = i < 9 || i >= size - 9;
                boolean wall = i % 9 == 0 || i % 9 == 8;
                if (edge || wall) {
                    menu.put(i, edge && wall ? corner : side, null);
                }
            }
        }
        return menu;
    }

    /** Icons in the middle: the last row is not left half empty. Slots must be equal rows, otherwise they stay as they are. */
    static List<Integer> centered(List<Integer> slots, int count) {
        TreeMap<Integer, List<Integer>> rows = new TreeMap<>();
        for (int slot : slots) {
            rows.computeIfAbsent(slot / 9, r -> new ArrayList<>()).add(slot);
        }
        int width = rows.firstEntry().getValue().size();
        for (List<Integer> row : rows.values()) {
            if (row.size() != width || row.get(width - 1) - row.get(0) != width - 1) {
                return slots;
            }
        }
        if (width % 2 == 0 || count < 1 || count >= slots.size()) {
            return slots;
        }
        List<List<Integer>> all = new ArrayList<>(rows.values());
        int lines = (count + width - 1) / width;
        int first = (all.size() - lines) / 2;
        List<Integer> out = new ArrayList<>();
        for (int line = 0; line < lines; line++) {
            int here = count / lines + (line < count % lines ? 1 : 0);
            List<Integer> row = all.get(first + line);
            int middle = width / 2;
            for (int column = middle - here / 2; column <= middle + here / 2; column++) {
                if (here % 2 == 1 || column != middle) { // an even number leaves the middle free
                    out.add(row.get(column));
                }
            }
        }
        return out;
    }

    private List<Integer> slots(String key, int size) {
        List<Integer> out = new ArrayList<>();
        for (int s : yaml.getIntegerList(key)) {
            if (s >= 0 && s < size && !out.contains(s)) {
                out.add(s);
            }
        }
        if (out.isEmpty()) {
            for (int s = 0; s < size - 9; s++) {
                out.add(s);
            }
        }
        return out;
    }

    private static ItemStack base(String ref, Material def) {
        ItemStack custom = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (custom != null) {
            return custom;
        }
        Material m = ref == null || ref.isEmpty() ? null : Material.matchMaterial(ref);
        return new ItemStack(m == null || !m.isItem() || m == Material.AIR ? def : m);
    }

    private ItemStack look(String key, Material def) {
        ConfigurationSection s = yaml.getConfigurationSection(key);
        ItemStack item = base(s == null ? "" : s.getString("item", ""), def);
        if (s != null) {
            ItemMeta meta = item.getItemMeta();
            if (s.getInt("custom-model-data", 0) > 0) {
                meta.setCustomModelData(s.getInt("custom-model-data"));
            }
            if (!s.getString("item-model", "").isEmpty()) {
                Compat.itemModel(meta, s.getString("item-model", ""));
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack text(ItemStack item, Player player, String name, List<String> lore, String... values) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, name, values));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            out.add(Messages.format(player, line, values));
        }
        meta.setLore(out);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    private void button(Menu menu, Player player, String key, Material def, Menu.Click click, String... values) {
        menu.put(yaml.getInt(key + ".slot", -1), text(look(key, def), player, plugin.messages().raw("gui." + key + ".name", " "),
                plugin.messages().rawList("gui." + key + ".lore"), values), click);
    }

    private void balanceButton(Menu menu, Player player, String key) {
        ItemStack item = text(look(key, Material.PLAYER_HEAD), player, plugin.messages().raw("gui." + key + ".name", " "),
                plugin.messages().rawList("gui." + key + ".lore"), "balance", balance(player));
        if (item.getItemMeta() instanceof SkullMeta) {
            SkullMeta head = (SkullMeta) item.getItemMeta();
            head.setOwningPlayer(player);
            item.setItemMeta(head);
        }
        menu.put(yaml.getInt(key + ".slot", -1), item, null);
    }

    /** Lines with {action} say that it can be bought, or how much money is missing. */
    private List<String> priced(Player player, String key, String can, double base, String currency) {
        Economy e = plugin.economy().resolve(currency);
        double missing = e == null ? 0D : plugin.purchases().price(e, base) - e.balance(player);
        String action = missing <= 0 ? plugin.messages().raw(can, "")
                : plugin.messages().raw("gui.too-expensive", "").replace("{missing}", plugin.purchases().money(e, missing));
        List<String> out = new ArrayList<>(plugin.messages().rawList(key));
        out.replaceAll(line -> line.replace("{action}", action));
        return out;
    }

    private String balance(Player player) {
        Economy e = plugin.economy().resolve(null);
        return e == null ? "-" : plugin.purchases().money(e, e.balance(player));
    }

    private void sound(Player player, boolean ok) {
        Compat.sound(player.getLocation(), yaml.getString(ok ? "sounds.bought" : "sounds.denied", ""), 0.7f, 1f);
    }

    // ------------------------------------------------------------------ shop

    public void shop(Player player, boolean modes, int page) {
        List<?> offers = modes ? plugin.modes().sold() : plugin.bows().sold();
        List<Integer> slots = slots("shop.slots", yaml.getInt("shop.rows", 6) * 9);
        int pages = Math.max(1, (offers.size() + slots.size() - 1) / slots.size());
        int at = Math.max(0, Math.min(pages - 1, page));
        Menu menu = menu(player, "shop", "page", String.valueOf(at + 1), "pages", String.valueOf(pages));
        for (int slot : slots) {
            menu.put(slot, null, null);
        }
        EquipmentSlot hand = plugin.bowHand(player);
        BowState held = hand == null ? null : plugin.items().read(plugin.held(player, hand));
        int here = Math.min(slots.size(), offers.size() - at * slots.size());
        List<Integer> places = yaml.getBoolean("shop.center", true) ? centered(slots, here) : slots;
        for (int i = 0; i < here; i++) {
            Object offer = offers.get(at * slots.size() + i);
            if (offer instanceof BowType) {
                BowType t = (BowType) offer;
                menu.put(places.get(i), bowOffer(player, t), (p, c) -> {
                    boolean ok = plugin.purchases().bow(p, t);
                    sound(p, ok);
                    if (ok) {
                        shop(p, false, at); // new balance
                    }
                });
            } else {
                Mode m = (Mode) offer;
                menu.put(places.get(i), modeOffer(player, m, held), (p, c) -> {
                    boolean ok = plugin.purchases().mode(p, m);
                    sound(p, ok);
                    if (ok) {
                        shop(p, true, at);
                    }
                });
            }
        }
        if (at > 0) {
            button(menu, player, "shop.previous", Material.ARROW, (p, c) -> shop(p, modes, at - 1));
        }
        if (at < pages - 1) {
            button(menu, player, "shop.next", Material.ARROW, (p, c) -> shop(p, modes, at + 1));
        }
        button(menu, player, "shop.bows", Material.BOW, (p, c) -> shop(p, false, 0));
        button(menu, player, "shop.modes", Material.SPECTRAL_ARROW, (p, c) -> shop(p, true, 0));
        balanceButton(menu, player, "shop.balance");
        button(menu, player, "shop.upgrades", Material.ANVIL, (p, c) -> upgrades(p));
        button(menu, player, "shop.wheel", Material.COMPASS, (p, c) -> wheel(p, 0));
        plugin.menuListener().open(player, menu);
    }

    private ItemStack bowOffer(Player player, BowType t) {
        ItemStack item = plugin.items().create(t, null);
        ItemMeta meta = item.getItemMeta();
        List<String> lore = meta.getLore() == null ? new ArrayList<>() : new ArrayList<>(meta.getLore());
        for (String line : priced(player, "gui.shop.offer-lore", "gui.shop.can-buy", t.price, t.currency)) {
            lore.add(Messages.format(player, line, "price", plugin.purchases().price(t.price, t.currency)));
        }
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack modeOffer(Player player, Mode m, BowState held) {
        List<String> lore = info(m);
        lore.add("");
        if (held != null && held.modes.contains(m.id)) {
            lore.addAll(plugin.messages().rawList("gui.shop.owned-lore"));
        } else if (held != null && !held.type.allows(m.id)) {
            lore.addAll(plugin.messages().rawList("gui.shop.locked-lore"));
        } else {
            if (held == null) {
                lore.addAll(plugin.messages().rawList("gui.shop.hold-lore"));
            } else {
                lore.remove(lore.size() - 1); // the offer begins with an empty line itself
                lore.addAll(priced(player, "gui.shop.offer-lore", "gui.shop.can-buy", m.price, m.currency));
            }
        }
        return text(base(m.icon, Material.ARROW), player, m.name, lore, "price", plugin.purchases().price(m.price, m.currency));
    }

    private List<String> info(Mode m) {
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("gui.mode-lore")) {
            if (line.contains("{description}")) {
                for (String d : m.description) {
                    lore.add(line.replace("{description}", d));
                }
            } else {
                lore.add(line.replace("{rarity}", m.rarity.name).replace("{cooldown}", trim(m.cooldown))
                        .replace("{ammo}", plugin.messages().raw("gui.ammo." + m.ammo.type.name().toLowerCase(Locale.ROOT), "")
                                .replace("{amount}", plugin.shooter().amount(m.ammo)).replace("{item}", plugin.shooter().itemName(m.ammo))));
            }
        }
        return lore;
    }

    private static String trim(double n) {
        return n == Math.rint(n) ? String.valueOf((long) n) : String.format(Locale.US, "%.1f", n);
    }

    // ------------------------------------------------------------------ upgrades

    public void upgrades(Player player) {
        EquipmentSlot hand = plugin.bowHand(player);
        if (hand == null) {
            plugin.messages().send(player, "shop.hold-bow");
            return;
        }
        ItemStack item = plugin.held(player, hand);
        BowState bow = plugin.items().read(item);
        Menu menu = menu(player, "upgrades");
        menu.put(yaml.getInt("upgrades.bow-slot", 4), item.clone(), null);
        for (Stat stat : Stat.values()) {
            String key = "upgrades." + stat.name().toLowerCase(Locale.ROOT);
            Upgrade up = bow.type.upgrades.get(stat);
            int level = bow.level(stat);
            boolean full = level >= up.max;
            StringBuilder scale = new StringBuilder();
            for (int i = 0; i < Math.min(20, up.max); i++) {
                scale.append(plugin.messages().plain(i < level ? "gui.upgrades.scale-full" : "gui.upgrades.scale-empty"));
            }
            List<String> lore = new ArrayList<>(plugin.messages().rawList("gui." + key + ".lore"));
            lore.addAll(full ? plugin.messages().rawList("gui.upgrades.max-lore")
                    : priced(player, "gui.upgrades.buy-lore", "gui.upgrades.can-buy", up.priceOf(level + 1), up.currency));
            ItemStack icon = text(look(key, Material.ANVIL), player, plugin.messages().raw("gui." + key + ".name", key), lore,
                    "level", String.valueOf(level), "max", String.valueOf(up.max), "scale", scale.toString(),
                    "now", trim(level * up.perLevel), "next", trim((level + 1) * up.perLevel),
                    "price", full ? "" : plugin.purchases().price(up.priceOf(level + 1), up.currency));
            menu.put(yaml.getInt(key + ".slot", 11 + stat.ordinal() * 2), icon, (p, c) -> {
                sound(p, plugin.purchases().upgrade(p, stat));
                upgrades(p);
            });
        }
        if (bow.type.wear != Wear.NONE && bow.type.refillPrice >= 0) {
            button(menu, player, "upgrades.refill", Material.EXPERIENCE_BOTTLE, (p, c) -> {
                sound(p, plugin.purchases().refill(p));
                upgrades(p);
            }, "left", String.valueOf(bow.left), "max", String.valueOf(bow.type.wearMax),
                    "price", plugin.purchases().price(plugin.purchases().refillPrice(bow), bow.type.refillCurrency));
        }
        balanceButton(menu, player, "upgrades.balance");
        if (plugin.getConfig().getBoolean("shop.enabled", true) && player.hasPermission("bowfy.shop")) {
            button(menu, player, "upgrades.back", Material.ARROW, (p, c) -> shop(p, false, 0));
        }
        plugin.menuListener().open(player, menu);
    }

    // ------------------------------------------------------------------ wheel

    /** Modes in a circle around the bow: one click selects. */
    public void wheel(Player player, int page) {
        EquipmentSlot hand = plugin.bowHand(player);
        if (hand == null) {
            plugin.messages().send(player, "shop.hold-bow");
            return;
        }
        ItemStack item = plugin.held(player, hand);
        BowState bow = plugin.items().read(item);
        List<Mode> modes = plugin.items().usable(player, bow);
        List<Integer> slots = slots("wheel.slots", yaml.getInt("wheel.rows", 6) * 9);
        int pages = Math.max(1, (modes.size() + slots.size() - 1) / slots.size());
        int at = Math.floorMod(page, pages);
        Menu menu = menu(player, "wheel", "count", String.valueOf(modes.size()), "page", String.valueOf(at + 1), "pages", String.valueOf(pages));
        menu.put(yaml.getInt("wheel.bow-slot", 22), item.clone(), null);
        for (int i = 0; i < slots.size() && at * slots.size() + i < modes.size(); i++) {
            Mode m = modes.get(at * slots.size() + i);
            boolean current = m.id.equals(bow.mode);
            List<String> lore = info(m);
            lore.add("");
            double left = plugin.shooter().cooldown(player, m);
            if (left > 0) {
                lore.add(plugin.messages().plain("gui.wheel.wait").replace("{time}", trim(Math.ceil(left))));
            }
            lore.add(plugin.messages().plain(current ? "gui.wheel.current" : "gui.wheel.select"));
            ItemStack icon = text(base(m.icon, Material.ARROW), player, m.name, lore);
            if (current) {
                Enchantment e = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
                if (e != null) {
                    icon.addUnsafeEnchantment(e, 1);
                }
            }
            menu.put(slots.get(i), icon, (p, c) -> {
                p.closeInventory();
                EquipmentSlot now = plugin.bowHand(p);
                if (now != null) {
                    plugin.bowListener().select(p, now, m);
                }
            });
        }
        if (pages > 1) {
            button(menu, player, "wheel.next", Material.ARROW, (p, c) -> wheel(p, at + 1));
        }
        if (plugin.getConfig().getBoolean("shop.enabled", true) && player.hasPermission("bowfy.shop")) {
            button(menu, player, "wheel.shop", Material.SPECTRAL_ARROW, (p, c) -> shop(p, true, 0));
        }
        plugin.menuListener().open(player, menu);
    }
}
