package me.tearsmilk.startyfy.identity;

import me.tearsmilk.startyfy.economy.Economy;
import org.bukkit.OfflinePlayer;

import java.io.IOException;

/** Money in other plugins: taken from the old account and paid into the new one, never overwritten. The log knows how far it is, so a crash neither doubles nor loses it. */
final class Purses {

    /** What the log keeps about one economy. */
    static final class State {
        final double sum;
        /** begun, owed (taken from the old one, surely not paid yet), paying, done */
        final String stage;
        /** What the new account had before the payment. */
        final double before;

        State(double sum, String stage, double before) {
            this.sum = sum;
            this.stage = stage;
            this.before = before;
        }
    }

    private static final double CENT = 0.005;

    private Purses() {}

    /** @return the sum that was moved @throws IOException when it is not complete and has to be called again */
    static double move(MoveLog log, Move m, Economy economy, OfflinePlayer from, OfflinePlayer to) throws IOException {
        State s = log.money(m, economy.id());
        if (s == null) {
            double sum = economy.balance(from);
            if (sum < CENT) {
                return 0;
            }
            s = new State(sum, "begun", 0);
            log.money(m, economy.id(), s);
        }
        if (s.stage.equals("begun")) {
            if (economy.balance(from) > s.sum - CENT && !economy.withdraw(from, s.sum)) {
                throw new IOException(economy.id() + " does not give out " + s.sum + " of " + m.from);
            }
            s = new State(s.sum, "owed", 0);
            log.money(m, economy.id(), s);
        }
        boolean crashed = s.stage.equals("paying"); // only then the balance has to tell whether it was paid
        if (s.stage.equals("owed")) {
            s = new State(s.sum, "paying", economy.balance(to));
            log.money(m, economy.id(), s);
        }
        if (s.stage.equals("paying")) {
            if (!(crashed && economy.balance(to) > s.before + s.sum - CENT) && !economy.deposit(to, s.sum)) {
                log.money(m, economy.id(), new State(s.sum, "owed", 0));
                throw new IOException(economy.id() + " does not take " + s.sum + " for " + m.to + ", " + m.from + " has paid it already");
            }
            s = new State(s.sum, "done", s.before);
            log.money(m, economy.id(), s);
        }
        return s.sum;
    }
}
