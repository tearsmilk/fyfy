package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.economy.Economy;
import org.bukkit.OfflinePlayer;

/** Takes money and finds out what really happened: economies of other plugins say no, throw errors, or do both after they have taken it. */
final class Payer {

    enum Answer {
        TAKEN, REFUSED,
        /** The balance has changed in a way that fits neither. */
        UNCLEAR
    }

    private Payer() {}

    private static double slack(double n) {
        return Math.max(0.005, Math.ulp(n) * 2); // balances are rounded by some economies
    }

    static boolean gone(double before, double price, double now) {
        return now <= before - price + slack(before);
    }

    static Answer take(Economy economy, OfflinePlayer player, double price, double before) {
        synchronized (economy) { // Folia: two regions pay at the same time, and not every economy is made for that
            boolean said;
            try {
                said = economy.withdraw(player, price);
            } catch (RuntimeException | LinkageError e) {
                said = false;
            }
            if (said) {
                return Answer.TAKEN;
            }
            double now = balance(economy, player);
            return Double.isNaN(now) ? Answer.UNCLEAR : gone(before, price, now) ? Answer.TAKEN : Math.abs(now - before) < slack(before) ? Answer.REFUSED : Answer.UNCLEAR;
        }
    }

    static boolean back(Economy economy, OfflinePlayer player, double price) {
        synchronized (economy) {
            try {
                return economy.deposit(player, price);
            } catch (RuntimeException | LinkageError e) {
                return false;
            }
        }
    }

    /** NaN when it cannot be asked. */
    static double balance(Economy economy, OfflinePlayer player) {
        try {
            return economy.balance(player);
        } catch (RuntimeException | LinkageError e) {
            return Double.NaN;
        }
    }
}
