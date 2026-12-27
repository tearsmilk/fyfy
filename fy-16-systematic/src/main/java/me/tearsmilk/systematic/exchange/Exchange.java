package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.PebbleTradeEvent;
import me.tearsmilk.systematic.money.Bank;
import me.tearsmilk.systematic.pebble.Carry;
import me.tearsmilk.systematic.util.Login;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.UUID;

/** Who wants pebbles says how many and what he pays for one; who has some sells them to him. Main thread. */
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
        broken(e);
        say(p, "exchange.failed");
        return false;
    }

    private void broken(IOException e) {
        plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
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
    public long least() {
        return Math.max(1, Math.round(settings().getDouble("min-price", 50_000) * 100));
    }

    public long most() {
        return Math.max(least(), Math.round(settings().getDouble("max-price", 10_000_000) * 100));
    }

    /** The menu of a new order starts with it: what others pay, or have paid. */
    public long usual() {
        long best = ledger.orders().stream().mapToLong(Ledger.Order::unit).max().orElse(ledger.average(System.currentTimeMillis()));
        return Math.max(least(), Math.min(most(), best));
    }

    /** Whether one may cost that; otherwise he is told why not. */
    public boolean price(Player p, long unit) {
        if (unit < least()) {
            say(p, "exchange.cheap", "min", plugin.cents(least()));
        } else if (unit > most()) {
            say(p, "exchange.dear", "max", plugin.cents(most()));
        } else {
            Bank bank = plugin.bank("");
            if (bank == null || !bank.whole() || unit % 100 == 0) {
                return true;
            }
            say(p, "exchange.whole");
        }
        return false;
    }

    public int largest() {
        return Math.max(1, settings().getInt("max-amount", 2304));
    }

    /** The money is taken now. @param unit hundredths for one. @return whether the order stands */
    public boolean order(Player p, int n, long unit) {
        if (stop(p) || !price(p, unit)) {
            return false;
        }
        int orders = settings().getInt("max-orders", 5);
        if (n < 1 || n > largest()) {
            say(p, "exchange.amount", "count", String.valueOf(largest()));
        } else if (ledger.orders().stream().filter(o -> o.buyer().equals(p.getUniqueId())).count() >= orders) {
            say(p, "exchange.most", "count", String.valueOf(orders));
        } else {
            switch (trades.order(p.getUniqueId(), p.getName(), n, unit)) {
                case NONE -> {
                    say(p, "exchange.ordered", "count", String.valueOf(n), "unit", plugin.cents(unit), "price", plugin.cents(n * unit));
                    plugin.sound(p, "done");
                    return true;
                }
                case MONEY -> say(p, "exchange.poor", "price", plugin.cents(n * unit), "balance", plugin.money(plugin.bank("").balance(p.getUniqueId())));
                case CLOSED -> say(p, "exchange.closed");
                default -> say(p, "exchange.failed");
            }
        }
        return false;
    }

    public void cancel(Player p, long order) {
        if (stop(p)) {
            return;
        }
        try {
            Ledger.Order o = ledger.order(order);
            if (ledger.cancel(order, p.getUniqueId())) {
                say(p, "exchange.cancelled", "price", plugin.cents(o.left() * o.unit()));
                pay();
            } else {
                say(p, "exchange.gone");
            }
        } catch (IOException e) {
            broken(p, e);
        }
    }

    /** @param unit what he was shown for one: he never gets less. @return whether they are sold */
    public boolean sell(Player p, long order, int n, long unit) {
        if (stop(p)) {
            return false;
        }
        int has = carry.count(p);
        Ledger.Order o = ledger.order(order);
        if (o == null || o.unit() != unit || o.left() < n) {
            say(p, "exchange.gone");
            return false;
        }
        if (n < 1 || has < n) {
            say(p, "exchange.few", "count", String.valueOf(has));
            return false;
        }
        if (!new PebbleTradeEvent(p, o.buyer(), n, n * unit / 100D).callEvent()) {
            say(p, "exchange.refused");
            return false;
        }
        try {
            p.saveData(); // his file has them for sure: after a crash they can be taken there
            long number = ledger.sell(p.getUniqueId(), p.getName(), n, order, carry.number(p));
            if (number == 0) {
                say(p, "exchange.gone");
                return false;
            }
            carry.remove(p, n);
            carry.save(p, number);
        } catch (IOException e) {
            return broken(p, e);
        }
        say(p, "exchange.sold", "count", String.valueOf(n), "price", plugin.cents(n * unit), "player", ledger.name(o.buyer()));
        plugin.sound(p, "done");
        pay();
        Player buyer = Bukkit.getPlayer(o.buyer());
        if (buyer != null) {
            deliver(buyer);
        }
        return true;
    }

    /** Everybody gets the money he is owed, also players who are away. */
    public void pay() {
        trades.payAll();
    }

    /** Orders nobody wanted end, the money goes back. */
    public void expire() {
        double days = settings().getDouble("expire-days", 7);
        if (days <= 0 || !trades.recover()) {
            return;
        }
        try {
            for (UUID who : ledger.expire(System.currentTimeMillis() - Math.round(days * 86_400_000L))) {
                Player p = Bukkit.getPlayer(who);
                if (p != null) {
                    say(p, "exchange.expired");
                }
            }
        } catch (IOException e) {
            broken(e);
        }
    }

    /** What waits for him: into the inventory, and what does not fit at his feet. Only when he has logged in and lives. */
    public void deliver(Player p) {
        UUID id = p.getUniqueId();
        int n = ledger.box(id);
        if (n == 0 || !plugin.pebbles().isReady() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || !Login.passed(p)) {
            return;
        }
        long bought = ledger.stats(id).newBought();
        int room = carry.room(p);
        try {
            long number = ledger.out(id, n, carry.number(p));
            carry.drop(p, n);
            carry.save(p, number);
            if (bought > 0) {
                ledger.told(id);
                say(p, "exchange.bought", "count", String.valueOf(bought));
            } else {
                say(p, "exchange.arrived", "count", String.valueOf(n));
            }
            if (room < n) {
                say(p, "exchange.dropped", "count", String.valueOf(n - room));
            }
            plugin.sound(p, "done");
        } catch (IOException e) {
            broken(p, e);
        }
    }

    /** He comes in: his inventory may be older than the journal when the server has died. */
    public void join(Player p) {
        UUID id = p.getUniqueId();
        try {
            for (Ledger.Op op : ledger.open(id, carry.number(p))) {
                if (op.delta() > 0) {
                    ledger.back(id, op);
                    plugin.getLogger().info(p.getName() + ": " + op.delta() + " pebbles did not reach him when the server died, he gets them now");
                } else {
                    int had = carry.remove(p, -op.delta());
                    carry.save(p, op.seq());
                    plugin.getLogger().info(p.getName() + ": " + had + " of " + -op.delta() + " pebbles he has sold or paid were still with him when the server died, they are taken now");
                }
            }
        } catch (IOException e) {
            broken(p, e);
        }
    }

    /** He has thrown them away, they are gone. */
    public void thrown(Player p, int n) {
        String where = p.getWorld().getName() + " " + p.getLocation().getBlockX() + " " + p.getLocation().getBlockY() + " " + p.getLocation().getBlockZ();
        plugin.getLogger().info(p.getName() + " has thrown away " + n + " pebbles at " + where + ", they are gone");
        try {
            ledger.thrown(p.getUniqueId(), p.getName(), n, where);
        } catch (IOException e) {
            broken(e);
        }
    }

    public void found(Player p, int n, String where) {
        try {
            ledger.found(p.getUniqueId(), p.getName(), n, where);
        } catch (IOException e) {
            broken(e);
        }
    }

    public boolean recover() {
        return trades.recover();
    }

    public Ledger ledger() {
        return ledger;
    }
}
