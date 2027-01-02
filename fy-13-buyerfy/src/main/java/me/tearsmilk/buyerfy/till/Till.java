package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.api.BuyerSellEvent;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

/**
 * Sells one kind of item at a time for a section of the buyer with goods and rounds of its own (special offers, black
 * market). Items go, the sale is written down, the money comes; whatever happens in between, he has either his items or
 * the money, and never both. The section decides what is bought, for how much and what is said.
 */
public final class Till implements Listener {

    /** Everyone of them: an open sale of one makes the balance unclear for the others. */
    private static final List<Till> ALL = new CopyOnWriteArrayList<>();
    private final BuyerFyPlugin plugin;
    private final SaleBook book;
    /** For messages to the owner. */
    private final String file;
    /** The number of his last sale here in the data of the player. The game saves it together with the inventory. */
    private final NamespacedKey mark;
    private final Map<UUID, Long> lastSale = new ConcurrentHashMap<>();
    /** Whoever left a moment ago, and when. */
    private final Map<UUID, Long> gone = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /**
     * @param file in the folder of the plugin
     * @param mark name of the number in the data of a player, no two sections have the same
     */
    public Till(BuyerFyPlugin plugin, String file, String mark) {
        this.plugin = plugin;
        this.file = file;
        this.mark = new NamespacedKey(plugin, mark);
        try {
            book = new SaleBook(new File(plugin.getDataFolder(), file), t -> plugin.getLogger().warning(t));
        } catch (IOException e) {
            throw new IllegalStateException(file + " cannot be read or written: " + e.getMessage(), e);
        }
    }

