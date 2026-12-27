package me.tearsmilk.systematic.pebble;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.Pebbles;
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

    private static final String TEXTURE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvODJkZDUyYTFiZDA3MzNhZTMzMjFmNDE2MmI3OTcyZDk0MzA0YzE1ODVjM2E2MmE0MGViZDZmMDZmMGYyYzRjIn19fQ==";

    private final SystematicPlugin plugin;
    private final Pebble pebble = new Pebble();
    private final Carry carry = new Carry(pebble);
    private final Exchange exchange;
    private final PlacesListener places;
    private final LootListener loot;
    private volatile ConfigurationSection settings;
    private volatile boolean on;

    public PebbleMechanic(SystematicPlugin plugin, Ledger ledger) {
        this.plugin = plugin;
        this.exchange = new Exchange(plugin, ledger, new Trades(ledger, plugin::bank, plugin.getLogger()), carry);
        this.places = new PlacesListener(plugin, pebble);
        this.loot = new LootListener(plugin, pebble);
        for (Listener l : new Listener[] {this, places, loot}) {
            Bukkit.getPluginManager().registerEvents(l, plugin);
        }
    }

    /** Also after /systematic reload. */
    public void load(ConfigurationSection settings) {
        this.settings = settings;
        String texture = settings.getString("texture", "");
        pebble.look(texture.isEmpty() ? TEXTURE : texture, plugin.messages().raw("pebble.item.name", "Pebble"), plugin.messages().rawList("pebble.item.lore"));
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

    public Exchange exchange() {
        return exchange;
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
            plugin.sched().entityLater(p, () -> exchange.news(p), 40);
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

    private boolean note(boolean given, Player p, int n, String reason) {
        try {
            exchange.ledger().note(given, p.getUniqueId(), p.getName(), n, reason);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "data/exchange.txt cannot be written, is the disk full? Pebbles do not change hands until it works", e);
            return false;
        }
    }

    @Override
    public boolean take(Player player, int amount, String reason) {
        main();
        return isReady() && amount > 0 && carry.count(player) >= amount && note(false, player, amount, reason) && carry.remove(player, amount) == amount;
    }

    @Override
    public boolean give(Player player, int amount, String reason) {
        main();
        return isReady() && amount > 0 && carry.room(player) >= amount && note(true, player, amount, reason) && carry.add(player, amount) == 0;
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
    public double price() {
        return exchange.ledger().lowest() / 100D;
    }

    @Override
    public double average() {
        return exchange.ledger().average(System.currentTimeMillis()) / 100D;
    }
}
