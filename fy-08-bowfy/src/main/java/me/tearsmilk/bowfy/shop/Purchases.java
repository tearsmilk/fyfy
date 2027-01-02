package me.tearsmilk.bowfy.shop;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.event.BowPurchaseEvent;
import me.tearsmilk.bowfy.api.event.BowPurchaseEvent.Kind;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.bow.BowType.Stat;
import me.tearsmilk.bowfy.bow.BowType.Upgrade;
import me.tearsmilk.bowfy.bow.BowType.Wear;
import me.tearsmilk.bowfy.economy.Economy;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;

/** The one place where money is exchanged for bows, modes and upgrades (own shop, command, other menus). */
public final class Purchases {

    private final BowFyPlugin plugin;

    public Purchases(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** All methods run on the thread that owns the player and return whether something was bought. */
    public boolean bow(Player player, BowType type) {
        if (!type.sold) {
            plugin.messages().send(player, "shop.not-sold");
            return false;
        }
        if (player.getInventory().firstEmpty() < 0) {
            plugin.messages().send(player, "shop.no-space");
            return false;
        }
        String price = charge(player, Kind.BOW, type.id, "", type.price, type.currency);
        if (price == null) {
            return false;
        }
        player.getInventory().addItem(plugin.items().create(type, null));
        plugin.messages().send(player, "shop.bought-bow", "bow", type.name, "price", price);
        return true;
    }

    public boolean mode(Player player, Mode mode) {
        EquipmentSlot hand = plugin.bowHand(player);
        if (hand == null) {
            plugin.messages().send(player, "shop.hold-bow");
            return false;
        }
        ItemStack item = plugin.held(player, hand);
        BowState bow = plugin.items().read(item);
        if (!mode.sold) {
            plugin.messages().send(player, "shop.not-sold");
            return false;
        }
        if (bow.modes.contains(mode.id)) {
            plugin.messages().send(player, "shop.has-mode", "mode", mode.name);
            return false;
        }
        if (!bow.type.allows(mode.id)) {
            plugin.messages().send(player, "shop.not-allowed", "mode", mode.name, "bow", bow.type.name);
            return false;
        }
        if (!player.hasPermission("bowfy.mode." + mode.id)) {
            plugin.messages().send(player, "general.no-permission"); // it could not be used, so it is not sold
            return false;
        }
        String price = charge(player, Kind.MODE, bow.type.id, mode.id, mode.price, mode.currency);
        if (price == null) {
            return false;
        }
        bow.modes.add(mode.id);
        plugin.hold(player, hand, plugin.items().write(item, bow));
        plugin.messages().send(player, "shop.bought-mode", "mode", mode.name, "price", price);
        return true;
    }

    public boolean upgrade(Player player, Stat stat) {
        EquipmentSlot hand = plugin.bowHand(player);
        if (hand == null) {
            plugin.messages().send(player, "shop.hold-bow");
            return false;
        }
        ItemStack item = plugin.held(player, hand);
        BowState bow = plugin.items().read(item);
        Upgrade up = bow.type.upgrades.get(stat);
        int next = bow.level(stat) + 1;
        if (next > up.max) {
            plugin.messages().send(player, up.max == 0 ? "shop.no-upgrade" : "shop.max-level");
            return false;
        }
        String price = charge(player, Kind.UPGRADE, bow.type.id, "", up.priceOf(next), up.currency);
        if (price == null) {
            return false;
        }
        bow.level(stat, next);
        plugin.hold(player, hand, plugin.items().write(item, bow));
        plugin.messages().send(player, "shop.upgraded", "stat", plugin.messages().plain("stats." + stat.name().toLowerCase(Locale.ROOT)),
                "level", String.valueOf(next), "price", price);
        return true;
    }

    /** Price of a full refill; a bow that is half empty costs half of it. */
    public double refillPrice(BowState bow) {
        double part = 1D - (double) bow.left / bow.type.wearMax;
        return Math.ceil(bow.type.refillPrice * part * 100D) / 100D;
    }

    public boolean refill(Player player) {
        EquipmentSlot hand = plugin.bowHand(player);
        if (hand == null) {
            plugin.messages().send(player, "shop.hold-bow");
            return false;
        }
        ItemStack item = plugin.held(player, hand);
        BowState bow = plugin.items().read(item);
        if (bow.type.wear == Wear.NONE || bow.type.refillPrice < 0) {
            plugin.messages().send(player, "shop.no-refill");
            return false;
        }
        if (bow.left >= bow.type.wearMax) {
            plugin.messages().send(player, "shop.full");
            return false;
        }
        String price = charge(player, Kind.REFILL, bow.type.id, "", refillPrice(bow), bow.type.refillCurrency);
        if (price == null) {
            return false;
        }
        bow.left = bow.type.wearMax;
        plugin.hold(player, hand, plugin.items().write(item, bow));
        plugin.messages().send(player, "shop.refilled", "price", price);
        return true;
    }

    /** Checks everything and takes the money last. @return the shown price, or null when nothing was paid */
    private String charge(Player player, Kind kind, String bow, String mode, double base, String currency) {
        if (!player.hasPermission("bowfy.buy")) {
            plugin.messages().send(player, "general.no-permission");
            return null;
        }
        Economy economy = plugin.economy().resolve(currency);
        if (economy == null) {
            plugin.messages().send(player, "shop.no-economy");
            plugin.getLogger().warning("Currency '" + currency + "' is not available, nothing was sold");
            return null;
        }
        double price = price(economy, base);
        String shown = money(economy, price);
        if (economy.balance(player) < price) {
            plugin.messages().send(player, "shop.no-money", "price", shown, "balance", money(economy, economy.balance(player)));
            return null;
        }
        BowPurchaseEvent event = new BowPurchaseEvent(player, kind, bow, mode, price);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return null;
        }
        if (price > 0 && !economy.withdraw(player, price)) {
            plugin.messages().send(player, "shop.failed");
            return null;
        }
        return shown;
    }

    public static double price(Economy economy, double price) {
        return economy != null && economy.whole() ? Math.ceil(price) : price;
    }

    public String price(double base, String currency) {
        Economy economy = plugin.economy().resolve(currency);
        return money(economy, price(economy, base));
    }

    public boolean affordable(org.bukkit.OfflinePlayer player, double base, String currency) {
        Economy economy = plugin.economy().resolve(currency);
        return economy != null && economy.balance(player) >= price(economy, base);
    }

    public String money(Economy economy, double amount) {
        String number = amount == Math.rint(amount) ? String.format(Locale.US, "%,.0f", amount).replace(',', ' ')
                : String.format(Locale.US, "%,.2f", amount).replace(',', ' ');
        String id = economy == null ? "vault" : economy.id();
        return plugin.getConfig().getString("economy.format." + id, "{amount}$").replace("{amount}", number);
    }
}
