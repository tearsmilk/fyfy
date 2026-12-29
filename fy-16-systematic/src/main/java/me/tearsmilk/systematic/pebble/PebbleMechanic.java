package me.tearsmilk.systematic.pebble;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.Pebbles;
import me.tearsmilk.systematic.chest.ChestBook;
import me.tearsmilk.systematic.chest.ChestListener;
import me.tearsmilk.systematic.chest.SpecialChest;
import me.tearsmilk.systematic.exchange.Exchange;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.exchange.Trades;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** The first mechanic: pebbles. */
public final class PebbleMechanic implements Pebbles, Listener {

    private static final String TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYThjMzMyZDZhMDAzMmNiMzdlM2QyZGU3YmQ3ZmE2NzJkMWZiZjBkNjdiZWIwMjM4ODE3NGEwMWVkNDRkZTcyYiJ9fX0=";

    private final SystematicPlugin plugin;
    private final Pebble pebble = new Pebble();
    private final Carry carry = new Carry(pebble);
    private final Exchange exchange;
    private final PlacesListener places;
    private final SpecialChest chest = new SpecialChest();
    private final ChestBook book;
    private final ChestListener chests;
    private final LootListener loot;
    private final LeaveListener leave;
    private final GroundListener ground;
    private volatile ConfigurationSection settings;
    private volatile boolean on;

    public PebbleMechanic(SystematicPlugin plugin, Ledger ledger, ChestBook book, Trades money) {
        this.book = book;
        this.plugin = plugin;
        this.exchange = new Exchange(plugin, ledger, money, carry);
        this.places = new PlacesListener(plugin, pebble, chest);
        this.chests = new ChestListener(plugin, chest, book);
        this.loot = new LootListener(plugin, pebble);
        this.ground = new GroundListener(plugin, ledger, pebble, carry);
        this.leave = new LeaveListener(plugin, places, ground);
        try {
            ledger.releaseAll().forEach(h -> plugin.getLogger().info(ledger.name(h.who()) + " gets back " + h.n() + " pebbles: the server died before he had what he paid for"));
        } catch (IOException e) {
            full(e);
        }
        for (Listener l : new Listener[] {this, places, loot, leave, ground, chests}) {
            Bukkit.getPluginManager().registerEvents(l, plugin);
        }
    }

    /** Also after /systematic reload. */
    public void load(ConfigurationSection settings) {
        this.settings = settings;
        String texture = settings.getString("texture", "");
        pebble.look(texture.isEmpty() ? TEXTURE : texture, plugin.messages().raw("pebble.item.name", "Pebble"), plugin.messages().rawList("pebble.item.lore"));
        chest.look(plugin.messages().raw("chest.item.name", "Pebble chest"), plugin.messages().rawList("chest.item.lore"), pebble.create(1));
        Places.plainToo(settings.getString("storage", "special-only").equalsIgnoreCase("plain-and-special"));
        List<String> problems = new ArrayList<>();
        loot.rules(new LootRules(settings.getConfigurationSection("loot"), problems));
        problems.forEach(p -> plugin.getLogger().warning("mechanics/pebbles.yml, " + p));
        on = settings.getBoolean("enabled", true);
        if (on) {
            Bukkit.getOnlinePlayers().forEach(places::tidy);
        }
    }

    public ConfigurationSection settings() {
        return settings;
    }

    /** Every second. */
    public void second() {
        exchange.pay();
        leave.second();
    }

    public Exchange exchange() {
        return exchange;
    }

    /** All chunks that are there already. */
    public void checkChests() {
        chests.checkAll();
        ground.checkAll();
    }

    public ChestBook chests() {
        return book;
    }

    public SpecialChest chest() {
        return chest;
    }

