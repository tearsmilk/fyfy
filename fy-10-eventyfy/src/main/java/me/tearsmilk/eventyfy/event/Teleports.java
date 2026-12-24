package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /volcano tp: to the edge of the zone after standing still, never out of a fight. */
public final class Teleports implements Listener {

    private final EventyFyPlugin plugin;
    /** The present wait of a player; a new one replaces it. */
    private final Map<UUID, Object> waiting = new ConcurrentHashMap<>();

    public Teleports(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Whether there is a volcano to go to now. Any thread. */
    public boolean open(Volcano v) {
        if (v == null || v.place() == null || !plugin.getConfig().getBoolean("teleport.enabled")) {
            return false;
        }
        Phase p = v.phase();
        return p != Phase.SINKING && p != Phase.OVER && p != Phase.SEARCHING;
    }

    /** Thread of the player. */
    public void request(Player p) {
        Volcano v = plugin.volcanoes().current();
        if (!plugin.getConfig().getBoolean("teleport.enabled")) {
            plugin.messages().send(p, "teleport.disabled");
        } else if (!open(v)) {
            plugin.messages().send(p, "teleport.nothing");
        } else if (plugin.combat().fighting(p)) {
            plugin.messages().send(p, "teleport.combat");
        } else if (v.inZone(p.getLocation())) {
            plugin.messages().send(p, "teleport.already");
        } else {
            int seconds = p.hasPermission("eventyfy.admin") ? 0 : Math.max(0, plugin.getConfig().getInt("teleport.warmup-seconds"));
            Object token = new Object();
            waiting.put(p.getUniqueId(), token);
            if (seconds > 0) {
                plugin.messages().send(p, "teleport.wait", "time", plugin.messages().time(seconds));
            }
            wait(p, v, p.getLocation(), token, seconds * 4);
        }
    }

    /** Looks four times a second. */
    private void wait(Player p, Volcano v, Location from, Object token, int left) {
        if (waiting.get(p.getUniqueId()) != token || !p.isOnline() || p.isDead()) {
            return;
        }
        Location now = p.getLocation();
        String stop = plugin.combat().fighting(p) ? "teleport.combat"
                : !from.getWorld().equals(now.getWorld()) || from.distanceSquared(now) > 0.5 ? "teleport.moved" : !open(v) ? "teleport.nothing" : null;
        if (stop != null) {
            waiting.remove(p.getUniqueId(), token);
            plugin.messages().send(p, stop);
        } else if (left > 0) {
            plugin.sched().entityLater(p, () -> wait(p, v, from, token, left - 1), 5L);
        } else {
            waiting.remove(p.getUniqueId(), token);
            plugin.sched().regionLater(v.place().at(0), () -> {
                Location to = open(v) ? plugin.volcanoes().arrival(v) : null;
                plugin.sched().entity(p, () -> {
                    if (to == null) {
                        plugin.messages().send(p, "teleport.no-spot");
                    } else if (plugin.combat().fighting(p)) {
                        plugin.messages().send(p, "teleport.combat");
                    } else {
                        p.leaveVehicle();
                        p.setFallDistance(0);
                        Compat.teleport(p, to);
                        plugin.messages().send(p, v.kind.event, "teleport.done", plugin.volcanoes().values(v));
                    }
                });
            }, 1L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        waiting.remove(event.getPlayer().getUniqueId());
    }
}
