package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.economy.Economy;
import org.bukkit.OfflinePlayer;

/** Prices and sums. */
public final class Money {

    private final StartyFyPlugin plugin;

    public Money(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    Economy economy() {
        return plugin.economy().resolve(null);
    }

    /** A positive sum with at most two digits after the point, or -1. */
    static double parse(String text) {
        try {
            double d = Double.parseDouble(text.replace(',', '.'));
            return d > 0 && d <= 1e12 && Math.abs(d * 100 - Math.rint(d * 100)) < 1e-4 && text.matches("[0-9.,]+") ? Math.rint(d * 100) / 100 : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    String show(double sum) {
        String n = sum == Math.rint(sum) ? String.format(java.util.Locale.ROOT, "%,d", (long) sum) : String.format(java.util.Locale.ROOT, "%,.2f", sum);
        return plugin.messages().get("money.format", "sum", n.replace(',', ' '));
    }

    double balance(OfflinePlayer p) {
        Economy e = economy();
        return e == null ? 0 : e.balance(p);
    }

    /** Takes the price. Free things always work, also without an economy. */
    boolean take(OfflinePlayer p, double price) {
        Economy e = price <= 0 ? null : economy();
        return price <= 0 || e != null && e.withdraw(p, price);
    }

    void giveBack(OfflinePlayer p, double price) {
        Economy e = price <= 0 ? null : economy();
        if (e != null && !e.deposit(p, price)) {
            plugin.getLogger().severe("Could not give " + price + " back to " + p.getName());
        }
    }
}