    public Carry carry() {
        return carry;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        exchange.join(p); // first of all: nothing may change his inventory before
        if (on) {
            places.tidy(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        places.left(e.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- the api

    private static void main() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Pebbles of a player only on the main thread");
        }
    }

    @Override
    public boolean isReady() {
        return on && plugin.isEnabled();
    }

    @Override
    public boolean isPebble(ItemStack item) {
        return Pebble.is(item);
    }

    @Override
    public ItemStack create(int amount) {
        return pebble.create(amount);
    }

    /** With the present look, when it is one. */
    public ItemStack fresh(ItemStack item) {
        return pebble.fresh(item);
    }

    @Override
    public ItemStack icon(int amount) {
        return pebble.icon(amount);
    }

    @Override
    public int count(Player player) {
        main();
        return carry.count(player);
    }

    @Override
    public int room(Player player) {
        main();
        return carry.room(player);
    }

    private interface Line {
        long write(long before) throws IOException;
    }

    /**
     * Written down with a number, then done, then his file is saved with this number: whatever he gets or pays for it is
     * saved by somebody else at another time.
     *
     * @return the number, 0 = nothing has changed
     */
    private long hand(boolean give, Player p, int n, Line line) {
        main();
        if (!isReady() || n < 1 || (give ? carry.room(p) : carry.count(p)) < n) {
            return 0;
        }
        try {
            if (!give) {
                p.saveData(); // his file has them for sure: after a crash they can be taken there
            }
            long number = line.write(carry.number(p));
            if (give) {
                carry.add(p, n);
            } else {
                carry.remove(p, n);
            }
            carry.save(p, number);
            return number;
        } catch (IOException e) {
            full(e);
            return 0;
        }
    }

    private void full(IOException e) {
        plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, is the disk full? Pebbles do not change hands until it works", e);
    }

    @Override
    public boolean take(Player player, int amount, String reason) {
        return hand(false, player, amount, before -> exchange.ledger().hand(false, player.getUniqueId(), player.getName(), amount, before, reason)) != 0;
    }

    @Override
    public long hold(Player player, int amount, String reason) {
        return hand(false, player, amount, before -> exchange.ledger().hold(player.getUniqueId(), player.getName(), amount, before, reason));
    }

    @Override
    public boolean confirm(long hold) {
        return end(hold, true);
    }

    @Override
    public boolean release(long hold) {
        return end(hold, false);
    }

    @Override
    public boolean wasConfirmed(long hold) {
        return exchange.ledger().spent(hold);
    }

    private boolean end(long hold, boolean spent) {
        try {
            return exchange.ledger().release(hold, spent);
        } catch (IOException e) {
            full(e);
            return false;
        }
    }

    @Override
    public boolean give(Player player, int amount, String reason) {
        return hand(true, player, amount, before -> exchange.ledger().hand(true, player.getUniqueId(), player.getName(), amount, before, reason)) != 0;
    }

    @Override
    public boolean send(UUID player, String name, int amount, String reason) {
        if (!isReady() || amount < 1) {
            return false;
        }
        try {
            exchange.ledger().box(player, name, amount, reason);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, is the disk full?", e);
            return false;
        }
    }

    @Override
    public boolean store(long hold, String store) {
        try {
            return exchange.ledger().store(hold, store);
        } catch (IOException e) {
            full(e);
            return false;
        }
    }

    @Override
    public boolean deliver(String key, UUID player, String name, int amount, String store, String reason) {
        if (!isReady() || player == null) {
            return false;
        }
        try {
            return exchange.ledger().deliver(key, player, name, amount, store, reason);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, is the disk full?", e);
            return false;
        }
    }

    @Override
    public boolean discard(String key, int amount, String store, String reason) {
        if (!isReady()) {
            return false;
        }
        try {
            boolean before = key != null && exchange.ledger().delivered(key);
            boolean done = exchange.ledger().discard(key, amount, store, reason);
            if (done && !before) {
                plugin.getLogger().info(amount + " pebbles are gone out of the store " + store + " (" + (reason == null || reason.isEmpty() ? key : reason) + ")");
            }
            return done;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, is the disk full?", e);
            return false;
        }
    }

    @Override
    public boolean delivered(String key) {
        return key != null && exchange.ledger().delivered(key);
    }

    @Override
    public long stored(String store) {
        return store == null ? 0 : exchange.ledger().stored(store);
    }
}
