package me.tearsmilk.meteorfy.shop;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.hook.Hooks;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The built-in shop. Its whole look is described in shop.yml. */
public final class ShopGui implements Listener {

    private static final class View {
        Inventory inventory;
        int page;
        long lastBuy;
        final Map<Integer, MeteorType> types = new HashMap<>();
        final Map<Integer, String> buttons = new HashMap<>();
    }

    private final MeteorFyPlugin plugin;
    private final Map<UUID, View> open = new ConcurrentHashMap<>();
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public ShopGui(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public void open(Player player, int page) {
        List<MeteorType> sold = new ArrayList<>();
        for (MeteorType t : plugin.types().all()) {
            if (t.sold) {
                sold.add(t);
            }
        }
        int size = Math.max(1, Math.min(6, yaml.getInt("rows", 6))) * 9;
        List<Integer> slots = new ArrayList<>();
        for (int slot : yaml.getIntegerList("type-slots")) {
            if (slot >= 0 && slot < size) {
                slots.add(slot);
            }
        }
        if (slots.isEmpty()) {
            for (int i = 0; i < Math.max(9, size - 9); i++) {
                slots.add(i);
            }
        }
        int pages = Math.max(1, (sold.size() + slots.size() - 1) / slots.size());
        View view = new View();
        view.page = Math.max(0, Math.min(pages - 1, page));
        String title = Messages.format(player, plugin.messages().raw("shop.title", "Meteorites"),
                "page", String.valueOf(view.page + 1), "pages", String.valueOf(pages));
        view.inventory = Bukkit.createInventory(null, size, title);

        Economy economy = plugin.economy().resolve(null);
        String queue = String.valueOf(plugin.queue().list().size());
        String balance = economy == null ? "-" : plugin.purchases().money(economy, economy.balance(player));
        ConfigurationSection filler = yaml.getConfigurationSection("filler");
        if (filler != null && filler.getBoolean("enabled", true)) {
            ItemStack glass = icon(player, filler, " ", new ArrayList<>());
            for (int i = 0; i < size; i++) {
                view.inventory.setItem(i, glass);
            }
            for (int slot : slots) {
                view.inventory.setItem(slot, null);
            }
        }
        ConfigurationSection frame = yaml.getConfigurationSection("frame");
        if (frame != null && frame.getBoolean("enabled", true)) {
            ItemStack side = icon(player, frame, " ", new ArrayList<>());
            ConfigurationSection corners = yaml.getConfigurationSection("corners");
            ItemStack corner = corners == null ? side : icon(player, corners, " ", new ArrayList<>());
            for (int i = 0; i < size; i++) {
                boolean edge = i < 9 || i >= size - 9;
                boolean wall = i % 9 == 0 || i % 9 == 8;
                if ((edge || wall) && !slots.contains(i)) {
                    view.inventory.setItem(i, edge && wall ? corner : side);
                }
            }
        }
        ConfigurationSection buttons = yaml.getConfigurationSection("buttons");
        if (buttons != null) {
            for (String id : buttons.getKeys(false)) {
                ConfigurationSection b = buttons.getConfigurationSection(id);
                int slot = b == null ? -1 : b.getInt("slot", -1);
                if (slot < 0 || slot >= size || id.equals("previous") && view.page == 0
                        || id.equals("next") && view.page >= pages - 1) {
                    continue;
                }
                List<String> lore = new ArrayList<>();
                for (String line : plugin.messages().rawList("shop.buttons." + id + ".lore")) {
                    lore.add(line.replace("{balance}", balance).replace("{queue}", queue));
                }
                ItemStack item = icon(player, b,
                        plugin.messages().raw("shop.buttons." + id + ".name", " ").replace("{balance}", balance).replace("{queue}", queue), lore);
                if (id.equals("balance") && item.getItemMeta() instanceof SkullMeta) {
                    SkullMeta head = (SkullMeta) item.getItemMeta();
                    head.setOwningPlayer(player);
                    item.setItemMeta(head);
                }
                view.inventory.setItem(slot, item);
                view.buttons.put(slot, id);
            }
        }
        int from = view.page * slots.size();
        int here = Math.min(slots.size(), sold.size() - from);
        List<Integer> places = yaml.getBoolean("center", true) ? centered(slots, here) : slots;
        for (int i = 0; i < here; i++) {
            MeteorType t = sold.get(from + i);
            view.inventory.setItem(places.get(i), offer(player, t));
            view.types.put(places.get(i), t);
        }
        player.openInventory(view.inventory); // closes the previous page first
        open.put(player.getUniqueId(), view);
    }

    private ItemStack offer(Player player, MeteorType type) {
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("shop.lore")) {
            if (line.contains("{description}")) {
                type.description.forEach(d -> lore.add(line.replace("{description}", d)));
            } else {
                lore.add(line);
            }
        }
        ConfigurationSection s = new MemoryConfiguration();
        s.set("item", type.icon);
        s.set("custom-model-data", type.customModelData);
        s.set("item-model", type.itemModel);
        lore.replaceAll(line -> line.replace("{action}", action(player, type)));
        return icon(player, s, "&f" + type.name, lore, values(type));
    }

