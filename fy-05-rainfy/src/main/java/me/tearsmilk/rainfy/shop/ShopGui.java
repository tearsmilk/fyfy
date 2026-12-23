package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.QueuedRain;
import me.tearsmilk.rainfy.core.Rain;
import me.tearsmilk.rainfy.core.Rains;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.ItemSpec;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Times;
import me.tearsmilk.rainfy.zone.Zone;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The built-in shop. Its look is described in shop.yml, its texts in the language file. */
public final class ShopGui implements Listener {

    /** Orders shown on the queue button. */
    private static final int ORDERS_SHOWN = 5;

    private static final class View {
        Inventory inventory;
        /** The settings it was drawn with: after a reload its prices may be wrong. */
        Conf look;
        int page;
        /** Index in shop.zones. */
        int zone;
        /** One action per drawn menu: clicks sent meanwhile are ignored. */
        boolean busy;
        /** As they were when drawn: a reload replaces them. */
        final Map<Integer, Rain> rains = new HashMap<>();
        final Map<Integer, String> buttons = new HashMap<>();
    }

    private final RainFyPlugin plugin;
    private final Purchases purchases;
    private final Map<UUID, View> open = new ConcurrentHashMap<>();
    private volatile Conf look = Conf.EMPTY;

    ShopGui(RainFyPlugin plugin, Purchases purchases) {
        this.plugin = plugin;
        this.purchases = purchases;
    }

    void load(Conf look) {
        this.look = look;
    }

    Conf look() {
        return look;
    }

    // ------------------------------------------------------------------ drawing

    /** On the player's thread, outside of an inventory event. */
    public void open(Player player, int page, int zoneIndex) {
        Conf look = this.look;
        List<Rain> sold = purchases.sold();
        ShopLayout layout = ShopLayout.of(look, sold.size());
        int pages = layout.pages(sold.size());
        View view = new View();
        view.look = look;
        view.page = Math.max(0, Math.min(pages - 1, page));
        List<String> zones = plugin.conf().sub("shop").strings("zones");
        view.zone = zones.isEmpty() ? 0 : Math.floorMod(zoneIndex, zones.size());
        String zone = zones.isEmpty() ? null : zones.get(view.zone);
        String title = plugin.messages().plain("shop.title") + (pages > 1 ? plugin.messages().plain("shop.title-page") : "");
        view.inventory = Bukkit.createInventory(null, layout.size, Messages.format(player, title,
                "page", String.valueOf(view.page + 1), "pages", String.valueOf(pages)));

        if (look.sub("frame").bool("enabled", true)) {
            ItemStack side = pane(look, "frame");
            ItemStack corner = pane(look, "corner");
            for (int slot = 0; slot < layout.size; slot++) {
                if (layout.frame(slot)) {
                    view.inventory.setItem(slot, layout.corner(slot) ? corner : side);
                }
            }
        }
        int first = view.page * layout.perPage;
        int[] slots = layout.slots(Math.min(layout.perPage, sold.size() - first));
        for (int i = 0; i < slots.length; i++) {
            Rain rain = sold.get(first + i);
            String state = state(rain);
            view.inventory.setItem(slots[i], icon(player, rain.icon, Rains.name(rain), lore(rain, rain.zones.isEmpty() ? zone : null,
                    purchases.price(rain), state, purchases.action(player, rain)), !state.equals("free")));
            view.rains.put(slots[i], rain);
        }
        if (sold.isEmpty()) {
            view.inventory.setItem(layout.size / 2, icon(player, ItemSpec.of("BARRIER", "BARRIER"), plugin.messages().plain("shop.nothing"),
                    Collections.<String>emptyList(), false));
        }
        String[] values = values(player, zone);
        for (String id : look.sub("buttons").map().keySet()) {
            Conf b = look.sub("buttons").sub(id);
            int slot = layout.slot(b.str("slot", ""));
            if (slot < 0 || id.equals("previous") && view.page == 0 || id.equals("next") && view.page >= pages - 1) {
                continue;
            }
            // The place is always shown, but there may be nothing to choose from.
            String text = "shop.buttons." + (id.equals("zone") && zones.size() < 2 ? "one-zone" : id);
            view.inventory.setItem(slot, icon(player, spec(id, b), plugin.messages().raw(text + ".name", " "),
                    plugin.messages().rawList(text + ".lore"), false, values));
            view.rains.remove(slot);
            view.buttons.put(slot, id);
        }
        player.openInventory(view.inventory); // closes the previous page first
        open.put(player.getUniqueId(), view);
    }