    /** In onEnable. What a crash has left open is ended now or as soon as there is an economy. */
    public void start() {
        ALL.add(this);
        settle();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.sched().globalTimer(this::settle, 100L); // an economy may come later than this plugin
        plugin.sched().globalTimer(this::sync, 20L);
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            plugin.sched().entity(p, () -> check(p));
        }
    }

    /** The server stops: with the inventories of everybody who has sold something. */
    public void close() {
        closed = true;
        ALL.remove(this);
        boolean saved = true;
        for (UUID id : book.unknown()) {
            Player p = Bukkit.getPlayer(id);
            try {
                if (p != null) {
                    p.saveData();
                }
            } catch (RuntimeException | LinkageError e) {
                saved = false; // the next start compares
            }
        }
        book.close(saved);
    }

    private void sync() {
        if (!closed) {
            plugin.io(() -> {
                try {
                    book.sync();
                } catch (IOException e) {
                    plugin.getLogger().log(Level.WARNING, file + " is not on the disk yet", e);
                }
            });
        }
    }

    public SaleBook book() {
        return book;
    }

    // ---------------------------------------------------------------- selling

    /** What has to be true before anything is asked about the goods; he is told what is not. */
    public boolean may(Player p) {
        String no = p.hasPermission("buyerfy.sell") ? plugin.places().why(p) : "general.no-permission";
        if (no == null && p.getGameMode() == GameMode.CREATIVE && !plugin.getConfig().getBoolean("sell.in-creative", false)) {
            no = "sell.creative";
        }
        if (no != null) {
            plugin.messages().send(p, no);
            return false;
        }
        long nano = System.nanoTime();
        Long last = lastSale.get(p.getUniqueId());
        if (closed || p.isDead() || last != null && nano - last < plugin.getConfig().getLong("sell.cooldown-millis", 100) * 1_000_000L) {
            return false;
        }
        lastSale.put(p.getUniqueId(), nano);
        return true;
    }

    /** After the money has arrived. */
    public interface Paid {
        void on(Economy economy);
    }

    private void say(Player p, String path) {
        plugin.messages().send(p, path);
    }

    /**
     * On the thread of the player, in one go. When it does not work he is told why, and has everything as before.
     *
     * @param key      see {@link Goods#item}
     * @param round    the one he has seen
     * @param currency "" = the usual one
     */
    public void sell(Player p, String key, long round, int amount, double sum, String currency, Paid paid) {
        UUID id = p.getUniqueId();
        for (Till t : ALL) {
            if (!t.settle(id)) {
                say(p, "sell.unfinished");
                return;
            }
        }
        if (!plugin.settler().settle(id)) {
            say(p, "sell.unfinished");
            return;
        }
        Economy economy = plugin.economy().resolve(currency);
        if (economy == null) {
            say(p, "sell.no-economy");
            return;
        }
        BuyerSellEvent event = new BuyerSellEvent(p, Collections.singletonMap(key, amount), Collections.<String, Integer>emptyMap(), sum, economy.id());
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            say(p, "sell.cancelled");
            return;
        }
        double before = Money.balance(economy, p);
        if (Double.isNaN(before)) {
            say(p, "sell.no-economy");
            return;
        }
        Map<Integer, ItemStack> old = take(p, key, amount);
        if (old == null) { // a listener has moved them
            say(p, "sell.moved");
            return;
        }
        SaleBook.Sale sale;
        try {
            sale = book.sold(id, p.getName(), economy.id(), sum, before, round, key, amount, Clock.now());
        } catch (IOException e) {
            plugin.getLogger().severe("A sale of " + p.getName() + " could not be written into " + file + ", he keeps his items: " + e.getMessage());
            back(p, old);
            say(p, "sell.failed");
            return;
        }
        long known = mark(p);
        mark(p, sale.time);
        switch (Money.pay(economy, p, sum, before)) {
            case PAID:
                book.paid(sale);
                plugin.sound(p, "sold");
                paid.on(economy);
                break;
            case REFUSED:
                book.refused(sale);
                mark(p, known);
                back(p, old);
                say(p, "sell.failed");
                break;
            default:
                plugin.getLogger().warning("The economy " + economy.id() + " did not say whether it paid " + sum + " to " + p.getName() + ". The balance is compared again soon.");
                say(p, "sell.unfinished");
        }
    }

    /** @return the slots as they were, null when there were not enough; then nothing was taken */
    private static Map<Integer, ItemStack> take(Player p, String key, int amount) {
        if (Goods.count(p, key) < amount) {
            return null;
        }
        Map<Integer, ItemStack> old = new HashMap<>();
        int rest = amount;
        for (int slot = 35; slot >= 0 && rest > 0; slot--) { // the hotbar comes last
            ItemStack item = p.getInventory().getItem(slot);
            if (Goods.is(item, key)) {
                old.put(slot, item.clone());
                int n = Math.min(rest, item.getAmount());
                rest -= n;
                ItemStack less = item.clone();
                less.setAmount(item.getAmount() - n);
                p.getInventory().setItem(slot, n == item.getAmount() ? null : less);
            }
        }
        return old;
    }

    /** Nothing of the player has happened in between, so the slots are as the sale left them. */
    private static void back(Player p, Map<Integer, ItemStack> old) {
        old.forEach((slot, item) -> p.getInventory().setItem(slot, item));
    }

    // ---------------------------------------------------------------- after a crash

    private long mark(Player p) {
        Long time = p.getPersistentDataContainer().get(mark, PersistentDataType.LONG);
        return time == null ? 0 : time;
    }

    private void mark(Player p, long time) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.LONG, time);
    }

    void settle() {
        if (!closed) {
            book.open().forEach(this::settle);
        }
    }

    /** @return whether nothing of him is open any more */
    private boolean settle(UUID player) {
        book.open().stream().filter(s -> s.player.equals(player)).forEach(this::settle);
        return !book.open(player);
    }

    /** The balance from just before the payment tells whether the money has arrived. */
    private synchronized void settle(SaleBook.Sale s) {
        Economy economy = book.open().contains(s) ? plugin.economy().resolve(s.economy) : null;
        OfflinePlayer who = Bukkit.getOfflinePlayer(s.player);
        double now = economy == null ? Double.NaN : Money.balance(economy, who);
        if (Double.isNaN(now)) {
            return;
        }
        SaleBook.Sale sale = s;
        boolean had = Money.arrived(s.before, s.sum, now);
        if (!had) {
            try {
                sale = book.again(s, now);
            } catch (IOException e) {
                return;
            }
            if (Money.pay(economy, who, s.sum, now) != Money.Answer.PAID) {
                return; // the next try compares again
            }
        }
        book.paid(sale);
        plugin.getLogger().info("A sale of " + s.name + " (" + file + ") was not finished (" + s.amount + " " + s.key + ", " + s.sum + "): " + (had ? "the money had arrived." : "the money had not arrived and is paid now."));
    }

    /** Before he can touch anything. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        check(e.getPlayer());
    }

    /**
     * After a crash his inventory is as old as his last save: what he has sold since is in it again, and the money is there
     * too. So those items go once more. What is not there he got after that save, it went with the crash.
     */
    void check(Player p) {
        UUID id = p.getUniqueId();
        if (!book.asked(id)) {
            return;
        }
        int taken = 0;
        long newest = 0;
        for (SaleBook.Sale s : book.doubtful(id, mark(p))) {
            int n = Math.min(s.amount, Goods.count(p, s.key));
            take(p, s.key, n);
            taken += n;
            newest = Math.max(newest, s.time);
        }
        if (newest > 0) {
            mark(p, newest);
            plugin.getLogger().info("The inventory of " + p.getName() + " was saved before the crash and did not know his last sales (" + file + "). Items taken once more: " + taken);
        }
        p.saveData(); // once after a crash: from now on his data know
        book.known(id);
    }

    /** The game saves him right after this; a little later that is surely true. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastSale.remove(id);
        long now = System.nanoTime();
        gone.put(id, now);
        plugin.sched().globalLater(() -> {
            if (gone.remove(id, now) && Bukkit.getPlayer(id) == null) { // otherwise he was here again: his next leave counts
                book.known(id);
            }
        }, 200L);
    }

    /** He has a new UUID: what he has sold, open sales, and his goods of this round go with him. */
    public boolean move(UUID from, UUID to) {
        try {
            return book.move(from, to);
        } catch (IOException e) {
            plugin.getLogger().warning(file + ": " + from + " could not move to " + to + ": " + e.getMessage());
            return false;
        }
    }
}
