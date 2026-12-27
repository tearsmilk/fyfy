package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.PebbleTradeEvent;
import me.tearsmilk.systematic.money.Bank;
import me.tearsmilk.systematic.pebble.Carry;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** The market of the players for pebbles: everybody sells for his own price. Main thread. */
public final class Exchange {

    private final SystematicPlugin plugin;
    private final Ledger ledger;
    private final Trades trades;
    private final Carry carry;

    public Exchange(SystematicPlugin plugin, Ledger ledger, Trades trades, Carry carry) {
        this.plugin = plugin;
        this.ledger = ledger;
        this.trades = trades;
        this.carry = carry;
    }

    private void say(Player p, String path, String... values) {
        plugin.messages().send(p, path, values);
    }

    private boolean broken(Player p, IOException e) {
        plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
        say(p, "exchange.failed");
        return false;
    }

    private ConfigurationSection settings() {
        return plugin.pebbles().settings();
    }

    /** In creative mode the game of the player says what he has. */
    private boolean stop(Player p) {
        if (!plugin.pebbles().isReady() || plugin.bank("") == null || !trades.recover()) {
            say(p, "exchange.closed");
            return true;
        }
        if (p.getGameMode() == GameMode.CREATIVE && !p.hasPermission("systematic.admin")) {
            say(p, "exchange.creative");
            return true;
        }
        return false;
    }

    /** Hundredths. */
    public long lowest() {
        return Math.max(1, Math.round(settings().getDouble("price.min", 1) * 100));
    }

    public long highest() {
        return Math.max(lowest(), Math.round(settings().getDouble("price.max", 100_000) * 100));
    }

    /** What a seller sees first: a little below the cheapest is up to him. */
    public long suggested() {
        long now = ledger.lowest() > 0 ? ledger.lowest() : ledger.average(System.currentTimeMillis());
        return price(now > 0 ? now : Math.round(settings().getDouble("price.start", 250) * 100));
    }

    /** Inside of the limits and without fractions where the money has none. */
    public long price(long cents) {
        Bank bank = plugin.bank("");
        long in = Math.max(lowest(), Math.min(highest(), cents));
        return bank != null && bank.whole() ? Math.max(100, in / 100 * 100) : in;
    }

    /** For putting them up, hundredths. */
    public long fee(int n, long unit) {
        return trades.fee(n, unit, settings().getDouble("listing-fee", 0));
    }

    public long cost(List<Ledger.Fill> fills) {
        return trades.cost(fills);
    }

    /** @param unit hundredths for one. @return whether they are for sale now */
    public boolean sell(Player p, int n, long unit) {
        if (stop(p)) {
            return false;
        }
        int has = carry.count(p);
        int most = settings().getInt("max-offers", 7);
        if (n < 1 || has < n) {
            say(p, "exchange.few", "count", String.valueOf(has));
        } else if (unit != price(unit)) {
            say(p, "exchange.price", "min", plugin.cents(lowest()), "max", plugin.cents(highest()));
        } else if (ledger.offers().stream().filter(o -> o.seller().equals(p.getUniqueId())).count() >= most) {
            say(p, "exchange.most", "count", String.valueOf(most));
        } else {
            Trades.Result r = trades.sell(p.getUniqueId(), p.getName(), n, unit, settings().getDouble("listing-fee", 0), carry.number(p));
            if (r.no() == Trades.No.NONE) {
                carry.remove(p, n);
                carry.save(p, r.id());
                say(p, "exchange.offered", "count", String.valueOf(n), "unit", plugin.cents(unit), "price", plugin.cents(n * unit));
                plugin.sound(p, "done");
                return true;
            }
            why(p, r.no(), fee(n, unit));
        }
        return false;
    }

    private void why(Player p, Trades.No no, long cost) {
        switch (no) {
            case CHANGED -> say(p, "exchange.changed");
            case MONEY -> say(p, "exchange.poor", "price", plugin.cents(cost), "balance", plugin.money(plugin.bank("").balance(p.getUniqueId())));
            case CLOSED -> say(p, "exchange.closed");
            default -> say(p, "exchange.failed");
        }
    }

