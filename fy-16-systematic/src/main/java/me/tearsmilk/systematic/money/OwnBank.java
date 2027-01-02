package me.tearsmilk.systematic.money;

import me.tearsmilk.systematic.exchange.Ledger;

import java.io.IOException;
import java.util.UUID;

/** When there is no other money on the server. It lies in the journal of the exchange. */
public final class OwnBank implements Bank {

    private final Ledger ledger;

    public OwnBank(Ledger ledger) {
        this.ledger = ledger;
    }

    @Override
    public String id() {
        return "builtin";
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public double balance(UUID player) {
        return ledger.money(player) / 100D;
    }

    public boolean set(UUID player, double sum) {
        try {
            return ledger.money(player, Math.round(sum * 100));
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public boolean take(UUID player, double sum) {
        return set(player, balance(player) - sum);
    }

    @Override
    public boolean give(UUID player, double sum) {
        return set(player, balance(player) + sum);
    }

    @Override
    public boolean whole() {
        return false;
    }
}
