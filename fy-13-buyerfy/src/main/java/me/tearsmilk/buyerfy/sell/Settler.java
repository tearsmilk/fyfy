package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.core.Sale;
import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.UUID;

/**
 * Finishes sales the server died in. The items were gone, the question is only whether the money had arrived: the
 * balance from just before the payment answers it, once.
 */
public final class Settler implements Listener {

    private static final String RETURNED = "back ";

    private final BuyerFyPlugin plugin;
    /** The line of the sale in the data of the player, saved by the game together with the inventory. */
    private final NamespacedKey mark;

    public Settler(BuyerFyPlugin plugin) {
        this.plugin = plugin;
        this.mark = new NamespacedKey(plugin, "sale");
    }

    void mark(Player p, Sale s) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.STRING, s.line());
    }

    /** Saved together with the items that are back. */
    void markReturned(Player p, Sale s) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.STRING, RETURNED + s.line());
    }

    void unmark(Player p) {
        p.getPersistentDataContainer().remove(mark);
    }

    /** Only what this kind of economy has to answer. */
    public void settle(Class<? extends Economy> kind) {
        plugin.market().unsure().stream().filter(s -> kind.isInstance(plugin.economy().resolve(s.economy))).forEach(this::settle);
    }

    /** Everybody's. Any thread, again and again: an economy may come later than this plugin. */
    public void settle() {
        plugin.market().unsure().forEach(this::settle);
    }

    /** @param player only his. @return whether nothing of him is open any more */
    public boolean settle(UUID player) {
        plugin.market().unsure().stream().filter(s -> s.player.equals(player)).forEach(this::settle);
        return !plugin.market().unsure(player);
    }

    private synchronized void settle(Sale s) {
        Market market = plugin.market();
        Economy economy = market.unsure().contains(s) ? plugin.economy().resolve(s.economy) : null;
        if (economy == null) {
            return;
        }
        double now = Payer.balance(economy, Bukkit.getOfflinePlayer(s.player));
        if (Double.isNaN(now)) {
            return;
        }
        boolean had = Payer.arrived(s.before, s.sum, now);
        if (!had) {
            try {
                market.again(s, now);
            } catch (IOException e) {
                return;
            }
            if (Payer.pay(economy, Bukkit.getOfflinePlayer(s.player), s.sum, now) != Payer.Answer.PAID) {
                return; // the next try compares again
            }
        }
        market.settled(s);
        plugin.getLogger().info("The sale " + s.id + " of " + s.name + " was not finished (" + s.sum + ", " + s.economy + "): "
                + (had ? "the money had arrived." : "the money had not arrived and is paid now."));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        check(event.getPlayer());
    }

    /** On the thread of the player. */
    public void check(Player p) {
        String line = p.getPersistentDataContainer().get(mark, PersistentDataType.STRING);
        try {
            for (Sale s : plugin.market().returning(p.getUniqueId())) {
                // the mark of the sale itself: the items never got back into his data
                plugin.market().returned(s, line == null || line.startsWith(RETURNED) || !line.contains(s.id));
            }
        } catch (IOException e) {
            return; // the mark stays, the next join tries again
        }
        settle(p.getUniqueId()); // before other plugins give or take money
        if (line != null && line.startsWith(RETURNED)) {
            unmark(p);
            return;
        }
        if (line == null) {
            return;
        }
        try {
            Sale s = Sale.read(line.split("\t", -1));
            s.player = p.getUniqueId(); // he may have a new id since
            if (plugin.market().missing(s)) {
                Economy economy = plugin.economy().resolve(s.economy);
                double now = economy == null ? Double.NaN : Payer.balance(economy, p);
                if (Double.isNaN(now)) {
                    return; // the mark stays until the economy is back
                }
                s.before = now;
                plugin.market().found(s);
                settle(s);
            }
            unmark(p);
        } catch (IOException e) {
            // the console knows; the next join tries again
        } catch (RuntimeException e) {
            plugin.getLogger().warning("The mark of an unfinished sale of " + p.getName() + " cannot be read and is dropped: " + line);
            unmark(p);
        }
    }

    /** Whether a sale from before a crash still waits for its economy. */
    boolean marked(Player p) {
        return p.getPersistentDataContainer().has(mark, PersistentDataType.STRING);
    }
}
