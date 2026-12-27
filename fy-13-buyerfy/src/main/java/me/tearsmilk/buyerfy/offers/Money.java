package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.OfflinePlayer;

/** Pays and finds out what really happened: economies of other plugins say no, throw errors, or do both after they have paid. */
final class Money {

    enum Answer { PAID, REFUSED, UNCLEAR }

    private Money() {}

    /** Balances are rounded by some economies. */
    static boolean arrived(double before, double sum, double now) {
        return now >= before + sum - Math.max(0.005, Math.ulp(before + sum) * 2);
    }

    static Answer pay(Economy economy, OfflinePlayer player, double sum, double before) {
        synchronized (economy) { // two regions of Folia may pay at the same time, and not every economy is made for that
            boolean said;
            try {
                said = economy.deposit(player, sum);
            } catch (RuntimeException | LinkageError e) {
                said = false;
            }
            if (said) {
                return Answer.PAID;
            }
            double now = balance(economy, player);
            return Double.isNaN(now) ? Answer.UNCLEAR : arrived(before, sum, now) ? Answer.PAID : Math.abs(now - before) < 0.005 ? Answer.REFUSED : Answer.UNCLEAR;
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
