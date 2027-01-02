package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Phase;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.stats.Stats;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Counts players killed at a volcano. The same victim counts once per volcano, so a friend cannot be killed for the top. */
final class KillListener implements Listener {

    private final EventyFyPlugin plugin;
    private final Set<String> counted = ConcurrentHashMap.newKeySet();
    private volatile String volcano = "";

    KillListener(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player dead = event.getEntity();
        Player killer = dead.getKiller();
        Volcano v = plugin.volcanoes().current();
        if (killer == null || killer.getUniqueId().equals(dead.getUniqueId()) || v == null || v.phase() == Phase.COUNTDOWN || !v.inZone(dead.getLocation())) {
            return;
        }
        if (!volcano.equals(v.id)) {
            counted.clear();
            volcano = v.id;
        }
        if (counted.add(killer.getUniqueId() + " " + dead.getUniqueId())) {
            plugin.stats().add(killer.getUniqueId(), killer.getName(), Stats.Stat.KILLS, 1);
        }
    }
}
