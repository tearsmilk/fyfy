package me.tearsmilk.totemsfy.shop;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.economy.Economy;
import me.tearsmilk.totemsfy.hook.Hooks;
import me.tearsmilk.totemsfy.totem.Totem;
import me.tearsmilk.totemsfy.util.Compat;
import me.tearsmilk.totemsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The built-in shop. Its whole look is described in shop.yml. */
public final class ShopGui implements Listener {

    private static final class View {
        Inventory inventory;
        int page;
        final Map<Integer, Totem> totems = new HashMap<>();
        final Map<Integer, String> buttons = new HashMap<>();
    }

    private final TotemsFyPlugin plugin;
    private final Map<UUID, View> open = new ConcurrentHashMap<>();
    private volatile YamlConfiguration yaml = new YamlConfiguration();

    public ShopGui(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public void open(Player player, int page) {
        List<Totem> sold = new ArrayList<>();
        for (Totem t : plugin.totems().all()) {
            if (t.inShop) {
                sold.add(t);
            }
        }
        int size = Math.max(1, Math.min(6, yaml.getInt("rows", 6))) * 9;
        List<Integer> slots = new ArrayList<>();
        for (int slot : yaml.getIntegerList("totem-slots")) {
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
        String title = Messages.format(player, plugin.messages().raw("shop.title", "Totems"),
                "page", String.valueOf(view.page + 1), "pages", String.valueOf(pages));
        view.inventory = Bukkit.createInventory(null, size, title);

        Economy economy = plugin.economy().resolve(null);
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
                    lore.add(line.replace("{balance}", balance));
                }
                view.inventory.setItem(slot, icon(player, b,
                        plugin.messages().raw("shop.buttons." + id + ".name", " ").replace("{balance}", balance), lore));
                view.buttons.put(slot, id);
            }
        }
        for (int i = 0; i < slots.size(); i++) {
            int index = view.page * slots.size() + i;
            if (index < sold.size()) {
                Totem t = sold.get(index);
                view.inventory.setItem(slots.get(i), offer(player, t));
                view.totems.put(slots.get(i), t);
            }
        }
        player.openInventory(view.inventory); // closes the previous page first
        open.put(player.getUniqueId(), view);
    }

    private ItemStack offer(Player player, Totem totem) {
        ItemStack item = plugin.items().create(totem);
        ItemMeta meta = item.getItemMeta();
        List<String> lore = meta.getLore() == null ? new ArrayList<>() : new ArrayList<>(meta.getLore());
        for (String line : plugin.messages().rawList("shop.offer-lore")) {
            lore.add(Messages.format(player, line, "price", plugin.purchases().price(totem)));
        }
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack icon(Player player, ConfigurationSection s, String name, List<String> lore) {
        String ref = s.getString("item", "STONE");
        ItemStack item = Hooks.isCustomRef(ref) ? Hooks.item(ref) : null;
        if (item == null) {
            Material m = Material.matchMaterial(ref);
            item = new ItemStack(m == null || !m.isItem() || m == Material.AIR ? Material.PAPER : m);
        }
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(player, name));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            out.add(Messages.format(player, line));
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
        Totem totem = view.totems.get(event.getSlot());
        String button = view.buttons.get(event.getSlot());
        // Opening or closing inventories inside the click event is not safe, so act one tick later.
        if (totem != null) {
            plugin.sched().entity(player, () -> {
                if (view(player.getUniqueId(), view.inventory) == null) {
                    return;
                }
                boolean ok = plugin.purchases().buy(player, totem, 1);
                Compat.sound(player.getLocation(), yaml.getString(ok ? "sounds.bought" : "sounds.denied", ""), 0.7f, 1f);
                if (ok) {
                    open(player, view.page); // new balance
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
