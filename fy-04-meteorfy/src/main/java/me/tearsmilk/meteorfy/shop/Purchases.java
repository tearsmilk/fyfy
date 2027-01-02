package me.tearsmilk.meteorfy.shop;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.meteor.Order;
import me.tearsmilk.meteorfy.meteor.Queue;
import org.bukkit.entity.Player;

import java.util.Locale;

/** The one place where money is exchanged for a summon (own shop, command, DeluxeMenus...). */
public final class Purchases {

    private final MeteorFyPlugin plugin;

    public Purchases(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Must run on the thread that owns the player. @return whether the summon was bought */
    public boolean buy(Player player, MeteorType type) {
        if (!type.sold) {
            plugin.messages().send(player, "shop.not-sold");
            return false;
        }
        if (!player.hasPermission("meteorfy.buy")) {
            plugin.messages().send(player, "general.no-permission");
            return false;
        }
        if (!plugin.finder().possible()) {
            plugin.messages().send(player, "shop.no-place");
            plugin.getLogger().warning("Nothing was sold: no world of landing.worlds is loaded, or there are no points");
            return false;
        }
        Economy economy = plugin.economy().resolve(type.currency);
        if (economy == null) {
            plugin.messages().send(player, "shop.no-economy");
            plugin.getLogger().warning("Type " + type.id + ": currency '" + type.currency + "' is not available, nothing was sold");
            return false;
        }
        double price = price(economy, type);
        String shown = money(economy, price);
        if (economy.balance(player) < price) {
            plugin.messages().send(player, "shop.no-money", "price", shown, "balance", money(economy, economy.balance(player)));
            return false;
        }
        Order order = Queue.order(type.id, player.getUniqueId(), player.getName(), price, economy.id());
        Queue.Result result = plugin.queue().add(order, true,
                () -> price <= 0 || economy.withdraw(player, price), () -> economy.deposit(player, price));
        switch (result) {
            case ADDED:
                if (economy == plugin.economy().builtIn()) {
                    plugin.economy().builtIn().save(); // the order is on the disk already, the payment must be too
                }
                plugin.messages().send(player, "shop.bought", "type", type.name, "price", shown,
                        "place", String.valueOf(plugin.queue().list().size()));
                return true;
            case FULL:
                plugin.messages().send(player, "queue.full");
                return false;
            case PLAYER_LIMIT:
                plugin.messages().send(player, "queue.player-limit", "max", String.valueOf(plugin.getConfig().getInt("queue.max-per-player", 2)));
                return false;
            default:
                plugin.messages().send(player, "shop.failed");
                return false;
        }
    }

    public double price(Economy economy, MeteorType type) {
        return economy != null && economy.whole() ? Math.ceil(type.price) : type.price;
    }

    public String price(MeteorType type) {
        Economy economy = plugin.economy().resolve(type.currency);
        return money(economy, price(economy, type));
    }

    public String money(Economy economy, double amount) {
        String number = amount == Math.rint(amount) ? String.format(Locale.US, "%,.0f", amount).replace(',', ' ')
                : String.format(Locale.US, "%,.2f", amount).replace(',', ' ');
        String id = economy == null ? "vault" : economy.id();
        return plugin.getConfig().getString("economy.format." + id, "{amount}$").replace("{amount}", number);
    }
}
