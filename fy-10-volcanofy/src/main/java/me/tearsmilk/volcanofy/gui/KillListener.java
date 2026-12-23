package me.tearsmilk.volcanofy.gui;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.event.Phase;
import me.tearsmilk.volcanofy.event.Volcano;
import me.tearsmilk.volcanofy.stats.Stats;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Counts players killed at a volcano. The same victim counts once per volcano, so a friend cannot be killed for the top. */
final class KillListener implements Listener {

    private final VolcanoFyPlugin plugin;
    private final Set<String> counted = ConcurrentHashMap.newKeySet();
    private volatile String volcano = "";

    KillListener(VolcanoFyPlugin plugin) {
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
