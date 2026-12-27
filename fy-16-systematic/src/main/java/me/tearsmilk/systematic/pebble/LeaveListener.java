package me.tearsmilk.systematic.pebble;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.util.Login;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Who leaves the server leaves his pebbles on the ground. As long as he has some, the line above his hotbar says so. */
public final class LeaveListener implements Listener {

    private final SystematicPlugin plugin;
    private final PlacesListener places;
    /** They have logged in. Before that it may be somebody who only uses the name: he cannot make them drop. */
    private final Set<UUID> known = new HashSet<>();

    public LeaveListener(SystematicPlugin plugin, PlacesListener places) {
        this.plugin = plugin;
        this.places = places;
    }

    /** First of all: another plugin may already forget here that he had logged in. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        boolean in = known.remove(p.getUniqueId()) || Login.passed(p);
        if (!in || !plugin.pebbles().isReady() || !plugin.pebbles().settings().getBoolean("drop-on-quit", true)) {
            return;
        }
        places.tidy(p); // also out of bundles
        Carry carry = plugin.pebbles().carry();
        int n = carry.remove(p, Integer.MAX_VALUE);
        if (Pebble.is(p.getItemOnCursor())) {
            n += p.getItemOnCursor().getAmount();
            p.setItemOnCursor(null);
        }
        if (n == 0) {
            return;
        }
        Location at = p.getLocation();
        carry.lay(at, n);
        String where = at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
        plugin.getLogger().info(p.getName() + " has left, his " + n + " pebbles lie at " + where);
        try {
            plugin.pebbles().exchange().ledger().left(p.getUniqueId(), p.getName(), n, where);
        } catch (IOException x) {
            plugin.getLogger().warning("data/exchange.txt cannot be written: " + x);
        }
    }

    /** Every second. */
    public void second() {
        if (!plugin.pebbles().isReady()) {
            return;
        }
        String text = plugin.messages().raw("pebble.bar", "");
        boolean drop = plugin.pebbles().settings().getBoolean("drop-on-quit", true);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!known.contains(p.getUniqueId())) {
                if (!Login.passed(p)) {
                    continue;
                }
                known.add(p.getUniqueId());
            }
            plugin.pebbles().exchange().deliver(p);
            int n = plugin.pebbles().carry().count(p);
            if (n > 0 && drop && !text.isEmpty() && !places.saysSomething(p)) {
                p.sendActionBar(Pebble.component(text.replace("{count}", String.valueOf(n))));
            }
        }
    }
}