    public void cancel(Player p, long offer) {
        if (stop(p)) {
            return;
        }
        try {
            if (ledger.cancel(offer, p.getUniqueId())) {
                say(p, "exchange.cancelled");
                empty(p);
            } else {
                say(p, "exchange.gone");
            }
        } catch (IOException e) {
            broken(p, e);
        }
    }

    /** @param cost what he was shown, hundredths: he never pays more. @return whether he has them */
    public boolean buy(Player p, List<Ledger.Fill> fills, long cost) {
        if (stop(p)) {
            return false;
        }
        int n = fills.stream().mapToInt(Ledger.Fill::n).sum();
        if (n > 0 && !new PebbleTradeEvent(p, n, cost / 100D).callEvent()) {
            say(p, "exchange.refused");
            return false;
        }
        Trades.Result r = trades.buy(p.getUniqueId(), p.getName(), fills, cost);
        if (r.no() != Trades.No.NONE) {
            why(p, r.no(), cost);
            return false;
        }
        say(p, "exchange.bought", "count", String.valueOf(n), "price", plugin.cents(cost));
        plugin.sound(p, "done");
        empty(p);
        pay();
        return true;
    }

    /** Offers nobody wanted go back to their sellers. */
    public void expire() {
        double days = settings().getDouble("expire-days", 7);
        if (days <= 0 || !trades.recover()) {
            return;
        }
        try {
            for (UUID seller : ledger.expire(System.currentTimeMillis() - Math.round(days * 86_400_000L))) {
                Player p = Bukkit.getPlayer(seller);
                if (p != null) {
                    say(p, "exchange.expired");
                    empty(p);
                }
            }
        } catch (IOException e) {
            plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
        }
    }

    /** Sellers get their money, whoever is here is told. */
    public void pay() {
        trades.payAll((seller, cents) -> {
            Player p = Bukkit.getPlayer(seller);
            if (p != null) {
                news(p);
            }
        });
    }

    /** What was sold since he was told the last time. */
    public void news(Player p) {
        Ledger.Stats s = ledger.stats(p.getUniqueId());
        if (s.newSold() > 0) {
            try {
                ledger.told(p.getUniqueId());
                say(p, "exchange.sold", "count", String.valueOf(s.newSold()), "price", plugin.cents(s.newEarned()));
                plugin.sound(p, "done");
            } catch (IOException e) {
                broken(p, e);
            }
        }
    }

    /** The box into his inventory, as much as fits. @return whether there is nothing left in it */
    public boolean empty(Player p) {
        int in = ledger.box(p.getUniqueId());
        int n = Math.min(in, carry.room(p));
        if (n > 0) {
            try {
                long number = ledger.out(p.getUniqueId(), n, carry.number(p));
                carry.add(p, n);
                carry.save(p, number);
            } catch (IOException e) {
                return broken(p, e);
            }
        }
        if (n < in) {
            say(p, "exchange.box", "count", String.valueOf(in - n));
        }
        return n == in;
    }

    /** He comes in: his inventory may be older than the journal when the server has died. */
    public void join(Player p) {
        UUID id = p.getUniqueId();
        long number = carry.number(p);
        try {
            for (Ledger.Op op : ledger.open(id, number)) {
                if (op.delta() > 0) {
                    ledger.back(id, op);
                    plugin.getLogger().info(p.getName() + ": " + op.delta() + " pebbles did not reach him when the server died, they are in his box again");
                } else {
                    int want = -op.delta();
                    int had = carry.remove(p, want);
                    if (had < want) {
                        ledger.missing(id, op, want - had);
                    }
                    carry.save(p, op.seq());
                    plugin.getLogger().info(p.getName() + ": " + had + " pebbles that he has put up for sale were still with him when the server died, they are taken now");
                }
            }
        } catch (IOException e) {
            broken(p, e);
        }
        if (ledger.box(id) > 0) {
            say(p, "exchange.box", "count", String.valueOf(ledger.box(id)));
        }
    }

    public void found(Player p, int n, String where) {
        try {
            ledger.found(p.getUniqueId(), p.getName(), n, where);
        } catch (IOException e) {
            plugin.getLogger().warning("data/exchange.txt cannot be written: " + e);
        }
    }

    public boolean recover() {
        return trades.recover();
    }

    public Ledger ledger() {
        return ledger;
    }
}