    /** The button of what is falling now looks like that rain unless its item is set. */
    private ItemSpec spec(String id, Conf button) {
        if (id.equals("now") && !button.has("item")) {
            for (ActiveRain r : plugin.service().active()) {
                Rain rain = plugin.rains().get(r.id());
                if (rain != null) {
                    return rain.icon;
                }
            }
            return ItemSpec.of("WATER_BUCKET", "WATER_BUCKET");
        }
        return ItemSpec.of(button.map(), "STONE");
    }

    private static ItemStack pane(Conf look, String key) {
        return icon(null, ItemSpec.of(look.raw(key), key.equals("corner") ? "BLUE_STAINED_GLASS_PANE" : "LIGHT_BLUE_STAINED_GLASS_PANE"), " ",
                Collections.<String>emptyList(), false);
    }

    /** {balance}, {balances}, {now}, {left}, {queue}, {orders}, {place}, {zone}, {auto} for the buttons. */
    private String[] values(Player player, String zone) {
        List<String> now = new ArrayList<>();
        for (ActiveRain r : plugin.service().active()) {
            now.add(fill(plugin.messages().plain(r.running() ? "shop.now-line" : "shop.soon-line"), "rain", r.name(), "zone", r.zoneName(),
                    "time", Times.clock(r.secondsLeft())));
        }
        List<QueuedRain> queue = plugin.queue().all();
        List<String> orders = new ArrayList<>();
        for (int i = 0; i < queue.size() && i < ORDERS_SHOWN; i++) {
            QueuedRain q = queue.get(i);
            Rain rain = plugin.rains().get(q.rain);
            orders.add(fill(plugin.messages().plain("shop.order-line"), "place", String.valueOf(i + 1), "rain", rain == null ? q.rain : Rains.name(rain),
                    "buyer", q.buyerName == null ? "-" : q.buyerName));
        }
        if (queue.size() > ORDERS_SHOWN) {
            orders.add(fill(plugin.messages().plain("shop.more-orders"), "count", String.valueOf(queue.size() - ORDERS_SHOWN)));
        }
        // Rains may be sold for other currencies than the main one.
        Economy economy = plugin.economy().resolve(null);
        Map<String, String> balances = new LinkedHashMap<>();
        for (Rain r : purchases.sold()) {
            Economy other = r.price > 0 ? plugin.economy().resolve(r.currency) : null;
            if (other != null && other != economy && !balances.containsKey(other.id())) {
                balances.put(other.id(), fill(plugin.messages().plain("shop.balance-line"), "balance",
                        plugin.economy().money(other, other.balance(player))));
            }
        }
        int place = purchases.place(player.getUniqueId());
        int auto = plugin.service().secondsUntilAuto();
        Zone where = plugin.zones().resolve(zone == null ? plugin.conf().str("default-zone", "global") : zone);
        return new String[] {"balance", economy == null ? "-" : plugin.economy().money(economy, economy.balance(player)),
                "balances", String.join("\n", balances.values()),
                "now", now.isEmpty() ? plugin.messages().plain("shop.nothing-now") : String.join("\n", now),
                "queue", String.valueOf(queue.size()), "orders", String.join("\n", orders),
                "place", place == 0 ? "-" : String.valueOf(place), "zone", where == null ? "-" : where.name,
                "auto", auto < 0 ? "-" : Times.clock(auto)};
    }

