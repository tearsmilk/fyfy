package me.tearsmilk.clanfy.play;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.util.Messages;
import me.tearsmilk.clanfy.util.Texts;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** To the clan points: after standing still for a moment. */
public final class Travel implements Listener {

    private static final int EVERY = 5;

    private static final class Trip {
        final Location from;
        final Location to;
        final long clan;
        final int n;
        final Clan.Spot spot;
        int left;

        Trip(Location from, Location to, long clan, int n, Clan.Spot spot, int left) {
            this.from = from;
            this.to = to;
            this.clan = clan;
            this.n = n;
            this.spot = spot;
            this.left = left;
        }
    }

    private final ClanFyPlugin plugin;
    private final Map<UUID, Trip> trips = new HashMap<>();

    public Travel(ClanFyPlugin plugin) {
        this.plugin = plugin;
        plugin.sched().globalTimer(this::tick, EVERY);
    }

    /** To a point of his clan that stands. */
    public void go(Player p, Clan c, int n) {
        Clan.Spot s = c.spots().get(n);
        World w = Bukkit.getWorld(s.world());
        if (w == null) {
            plugin.messages().send(p, "spot.no-world");
            return;
        }
        Location to = new Location(w, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
        int seconds = p.hasPermission("clanfy.instant") ? 0 : Math.max(0, plugin.getConfig().getInt("points.warmup", 3));
        if (seconds == 0) {
            arrive(p, to);
            return;
        }
        trips.put(p.getUniqueId(), new Trip(p.getLocation(), to, c.id(), n, s, seconds * 20));
        plugin.messages().send(p, "spot.wait", "n", String.valueOf(seconds));
    }

    private void tick() {
        for (UUID id : new HashMap<>(trips).keySet()) {
            Trip t = trips.get(id);
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) {
                trips.remove(id);
            } else if (!stands(id, t)) {
                trips.remove(id);
                plugin.messages().send(p, "spot.changed");
            } else if (!p.getWorld().equals(t.from.getWorld()) || p.getLocation().distanceSquared(t.from) > 0.25) {
                stop(p);
            } else if ((t.left -= EVERY) <= 0) {
                trips.remove(id);
                arrive(p, t.to);
            } else {
                String n = String.valueOf((t.left + 19) / 20);
                p.sendActionBar(Texts.component(Messages.format(p, plugin.messages().plain("spot.bar"), "n", n)));
            }
        }
    }

    /** Whether he is still in that clan and the point where it was. */
    private boolean stands(UUID who, Trip t) {
        Clan c = plugin.book().of(who);
        return c != null && c.id() == t.clan && t.spot.equals(c.spots().get(t.n));
    }

    private void stop(Player p) {
        if (trips.remove(p.getUniqueId()) != null) {
            plugin.messages().send(p, "spot.moved");
        }
    }

    private void arrive(Player p, Location to) {
        p.teleportAsync(to, PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(yes -> {
            if (yes) {
                plugin.messages().send(p, "spot.there");
                plugin.sound(p, "teleport");
            } else {
                plugin.messages().send(p, "spot.failed");
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) {
            stop(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        trips.remove(e.getPlayer().getUniqueId());
    }
}
