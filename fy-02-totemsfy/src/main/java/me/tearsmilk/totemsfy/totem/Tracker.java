package me.tearsmilk.totemsfy.totem;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers where players recently stood, for "rewind" and for saving from the void. */
public final class Tracker implements Listener {

    private static final int KEEP_SECONDS = 30;

    private static final class Point {
        final long time;
        final Location at;

        Point(long time, Location at) {
            this.time = time;
            this.at = at;
        }
    }

    private final Map<UUID, Deque<Point>> points = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Deque<Point> list = points.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        Point last = list.peekLast();
        if (last != null && now - last.time < 1000L) {
            return;
        }
        Location at = event.getFrom(); // where the player already is, so always in this region
        Block below = at.clone().subtract(0, 0.2, 0).getBlock();
        if (!below.getType().isSolid() || at.getBlock().isLiquid()) {
            return; // only solid ground is a safe place to come back to
        }
        list.addLast(new Point(now, at.clone()));
        while (list.size() > KEEP_SECONDS) {
            list.removeFirst();
        }
    }

    /** The newest safe place that is at least this many seconds old, or null. */
    public Location before(Player player, double seconds) {
        Deque<Point> list = points.get(player.getUniqueId());
        Location best = null;
        if (list != null) {
            long limit = System.currentTimeMillis() - (long) (seconds * 1000);
            for (Point p : list) {
                if (best == null || p.time <= limit) {
                    best = p.at;
                }
            }
        }
        return best == null ? null : best.clone();
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        points.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        points.remove(event.getPlayer().getUniqueId());
    }
}
