package me.tearsmilk.chestfy.shop;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.gui.Icons;
import me.tearsmilk.chestfy.gui.Menu;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The purchase menu: one line per currency, one icon per amount. */
final class BuyMenu {

    /** A second click of a double click comes sooner than this (nanoseconds) and must not buy again. */
    private static final long DOUBLE_CLICK = 400_000_000L;

    /** One open menu. */
    private final class View {
        final Menu menu;
        final List<Integer> amounts;
        final int lines;
        final int page;
        long clicked = System.nanoTime() - DOUBLE_CLICK;

        View(Menu menu, List<Integer> amounts, int lines, int page) {
            this.menu = menu;
            this.amounts = amounts;
            this.lines = lines;
            this.page = page;
        }

        /** Only plain clicks buy: a number key or Q pressed by accident is no order. */
        boolean paying(ClickType click) {
            long now = System.nanoTime();
            if (click != ClickType.LEFT && click != ClickType.RIGHT || now - clicked < DOUBLE_CLICK) {
                return false;
            }
            clicked = now;
            return true;
        }
    }

    private final ChestFyPlugin plugin;
    private final Purchases purchases;

    BuyMenu(ChestFyPlugin plugin, Purchases purchases) {
        this.plugin = plugin;
        this.purchases = purchases;
    }

    /** On the player's thread; something is for sale and the storage is in memory. */
    void open(Player player, int upTo, int page) {
        List<Integer> amounts = new ArrayList<>(purchases.amounts());
        if (upTo > 0 && upTo <= purchases.maxAmount() && !amounts.contains(upTo)) {
            amounts.add(upTo);
        }
        if (amounts.isEmpty()) {
            amounts.add(1);
        }
        Collections.sort(amounts);
        int lines = Math.min(4, purchases.offers().size());
        View view = new View(plugin.icons().menu(player, "buy", lines > 3 ? 6 : 5), amounts, lines, page);
        draw(player, view);
        plugin.menuListener().open(player, view.menu);
    }

    /** Prices change with every purchase, so everything is drawn again after it. */
    private void draw(Player player, View view) {
        Storage storage = plugin.storages().loaded(player.getUniqueId());
        if (storage == null) {
            return;
        }
        Menu menu = view.menu;
        List<Integer> amounts = view.amounts;
        int bought;
        int slots;
        int used;
        String[][] refusals = new String[amounts.size()][];
        int[] after = new int[amounts.size()];
        synchronized (storage) {
            bought = storage.purchased();
            slots = plugin.slots().capacity(storage);
            used = storage.used();
            for (int i = 0; i < refusals.length; i++) {
                refusals[i] = purchases.check(storage, amounts.get(i));
                after[i] = plugin.slots().capacityWith(storage, amounts.get(i));
            }
        }
        List<Purchases.Offer> offers = purchases.offers();
        List<String> balances = new ArrayList<>();
        for (int line = 0; line < view.lines; line++) {
            Purchases.Offer offer = line < offers.size() ? offers.get(line) : null;
            double balance = offer == null ? 0D : offer.economy.balance(player);
            if (offer != null) {
                balances.add(purchases.money(offer.economy, balance));
            }
            int[] places = Icons.spread(amounts.size(), view.lines == 1 ? 2 : view.lines == 2 ? 1 + line * 2 : 1 + line);
            for (int i = 0; i < places.length; i++) {
                if (offer == null) { // the currency went away while the menu was open
                    menu.put(places[i], null, null);
                    continue;
                }
                int amount = amounts.get(i);
                double price = offer.price(bought, amount);
                String status = refusals[i] != null ? refusals[i][0].equals("shop.no-room") ? "room" : "rank"
                        : balance >= price ? "ok" : "poor";
                String currency = offer.economy.id();
                String missing = purchases.missing(offer.economy, price, balance);
                ItemStack icon = plugin.icons().button(player, "buy", currency, Material.EMERALD,
                        "amount", String.valueOf(amount), "price", purchases.money(offer.economy, price),
                        "balance", purchases.money(offer.economy, balance), "slots", String.valueOf(slots),
                        "after", String.valueOf(after[i]),
                        "status", plugin.messages().raw("gui.buy.status." + status, "").replace("{missing}", missing));
                icon.setAmount(Math.max(1, Math.min(icon.getMaxStackSize(), amount)));
                menu.put(places[i], status.equals("ok") ? Icons.glow(icon) : icon, (p, click) -> {
                    if (view.paying(click)) {
                        purchases.buy(p, amount, currency, price, () -> draw(p, view));
                    }
                });
            }
        }
        int bottom = menu.size() - 9;
        String[] info = {"slots", String.valueOf(slots), "used", String.valueOf(used), "free", String.valueOf(Math.max(0, slots - used)),
                "bought", String.valueOf(bought), "balance", String.join(" / ", balances), "balances", String.join("\n", balances)};
        menu.put(4, plugin.icons().button(player, "buy", "info", Material.ENDER_CHEST, info), null);
        menu.put(bottom + 5, Icons.owned(plugin.icons().button(player, "buy", "balance", Material.PLAYER_HEAD, info), player), null);
        if (view.page < 0 && !player.hasPermission("chestfy.command")) {
            // Came by /cfy buy and may open the storage only at a block: no way around that.
            menu.put(bottom + 3, plugin.icons().button(player, "buy", "close", Material.BARRIER), (p, click) -> p.closeInventory());
        } else {
            menu.put(bottom + 3, plugin.icons().button(player, "buy", "back", Material.ARROW), (p, click) -> {
                if (view.page >= 0) {
                    plugin.sessions().back(p, view.page);
                } else if (p.hasPermission("chestfy.command")) {
                    plugin.sessions().open(p, p.getUniqueId(), 0);
                } else {
                    p.closeInventory();
                }
            });
        }
    }
}
