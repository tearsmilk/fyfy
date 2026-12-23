package me.tearsmilk.relogfy.economy;

import me.tearsmilk.relogfy.RelogFyPlugin;
import org.bukkit.OfflinePlayer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Fines and rewards on top of whatever economy is installed. */
public final class Money {

    private final RelogFyPlugin plugin;
    private final Set<String> missing = ConcurrentHashMap.newKeySet();

    public Money(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Economy economy(String currency) {
        Economy e = plugin.economy().resolve(currency);
        if (e == null && missing.add(String.valueOf(currency))) {
            plugin.getLogger().warning("No economy for the currency '" + (currency == null ? "default" : currency)
                    + "': nothing is paid or taken. Check economy.provider and that the plugin is installed");
        }
        return e;
    }

    public boolean give(OfflinePlayer player, double amount, String currency) {
        Economy e = economy(currency);
        double real = e == null ? 0D : round(e, amount);
        return real > 0D && e.deposit(player, real);
    }

    /**
     * @param spec a number or a percent of the balance: "100", "10%"
     * @return what was really taken: never more than the player has, 0 when nothing
     */
    public double take(OfflinePlayer player, String spec, String currency) {
        Economy e = economy(currency);
        if (e == null || spec == null) {
            return 0D;
        }
        double balance = e.balance(player);
        double amount;
        try {
            String s = spec.trim();
            amount = s.endsWith("%") ? balance * Double.parseDouble(s.substring(0, s.length() - 1).trim()) / 100D : Double.parseDouble(s);
        } catch (NumberFormatException ex) {
            plugin.getLogger().warning("'" + spec + "' is not an amount of money");
            return 0D;
        }
        amount = round(e, Math.min(amount, balance));
        return amount > 0D && e.withdraw(player, amount) ? amount : 0D;
    }

    private static double round(Economy e, double amount) {
        return e.whole() ? Math.floor(amount) : Math.floor(amount * 100D + 1.0E-6) / 100D;
    }

    public String format(double amount, String currency) {
        Economy e = plugin.economy().resolve(currency);
        String number = BigDecimal.valueOf(e == null ? amount : round(e, amount)).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        String form = plugin.getConfig().getString("economy.format." + (e == null ? "builtin" : e.id()));
        return form == null ? number : form.replace("{amount}", number);
    }
}
