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
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finishes sales the server died in. Two questions: whether the money had arrived, that says the balance from just
 * before the payment; and whether the inventory of the player knows the sale, that says the mark in his data.
 */
public final class Settler implements Listener {

    private final BuyerFyPlugin plugin;
    /** Whoever left a moment ago, and when. */
    private final Map<UUID, Long> gone = new ConcurrentHashMap<>();
    /** The time of his last sale in the data of the player. The game saves it together with the inventory. */
    private final NamespacedKey mark;

    public Settler(BuyerFyPlugin plugin) {
        this.plugin = plugin;
        this.mark = new NamespacedKey(plugin, "last-sale");
    }

    /** 0 when he has never sold anything. */
    long mark(Player p) {
        Long time = p.getPersistentDataContainer().get(mark, PersistentDataType.LONG);
        return time == null ? 0 : time;
    }

    void mark(Player p, long time) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.LONG, time);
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

    /** Before he can touch anything, and before other plugins give or take money. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        check(event.getPlayer());
    }

    /** The game saves him right after this. The log says so a little later, when it is surely true; until then nothing is lost but a line. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        long now = System.nanoTime();
        gone.put(id, now);
        plugin.sched().globalLater(() -> {
            if (gone.remove(id, now) && Bukkit.getPlayer(id) == null) { // otherwise he was here again: his next leave counts
                plugin.market().left(id);
            }
        }, 200L);
    }

    /**
     * After a crash his inventory is as old as his last save: what he has sold since is in it again, and the money is
     * there too. So those items go once more. What is not there he got after that save, it went with the crash. On his thread.
     */
    public void check(Player p) {
        List<Sale> sales = plugin.market().doubtful(p.getUniqueId());
        long known = mark(p);
        sales.removeIf(s -> s.time <= known);
        int taken = 0;
        for (Sale s : sales) {
            for (Sale.Part part : s.parts) {
                taken += take(p, part);
            }
        }
        if (!sales.isEmpty()) {
            mark(p, Math.max(known, plugin.market().last(p.getUniqueId())));
            plugin.getLogger().info("The inventory of " + p.getName() + " was saved before the crash and did not know his last sales (" + sales.size() + "). Items taken once more: " + taken);
        }
        if (!plugin.market().doubtful(p.getUniqueId()).isEmpty()) {
            p.saveData(); // once after a crash: from now on his data know
            plugin.market().certain(p.getUniqueId());
        }
        settle(p.getUniqueId());
    }

    /** @return how many pieces were still there */
    private int take(Player p, Sale.Part part) {
        Matcher matcher = part.season ? plugin.allSeasonMatcher() : plugin.matcher();
        int rest = part.amount;
        ItemStack[] storage = p.getInventory().getStorageContents();
        for (int slot = storage.length - 1; slot >= 0 && rest > 0; slot--) {
            ItemStack item = storage[slot];
            if (item != null && matcher.find(item).stream().anyMatch(g -> g.key.equals(part.key))) {
                int n = Math.min(rest, item.getAmount());
                ItemStack left = item.clone();
                left.setAmount(item.getAmount() - n);
                p.getInventory().setItem(slot, n == item.getAmount() ? null : left);
                rest -= n;
            }
        }
        return part.amount - rest;
    }

    /** The server stops: with the sales of everybody who is here. */
    public void saveAll() {
        for (UUID id : plugin.market().sold()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.saveData();
            }
        }
    }
}
