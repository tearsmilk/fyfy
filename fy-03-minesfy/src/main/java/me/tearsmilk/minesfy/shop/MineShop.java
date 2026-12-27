package me.tearsmilk.minesfy.shop;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.mine.MineType;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Selling the next spawn and an immediate reset. Every menu and command ends up here. */
public final class MineShop {

    private final MinesFyPlugin plugin;

    public MineShop(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    public Economy economy() {
        return plugin.economy().resolve(plugin.getConfig().getString("shop.currency", "default"));
    }

    public double resetPrice(Mine m) {
        return m.resetPrice >= 0 ? m.resetPrice : plugin.getConfig().getDouble("shop.reset-price", 2500);
    }

    public String money(Economy economy, double amount) {
        double shown = economy != null && economy.whole() ? Math.ceil(amount) : amount;
        String number = String.format(Locale.US, shown == Math.rint(shown) ? "%,.0f" : "%,.2f", shown).replace(',', ' ');
        String format = plugin.getConfig().getString("economy.format." + (economy == null ? "vault" : economy.id())); // an older file does not know all of them, the jar does
        if ("&#FF4D6D{amount} ♦".equals(format)) {
            format = "&#B57EDC{amount} ✦"; // the untouched old look of rubies: they are amethysts now
        }
        return (format == null ? "{amount}$" : format).replace("{amount}", number);
    }

    private boolean allowed(Player player, Mine m) {
        if (!plugin.store().registered(m) || !m.shop || !plugin.getConfig().getBoolean("shop.enabled", true)) {
            plugin.messages().send(player, "shop.closed");
            return false;
        }
        if (!player.hasPermission("minesfy.shop") || !plugin.service().mayMine(player, m)) {
            plugin.messages().send(player, "general.no-permission");
            return false;
        }
        return true;
    }

    private boolean charge(Player player, double price) {
        Economy economy = economy();
        if (economy == null) {
            plugin.messages().send(player, "shop.no-economy");
            return false;
        }
        if (economy.balance(player) < price) {
            plugin.messages().send(player, "shop.no-money", "price", money(economy, price), "balance", money(economy, economy.balance(player)));
            return false;
        }
        if (price > 0 && !economy.withdraw(player, price)) {
            plugin.messages().send(player, "shop.failed");
            return false;
        }
        return true;
    }

    /** Buy the type that comes after the next reset. Runs on the player's thread. */
    public boolean buyType(Player player, Mine m, MineType type) {
        if (!allowed(player, m)) {
            return false;
        }
        if (type == null || !type.usable() || !m.types.containsKey(type.id) && !plugin.getConfig().getBoolean("shop.sell-all-types", false)) {
            plugin.messages().send(player, "shop.not-sold");
            return false;
        }
        double price = plugin.store().price(type);
        synchronized (m) { // the check, the payment and the queue belong together
            int limit = plugin.getConfig().getInt("shop.queue-limit", 5);
            int own = 0;
            for (Mine.Order o : m.queue) {
                own += o.player.equals(player.getName()) ? 1 : 0;
            }
            if (m.queue.size() >= limit) {
                plugin.messages().send(player, "shop.queue-full", "limit", String.valueOf(limit));
                return false;
            }
            if (own >= plugin.getConfig().getInt("shop.queue-limit-per-player", 2)) {
                plugin.messages().send(player, "shop.own-limit");
                return false;
            }
            if (!charge(player, price)) {
                return false;
            }
            Economy economy = economy();
            m.queue.add(new Mine.Order(type.id, player.getName(), player.getUniqueId(),
                    economy != null && economy.whole() ? Math.ceil(price) : price, economy == null ? "default" : economy.id()));
        }
        plugin.store().saveState();
        plugin.messages().send(player, "shop.bought-type", "type", type.name, "mine", m.name, "price", money(economy(), price),
                "position", String.valueOf(m.queue.size()));
        plugin.service().announce(m, "shop.announce-type", "player", player.getName(), "type", type.name,
                "rarity", plugin.store().rarity(type.rarity).name);
        plugin.displays().update(m);
        return true;
    }

    /** Buy a reset that starts now. */
    public boolean buyReset(Player player, Mine m) {
        if (!allowed(player, m)) {
            return false;
        }
        synchronized (m) {
            long wait = m.lastPaidReset + plugin.getConfig().getLong("shop.reset-cooldown", 60) * 1000L - System.currentTimeMillis();
            if (wait > 0) {
                plugin.messages().send(player, "shop.reset-cooldown", "time", String.valueOf((wait + 999) / 1000));
                return false;
            }
            if (m.resetting || m.world() == null || plugin.service().chances(m).isEmpty() && m.queue.isEmpty()) {
                plugin.messages().send(player, "shop.reset-busy");
                return false;
            }
            if (!charge(player, resetPrice(m))) {
                return false;
            }
            m.lastPaidReset = System.currentTimeMillis();
            if (!plugin.service().reset(m, null)) { // cannot happen after the checks above, but money is money
                Economy economy = economy();
                if (economy != null) {
                    economy.deposit(player, resetPrice(m));
                }
                plugin.messages().send(player, "shop.reset-busy");
                return false;
            }
        }
        plugin.messages().send(player, "shop.bought-reset", "mine", m.name, "price", money(economy(), resetPrice(m)));
        plugin.service().announce(m, "shop.announce-reset", "player", player.getName());
        return true;
    }
}
