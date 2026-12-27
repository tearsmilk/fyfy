package me.tearsmilk.buyerfy.economy;

import me.tearsmilk.buyerfy.hook.Pebbles;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Pebbles of Systematic as the currency of goods (currency: pebbles, or pay: pebbles): the buyer pays with pebbles in the
 * hand. Only when it is asked for by name, "auto" never means it. Whole pieces.
 */
public final class PebblesEconomy implements Economy {

    @Override
    public String id() {
        return "pebbles";
    }

    @Override
    public boolean available() {
        return Pebbles.ready();
    }

    /** What he carries; NaN away from the main thread or when he is away, then a sale is compared again later. */
    @Override
    public double balance(OfflinePlayer player) {
        Player p = Bukkit.getPlayer(player.getUniqueId());
        int n = p == null ? -1 : Pebbles.count(p);
        return n < 0 ? Double.NaN : n;
    }

    @Override
    public boolean withdraw(OfflinePlayer player, double amount) {
        Player p = Bukkit.getPlayer(player.getUniqueId());
        int n = (int) Math.ceil(amount);
        return p != null && n >= 0 && amount < Integer.MAX_VALUE && (n == 0 || Pebbles.take(p, n, "BuyerFy"));
    }

    @Override
    public boolean deposit(OfflinePlayer player, double amount) {
        int n = (int) Math.floor(amount);
        return n >= 0 && amount < Integer.MAX_VALUE && (n == 0 || Pebbles.give(player.getUniqueId(), player.getName(), n, "BuyerFy"));
    }

    @Override
    public boolean whole() {
        return true;
    }
}
