package me.tearsmilk.systematic.exchange;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.pebble.Carry;
import me.tearsmilk.systematic.util.Login;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.UUID;

/** The journal and the players: what waits for them, and what their inventories do not know after a crash. Main thread. */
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

    private void broken(Player p, IOException e) {
        broken(e);
        say(p, "exchange.failed");
    }

    private void broken(IOException e) {
        plugin.getLogger().severe("data/exchange.txt cannot be written, is the disk full? " + e);
    }

    /** Everybody gets the money he is owed from old orders, also players who are away. */
    public void pay() {
        trades.closeOrders();
        trades.payAll();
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

    public Ledger ledger() {
        return ledger;
    }
}