    /** The last line of an offer: it can be bought, or how much is missing. */
    private String action(Player player, MeteorType type) {
        Economy economy = plugin.economy().resolve(type.currency);
        double missing = economy == null ? 0 : plugin.purchases().price(economy, type) - economy.balance(player);
        return missing <= 0 ? plugin.messages().raw("shop.can-buy", "")
                : plugin.messages().raw("shop.too-expensive", "").replace("{missing}", plugin.purchases().money(economy, missing));
    }

    /** Icons in the middle: the last row is not left half empty. Slots must be equal rows, otherwise they stay as they are. */
    public static List<Integer> centered(List<Integer> slots, int count) {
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

    String[] values(MeteorType type) {
        return new String[] {"price", plugin.purchases().price(type), "size", String.valueOf(type.size * 2 + 1),
                "rarity", plugin.messages().raw("rarity." + type.rarity.key(), type.rarity.key()),
                "time", plugin.meteors().time(type.duration)};
    }

    public static ItemStack icon(Player player, ConfigurationSection s, String name, List<String> lore, String... values) {
        String ref = s.getString("item", "STONE");
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (item == null) {
            Material m = Compat.material(ref);
            item = new ItemStack(m == null || !m.isItem() || m == Material.AIR ? Material.PAPER : m);
        }
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, name, values));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            out.add(Messages.format(player, line, values));
        }
        meta.setLore(out);
        if (s.getInt("custom-model-data", 0) > 0) {
            meta.setCustomModelData(s.getInt("custom-model-data"));
        }
        if (!s.getString("item-model", "").isEmpty()) {
            Compat.itemModel(meta, s.getString("item-model", "")); // e.g. nexo:empty over a painted background
        }
        item.setItemMeta(meta);
        return item;
    }

    private View view(UUID id, Inventory inventory) {
        View v = open.get(id);
        return v != null && v.inventory.equals(inventory) ? v : null;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        View view = view(event.getWhoClicked().getUniqueId(), event.getInventory());
        if (view == null) {
            return;
        }
        event.setCancelled(true); // also shift-clicks and number keys from the player's own inventory
        if (!view.inventory.equals(event.getClickedInventory()) || !event.getClick().isLeftClick() && !event.getClick().isRightClick()) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        MeteorType type = view.types.get(event.getSlot());
        String button = view.buttons.get(event.getSlot());
        // Opening or closing inventories inside the click event is not safe, so act one tick later.
        if (type != null) {
            long now = System.currentTimeMillis();
            if (now - view.lastBuy < plugin.getConfig().getInt("shop.click-delay-ms", 500)) {
                return; // a double click is not two orders
            }
            view.lastBuy = now;
            plugin.sched().entity(player, () -> {
                if (view(player.getUniqueId(), view.inventory) == null) {
                    return;
                }
                boolean ok = plugin.purchases().buy(player, type);
                Compat.sound(player.getLocation(), yaml.getString(ok ? "sounds.bought" : "sounds.denied", ""), 0.7f, 1f);
                if (ok) {
                    open(player, view.page); // new balance
                    View fresh = open.get(player.getUniqueId());
                    if (fresh != null) {
                        fresh.lastBuy = view.lastBuy;
                    }
                }
            });
        } else if ("previous".equals(button) || "next".equals(button)) {
            plugin.sched().entity(player, () -> open(player, view.page + (button.equals("next") ? 1 : -1)));
        } else if ("close".equals(button)) {
            plugin.sched().entity(player, player::closeInventory);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (view(event.getWhoClicked().getUniqueId(), event.getInventory()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (view(event.getPlayer().getUniqueId(), event.getInventory()) != null) {
            open.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    public void closeIfOpen(Player player) {
        if (open.containsKey(player.getUniqueId())) {
            player.closeInventory();
        }
    }

    /** Used on disable: a menu without its plugin would let items be taken. */
    public void closeAll() {
        for (UUID id : new ArrayList<>(open.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                try {
                    p.closeInventory();
                } catch (RuntimeException e) {
                    // Folia during shutdown: the player is being disconnected anyway
                }
            }
        }
        open.clear();
    }
}
