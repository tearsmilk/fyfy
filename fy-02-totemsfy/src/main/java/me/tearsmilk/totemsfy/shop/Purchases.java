package me.tearsmilk.totemsfy.shop;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.economy.Economy;
import me.tearsmilk.totemsfy.totem.Totem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;

/** The one place where money is exchanged for totems (own shop, command, DeluxeMenus...). */
public final class Purchases {

    private final TotemsFyPlugin plugin;

    public Purchases(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Must run on the thread that owns the player. @return whether the totems were bought */
    public boolean buy(Player player, Totem totem, int amount) {
        int max = Math.max(1, plugin.getConfig().getInt("shop.max-amount", 9));
        if (amount < 1 || amount > max) {
            plugin.messages().send(player, "shop.bad-amount", "max", String.valueOf(max));
            return false;
        }
        if (!totem.inShop) {
            plugin.messages().send(player, "shop.not-sold");
            return false;
        }
        if (!player.hasPermission("totemsfy.buy")) {
            plugin.messages().send(player, "general.no-permission");
            return false;
        }
        Economy economy = plugin.economy().resolve(totem.currency);
        if (economy == null) {
            plugin.messages().send(player, "shop.no-economy");
            plugin.getLogger().warning("Totem " + totem.id + ": currency '" + totem.currency + "' is not available, nothing was sold");
            return false;
        }
        // Totems do not stack, so each one needs its own slot. Checked before paying.
        int free = 0;
        for (ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.getType() == org.bukkit.Material.AIR) {
                free++;
            }
        }
        if (free < amount) {
            plugin.messages().send(player, "shop.no-space", "need", String.valueOf(amount), "free", String.valueOf(free));
            return false;
        }
        double price = price(economy, totem) * amount;
        String shown = money(economy, price);
        if (economy.balance(player) < price) {
            plugin.messages().send(player, "shop.no-money", "price", shown, "balance", money(economy, economy.balance(player)));
            return false;
        }
        if (price > 0 && !economy.withdraw(player, price)) {
            plugin.messages().send(player, "shop.failed");
            return false;
        }
        for (int i = 0; i < amount; i++) {
            player.getInventory().addItem(plugin.items().create(totem));
        }
        plugin.messages().send(player, "shop.bought", "totem", plugin.items().displayName(totem),
                "amount", String.valueOf(amount), "price", shown);
        return true;
    }

    public double price(Economy economy, Totem totem) {
        return economy != null && economy.whole() ? Math.ceil(totem.price) : totem.price;
    }

    public String price(Totem totem) {
        Economy economy = plugin.economy().resolve(totem.currency);
        return money(economy, price(economy, totem));
    }

    public String money(Economy economy, double amount) {
        String number = amount == Math.rint(amount) ? String.format(Locale.US, "%,.0f", amount).replace(',', ' ')
                : String.format(Locale.US, "%,.2f", amount).replace(',', ' ');
        String id = economy == null ? "vault" : economy.id();
        return plugin.getConfig().getString("economy.format." + id, "{amount}$").replace("{amount}", number);
    }
}
