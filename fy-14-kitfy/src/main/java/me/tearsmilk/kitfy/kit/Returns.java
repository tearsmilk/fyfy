package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Claim;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Delivery;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.core.Part;
import me.tearsmilk.kitfy.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players who come and go. After a crash there are two questions: whether money for a kit was taken, that says the
 * balance from just before; and whether the inventory of a player has what he got, that says the mark in his data.
 */
public final class Returns implements Listener {

    private final KitFyPlugin plugin;
    /** The time of his last delivery in the data of the player. The game saves it together with the inventory. */
    private final NamespacedKey mark;
    /** Whoever left a moment ago, and when. */
    private final Map<UUID, Long> gone = new ConcurrentHashMap<>();

    public Returns(KitFyPlugin plugin) {
        this.plugin = plugin;
        this.mark = new NamespacedKey(plugin, "last-delivery");
    }

    void mark(Player p, long time) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.LONG, time);
    }

    private long mark(Player p) {
        Long time = p.getPersistentDataContainer().get(mark, PersistentDataType.LONG);
        return time == null ? 0 : time;
    }

    // ---------------------------------------------------------------- open payments

    /** Any thread, again and again: an economy may come later than this plugin. @param kind only claims of such an economy, or free ones; null = all */
    public synchronized void settle(Class<? extends Economy> kind) {
        for (Claim c : plugin.desk().unsure()) {
            boolean free = c.price <= 0 || c.economy.isEmpty();
            Economy economy = free ? null : plugin.economy().resolve(c.economy);
            if (!free && (economy == null || kind != null && !kind.isInstance(economy))) {
                continue;
            }
            double now = free ? 0 : Payer.balance(economy, Bukkit.getOfflinePlayer(c.player));
            if (Double.isNaN(now)) {
                continue;
            }
            if (!free && !Payer.gone(c.before, c.price, now)) {
                plugin.desk().dropped(c);
                plugin.getLogger().info("The kit " + c.kit + " of " + c.name + " was not paid when the server died, nothing was given and his cooldown is as before.");
                continue;
            }
            Kit k = plugin.kits().get(c.kit);
            if (k == null || k.version == null) {
                if (plugin.kits().ready()) {
                    plugin.getLogger().warning("The kit " + c.kit + " belongs to " + c.name + " (" + c.price + " paid), but it does not exist now. He gets it once it is back.");
                }
                continue;
            }
            Delivery d = plugin.desk().delivery(c.player, c.name, "settled", c.kit, c.id, Clock.now());
            if (c.kind.equals("buy")) {
                d.box.add(Part.bundle(plugin.bundles().create(k.id, plugin.claims().bound(c.player)).toString()));
            } else {
                d.box.addAll(Claims.all(k));
                d.commands = k.commands.isEmpty() ? "" : k.id; // they come after the line G, so they have not run
            }
            try {
                plugin.desk().give(d, null);
                plugin.claims().run(k, d);
                plugin.getLogger().info("The kit " + c.kit + " of " + c.name + " was not handed over when the server died, it waits in his box now.");
            } catch (IOException e) {
                return;
            }
        }
    }

    // ---------------------------------------------------------------- joining

    /** Before he can touch anything. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        settle(null);
        check(p);
        if (!p.hasPlayedBefore()) {
            plugin.desk().firstDue(p.getUniqueId());
        }
        plugin.sched().entityLater(p, () -> arrived(p, 0), Math.max(1, plugin.getConfig().getLong("first-join.delay-ticks", 20)));
    }

    /**
     * After a crash his inventory is as old as his last save: what he got since is not in it. The log knows exactly
     * which parts had gone into the inventory, those he gets once more. What went into the box is still there.
     */
    public void check(Player p) {
        Desk desk = plugin.desk();
        List<Delivery> all = desk.doubtful(p.getUniqueId());
        if (!all.isEmpty()) {
            long known = mark(p);
            all.removeIf(d -> d.time <= known);
            List<Part> parts = new ArrayList<>();
            all.forEach(d -> parts.addAll(d.inventory));
            if (!all.isEmpty()) {
                Delivery d = desk.delivery(p.getUniqueId(), p.getName(), "again", "", Claims.id(), Clock.now());
                try {
                    plugin.claims().hand(p, d, parts, true, null);
                } catch (IOException e) {
                    return; // the next join tries again
                }
                plugin.getLogger().info("The inventory of " + p.getName() + " was saved before the crash and did not have his last " + all.size() + " deliveries. He has them again: "
                        + d.inventory.size() + " stacks, in the box: " + d.box.size());
            }
            p.saveData(); // once after a crash: from now on his data know
            desk.certain(p.getUniqueId());
        }
        for (int i = 0; i < 41; i++) { // a bundle that was opened after the last save is there again
            Tag tag = plugin.bundles().read(p.getInventory().getItem(i));
            if (tag != null && desk.used(tag.id)) {
                p.getInventory().setItem(i, null);
            }
        }
    }

    private void arrived(Player p, int tries) {
        if (!p.isOnline()) {
            return;
        }
        if (!plugin.kits().ready()) { // the server has just started
            if (tries < 60) {
                plugin.sched().entityLater(p, () -> arrived(p, tries + 1), 20);
            }
            return;
        }
        first(p);
        int n = plugin.desk().waiting(p.getUniqueId());
        if (n > 0) {
            plugin.messages().send(p, "box.waiting", "count", String.valueOf(n));
        }
    }

    /** Every kit for the first join, once. What cannot be given now, for example in a world without kits, is given later. */
    private void first(Player p) {
        if (!plugin.desk().due(p.getUniqueId())) {
            return;
        }
        boolean all = true;
        for (Kit k : plugin.kits().all()) {
            if (k.firstJoin && k.enabled && plugin.desk().claimed(p.getUniqueId(), k.id) == 0) {
                all &= plugin.claims().closed(p, k) == null && plugin.claims().claim(p, k, "first");
            }
        }
        if (all) {
            plugin.desk().firstDone(p.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        plugin.sched().entityLater(p, () -> first(p), 20L);
    }

    /** The game saves him right after this. The log says so a little later, when it is surely true. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        long now = System.nanoTime();
        gone.put(id, now);
        plugin.claims().forget(id);
        plugin.sched().globalLater(() -> {
            if (gone.remove(id, now) && Bukkit.getPlayer(id) == null) { // otherwise he was here again: his next leave counts
                plugin.desk().left(id);
            }
        }, 200L);
    }

    /** The server stops: with everything everybody got who is here. */
    public void saveAll() {
        for (UUID id : plugin.desk().fresh()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.saveData();
            }
        }
    }
}