    private static String fill(String text, String... values) {
        for (int i = 0; i < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    /**
     * Description and price lines, not coloured yet.
     *
     * @param state  free, queued or falling; null leaves out the line with it (for exports)
     * @param action the last line
     */
    List<String> lore(Rain rain, String zone, String price, String state, String action) {
        List<String> lore = new ArrayList<>();
        if (!rain.description.isEmpty()) {
            lore.add("");
            lore.addAll(rain.description);
        }
        String min = Times.clock(rain.minDurationSeconds());
        String max = Times.clock(rain.maxDurationSeconds());
        for (String line : plugin.messages().rawList("shop.offer-lore")) {
            if (state == null && line.contains("{state}")) {
                continue;
            }
            lore.add(fill(line, "price", price, "rarity", plugin.messages().plain("rarity." + rain.rarity.key()),
                    "duration", min.equals(max) ? max : min + " - " + max, "zone", purchases.place(rain, zone),
                    "state", state == null ? "" : plugin.messages().plain("shop.state." + state), "action", action));
        }
        return lore;
    }

    private String state(Rain rain) {
        for (ActiveRain r : plugin.service().active()) {
            if (r.id().equals(rain.id)) {
                return "falling";
            }
        }
        for (QueuedRain q : plugin.queue().all()) {
            if (q.rain.equals(rain.id)) {
                return "queued";
            }
        }
        return "free";
    }

    /** A value with several lines gives several lines of lore, an empty one none. */
    private static ItemStack icon(Player player, ItemSpec spec, String name, List<String> lore, boolean glow, String... values) {
        ItemStack item = spec.create(null);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        meta.setDisplayName(Messages.format(player, fill(name, values)));
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            String text = fill(line, values);
            if (text.isEmpty() && !line.isEmpty()) {
                continue;
            }
            for (String part : text.split("\n", -1)) {
                out.add(Messages.format(player, part));
            }
        }
        meta.setLore(out);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        Enchantment any = glow ? Enchantment.getByKey(NamespacedKey.minecraft("unbreaking")) : null;
        if (any != null) {
            meta.addEnchant(any, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        if (player != null && meta instanceof SkullMeta && spec.item.equalsIgnoreCase("PLAYER_HEAD")) {
            ((SkullMeta) meta).setOwningPlayer(player);
        }
        item.setItemMeta(meta);
        return item;
    }

    // ------------------------------------------------------------------ clicks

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
        if (view.busy || !view.inventory.equals(event.getClickedInventory())
                || event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        Rain rain = view.rains.get(event.getSlot());
        String button = view.buttons.get(event.getSlot());
        if (rain == null && button == null) {
            return;
        }
        view.busy = true;
        // Opening or closing inventories inside the click event is not safe, so act one tick later.
        plugin.sched().entity(player, () -> {
            if (open.get(player.getUniqueId()) != view) {
                return; // closed meanwhile
            }
            if (view.look != look || rain != null && plugin.rains().get(rain.id) != rain) { // drawn before a reload: other prices
                open(player, view.page, view.zone);
            } else if (rain != null) {
                buy(player, view, rain);
            } else if (button.equals("previous") || button.equals("next")) {
                open(player, view.page + (button.equals("next") ? 1 : -1), view.zone);
            } else if (button.equals("close")) {
                player.closeInventory();
            } else {
                open(player, view.page, button.equals("zone") ? view.zone + 1 : view.zone); // the others show fresh numbers
            }
        });
    }

    private void buy(Player player, View view, Rain rain) {
        List<String> zones = plugin.conf().sub("shop").strings("zones");
        String zone = !rain.zones.isEmpty() || view.zone >= zones.size() ? null : zones.get(view.zone);
        boolean ok = purchases.buy(player, rain, zone);
        Compat.sound(player, player.getLocation(), look.sub("sounds").str(ok ? "bought" : "denied", ""), 0.7f, 1f);
        if (ok && look.bool("close-after-buy", true)) {
            player.closeInventory();
        } else {
            open(player, view.page, view.zone); // new balance and queue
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

    /** @param disabling a menu without its plugin would let its items be taken, so it is closed right now */
    void closeAll(boolean disabling) {
        for (UUID id : new ArrayList<>(open.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            if (!disabling) {
                plugin.sched().run(p, () -> {
                    if (open.containsKey(id)) {
                        p.closeInventory();
                    }
                });
                continue;
            }
            try {
                p.closeInventory();
            } catch (RuntimeException e) {
                // Folia during shutdown: the player is being disconnected anyway
            }
        }
        if (disabling) {
            open.clear();
        }
    }
}
