package me.tearsmilk.meteorfy.shop;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.meteor.Drops;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Admin menu for own drops: first the meteorite, then its items. Items are copied, never taken from the admin. */
public final class DropsGui implements Listener {

    private static final int SIZE = 54;
    private static final List<Integer> SLOTS = new ArrayList<>();

    static {
        for (int row = 1; row <= 4; row++) {
            for (int column = 1; column <= 7; column++) {
                SLOTS.add(row * 9 + column);
            }
        }
    }

    private static final class View {
        Inventory inventory;
        /** Whose drops are shown, or null for the list of meteorites. */
        String type;
        int page;
        final Map<Integer, String> types = new HashMap<>();
        final Map<Integer, Drops.Drop> drops = new HashMap<>();
        final Map<Integer, String> buttons = new HashMap<>();
    }

    private final MeteorFyPlugin plugin;
    private final Map<UUID, View> open = new ConcurrentHashMap<>();

    public DropsGui(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param type a type, {@link Drops#ALL}, or null for the list. On the player's thread. */
    public void open(Player player, String type, int page) {
        View v = new View();
        v.type = type;
        int count = type == null ? plugin.types().all().size() + 1 : plugin.drops().list(type).size();
        int pages = Math.max(1, (count + SLOTS.size() - 1) / SLOTS.size());
        v.page = Math.max(0, Math.min(pages - 1, page));
        v.inventory = Bukkit.createInventory(null, SIZE, Messages.format(player, plugin.messages().raw(type == null ? "drops.title" : "drops.title-type", "Drops"),
                "type", type == null ? "" : typeName(type)));
        fill(player, v, pages);
        player.openInventory(v.inventory); // closes the previous one first
        open.put(player.getUniqueId(), v);
    }

    private String typeName(String id) {
        MeteorType t = plugin.types().get(id);
        return id.equals(Drops.ALL) ? plugin.messages().raw("drops.all.name", "All") : t == null ? id : t.name;
    }

    private void fill(Player player, View v, int pages) {
        v.inventory.clear();
        v.types.clear();
        v.drops.clear();
        v.buttons.clear();
        ItemStack side = item(player, "ORANGE_STAINED_GLASS_PANE", " ", Collections.emptyList());
        ItemStack corner = item(player, "RED_STAINED_GLASS_PANE", " ", Collections.emptyList());
        for (int i = 0; i < SIZE; i++) {
            boolean edge = i < 9 || i >= SIZE - 9;
            boolean wall = i % 9 == 0 || i % 9 == 8;
            if (edge || wall) {
                v.inventory.setItem(i, edge && wall ? corner : side);
            }
        }
        if (v.type == null) {
            List<String> ids = new ArrayList<>(Collections.singletonList(Drops.ALL));
            plugin.types().all().forEach(t -> ids.add(t.id));
            int from = v.page * SLOTS.size();
            int here = Math.min(SLOTS.size(), ids.size() - from);
            List<Integer> places = ShopGui.centered(SLOTS, here);
            for (int i = 0; i < here; i++) {
                String id = ids.get(from + i);
                MeteorType t = plugin.types().get(id);
                ConfigurationSection s = new MemoryConfiguration();
                s.set("item", id.equals(Drops.ALL) || t == null ? "NETHER_STAR" : t.icon);
                if (t != null && !id.equals(Drops.ALL)) {
                    s.set("custom-model-data", t.customModelData);
                    s.set("item-model", t.itemModel);
                }
                v.inventory.setItem(places.get(i), ShopGui.icon(player, s, "&f" + typeName(id), plugin.messages().rawList("drops.type-lore"),
                        "count", String.valueOf(plugin.drops().list(id).size()),
                        "default", plugin.messages().raw(plugin.drops().replaces(id) ? "drops.default-off" : "drops.default-on", "")));
                v.types.put(places.get(i), id);
            }
        } else {
            List<Drops.Drop> list = plugin.drops().list(v.type);
            int from = v.page * SLOTS.size();
            for (int i = 0; i < SLOTS.size() && from + i < list.size(); i++) {
                Drops.Drop d = list.get(from + i);
                v.inventory.setItem(SLOTS.get(i), shown(player, d));
                v.drops.put(SLOTS.get(i), d);
            }
            boolean off = plugin.drops().replaces(v.type);
            button(player, v, 45, "back", "ARROW");
            button(player, v, 48, "help", "BOOK");
            button(player, v, 50, "default", off ? "BARRIER" : "CHEST", "default", plugin.messages().raw(off ? "drops.default-off" : "drops.default-on", ""));
        }
        button(player, v, 49, "close", "OAK_DOOR");
        if (v.page > 0) {
            button(player, v, 46, "previous", "SPECTRAL_ARROW");
        }
        if (v.page < pages - 1) {
            button(player, v, 52, "next", "SPECTRAL_ARROW");
        }
    }

    private void button(Player player, View v, int slot, String id, String material, String... values) {
        v.inventory.setItem(slot, item(player, material, plugin.messages().raw("drops.buttons." + id + ".name", id),
                plugin.messages().rawList("drops.buttons." + id + ".lore"), values));
        v.buttons.put(slot, id);
    }

    private static ItemStack item(Player player, String material, String name, List<String> lore, String... values) {
        ConfigurationSection s = new MemoryConfiguration();
        s.set("item", material);
        return ShopGui.icon(player, s, name, lore, values);
    }

    /** The item itself with its settings under its own lore. */
    private ItemStack shown(Player player, Drops.Drop d) {
        ItemStack item = d.item();
        if (item == null) {
            item = item(player, "BARRIER", plugin.messages().raw("drops.unreadable", "?"), Collections.emptyList());
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        for (String line : plugin.messages().rawList("drops.item-lore")) {
            lore.add(Messages.format(player, line, "chance", Drops.percent(d.chance),
                    "from", plugin.messages().raw("drops.from." + d.where.name().toLowerCase(java.util.Locale.ROOT), ""),
                    "announce", plugin.messages().raw(d.announce ? "drops.announce-on" : "drops.announce-off", "")));
        }
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private View view(UUID id, Inventory inventory) {
        View v = open.get(id);
        return v != null && v.inventory.equals(inventory) ? v : null;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        View v = view(player.getUniqueId(), event.getInventory());
        if (v == null) {
            return;
        }
        event.setCancelled(true);
        if (!player.hasPermission("meteorfy.admin")) {
            plugin.sched().entity(player, player::closeInventory);
            return;
        }
        ClickType click = event.getClick();
        if (event.getClickedInventory() == null || click == ClickType.DOUBLE_CLICK) {
            return;
        }
        boolean top = v.inventory.equals(event.getClickedInventory());
        ItemStack held = event.getCursor();
        ItemStack added = !top ? event.getCurrentItem() : held != null && held.getType() != Material.AIR ? held : null;
        if (!top || added != null) { // an item of the admin: clicked below, or brought on the cursor
            if (v.type != null && added != null && added.getType() != Material.AIR && (click.isLeftClick() || click.isRightClick())) {
                ItemStack copy = added.clone();
                later(player, v, () -> {
                    plugin.drops().add(v.type, copy);
                    open(player, v.type, Integer.MAX_VALUE);
                });
            }
            return;
        }
        int slot = event.getSlot();
        String type = v.types.get(slot);
        Drops.Drop drop = v.drops.get(slot);
        String button = v.buttons.get(slot);
        if (type != null) {
            later(player, v, () -> open(player, type, 0));
        } else if (drop != null) {
            edit(player, v, drop, click);
        } else if (button != null) {
            later(player, v, () -> press(player, v, button));
        }
    }

    private void later(Player player, View v, Runnable action) {
        plugin.sched().entity(player, () -> {
            if (view(player.getUniqueId(), v.inventory) != null) {
                action.run();
            }
        });
    }

    private void edit(Player player, View v, Drops.Drop d, ClickType click) {
        Drops.Drop now;
        switch (click) {
            case LEFT:
                now = d.chance(Drops.step(d.chance, true));
                break;
            case RIGHT:
                now = d.chance(Drops.step(d.chance, false));
                break;
            case SHIFT_LEFT:
                now = d.where(Drops.Where.values()[(d.where.ordinal() + 1) % Drops.Where.values().length]);
                break;
            case SHIFT_RIGHT:
                now = d.announce(!d.announce);
                break;
            case DROP:
            case CONTROL_DROP:
                now = null;
                break;
            default:
                return;
        }
        later(player, v, () -> {
            plugin.drops().change(v.type, d, now);
            int count = plugin.drops().list(v.type).size();
            int pages = Math.max(1, (count + SLOTS.size() - 1) / SLOTS.size());
            v.page = Math.min(v.page, pages - 1);
            fill(player, v, pages); // the same window, so the mouse stays where it is
        });
    }

    private void press(Player player, View v, String button) {
        switch (button) {
            case "back":
                open(player, null, 0);
                break;
            case "previous":
                open(player, v.type, v.page - 1);
                break;
            case "next":
                open(player, v.type, v.page + 1);
                break;
            case "default":
                plugin.drops().toggle(v.type);
                open(player, v.type, v.page);
                break;
            case "close":
                player.closeInventory();
                break;
            default:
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
