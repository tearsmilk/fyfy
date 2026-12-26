package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.service.Travel;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Ground;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/** Every teleport of a player: waits, looks for a safe place, remembers the way back. */
final class Travels implements Travel, Listener {

    private static final class Trip {
        final Location from;
        final Location to;
        final Runnable arrived;
        /** Asked in the last moment, false = stay. What it took is given back by failed. */
        BooleanSupplier before = () -> true;
        Runnable failed = () -> { };
        int left;
        Runnable stop = () -> { };

        Trip(Location from, Location to, Runnable arrived, int seconds) {
            this.from = from;
            this.to = to;
            this.arrived = arrived;
            this.left = seconds;
        }
    }

    private final StartyFyPlugin plugin;
    private final Map<UUID, Trip> trips = new ConcurrentHashMap<>();
    private final Map<UUID, Location> back = new ConcurrentHashMap<>();
    private final Map<UUID, Long> fights = new ConcurrentHashMap<>();
    volatile int wait;
    volatile int combat;
    volatile boolean backOnDeath;

    Travels(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void go(Player p, Location to, Runnable arrived) {
        go(p, to, () -> true, () -> { }, arrived);
    }

    @Override
    public long fighting(Player p) {
        long fight = combat * 1000L - (System.currentTimeMillis() - fights.getOrDefault(p.getUniqueId(), 0L));
        return fight > 0 && !p.hasPermission("startyfy.teleport.combat") ? fight / 1000 + 1 : 0;
    }

    @Override
    public void go(Player p, Location to, BooleanSupplier before, Runnable failed, Runnable arrived) {
        if (to == null || to.getWorld() == null) {
            plugin.messages().send(p, "travel.no-world");
            return;
        }
        long fight = fighting(p);
        if (fight > 0) {
            plugin.messages().send(p, "travel.combat", "time", plugin.messages().time(fight));
            return;
        }
        Trip old = trips.remove(p.getUniqueId());
        if (old != null) {
            old.stop.run();
        }
        int seconds = p.hasPermission("startyfy.teleport.instant") ? 0 : wait;
        Trip t = new Trip(p.getLocation(), to.clone(), arrived, seconds);
        t.before = before;
        t.failed = failed;
        if (seconds <= 0) {
            start(p, t);
            return;
        }
        trips.put(p.getUniqueId(), t);
        plugin.messages().send(p, "travel.wait", "time", plugin.messages().time(seconds));
        Compat.actionBar(p, plugin.messages().get("travel.bar", "seconds", String.valueOf(seconds)));
        int[] ticks = {0};
        t.stop = plugin.sched().entityTimer(p, () -> {
            if (trips.get(p.getUniqueId()) != t) {
                t.stop.run();
                return;
            }
            Location now = p.getLocation();
            if (now.getWorld() != t.from.getWorld() || now.distanceSquared(t.from) > 0.25) {
                cancel(p, "travel.moved");
            } else if (++ticks[0] % 4 == 0) {
                if (--t.left <= 0) {
                    trips.remove(p.getUniqueId(), t);
                    t.stop.run();
                    start(p, t);
                } else {
                    Compat.actionBar(p, plugin.messages().get("travel.bar", "seconds", String.valueOf(t.left)));
                }
            }
        }, 5L);
    }

    private void cancel(Player p, String text) {
        Trip t = trips.remove(p.getUniqueId());
        if (t != null) {
            t.stop.run();
            Compat.actionBar(p, "");
            plugin.messages().send(p, text);
        }
    }

    private void start(Player p, Trip t) {
        Ground.safe(plugin.sched(), t.to, safe -> {
            boolean enter = plugin.lands().mayEnter(p, t.to);
            plugin.sched().with(p, () -> {
                boolean flies = p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR;
                if (!enter) {
                    plugin.messages().send(p, "travel.closed");
                } else if (safe == null && !flies) {
                    plugin.messages().send(p, "travel.not-safe");
                } else if (p.isOnline() && !p.isDead() && t.before.getAsBoolean()) {
                    move(p, flies ? t.to : safe, t.arrived, t.failed);
                }
            });
        });
    }

    /** At once. On the thread of the player. */
    void move(Player p, Location to, Runnable arrived, Runnable failed) {
        Location from = p.getLocation();
        p.eject();
        p.leaveVehicle();
        p.setFallDistance(0);
        Compat.teleport(p, to).whenComplete((ok, error) -> plugin.sched().with(p, () -> {
            if (!Boolean.TRUE.equals(ok)) {
                failed.run();
                plugin.messages().send(p, "travel.failed");
                return;
            }
            remember(p.getUniqueId(), from);
            p.setFallDistance(0);
            if (arrived != null) {
                arrived.run();
            }
        }));
    }

    /** Another UUID for the same player. */
    void move(UUID from, UUID to) {
        Location l = back.remove(from);
        if (l != null) {
            back.put(to, l);
        }
        Long fight = fights.remove(from);
        if (fight != null) {
            fights.put(to, fight);
        }
    }

    Location back(UUID id) {
        return back.get(id);
    }

    void remember(UUID id, Location at) {
        back.put(id, at);
    }

    /** Not before the login: /back would tell where the owner of the name has left. */
    @Override
    public void remember(Player p, Location from) {
        if (from != null && from.getWorld() != null && plugin.logins().passed(p)) {
            remember(p.getUniqueId(), from.clone());
        }
    }

    /** Another world or more than 30 blocks: a way worth coming back. */
    static boolean far(Location from, Location to) {
        double x = from.getX() - to.getX();
        double y = from.getY() - to.getY();
        double z = from.getZ() - to.getZ();
        return from.getWorld() != to.getWorld() || x * x + y * y + z * z > 900;
    }

    /** Teleports of other plugins and of the game. Folia never calls this for its own way to teleport, there is StartyApi.rememberBack. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        Player p = event.getPlayer();
        if ((cause == PlayerTeleportEvent.TeleportCause.PLUGIN || cause == PlayerTeleportEvent.TeleportCause.COMMAND) && event.getTo() != null
                && !Compat.teleporting(p) && far(event.getFrom(), event.getTo())) {
            remember(p, event.getFrom());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getFinalDamage() <= 0) {
            return;
        }
        Player p = (Player) event.getEntity();
        if (event instanceof EntityDamageByEntityEvent) {
            Object by = ((EntityDamageByEntityEvent) event).getDamager();
            if (by instanceof Projectile) {
                ProjectileSource s = ((Projectile) by).getShooter();
                by = s;
            }
            if (by instanceof Player && by != p) {
                fights.put(p.getUniqueId(), System.currentTimeMillis());
                fights.put(((Player) by).getUniqueId(), System.currentTimeMillis());
            }
        }
        cancel(p, "travel.hurt");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        cancel(p, "travel.hurt");
        if (backOnDeath) {
            remember(p.getUniqueId(), p.getLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Trip t = trips.remove(id);
        if (t != null) {
            t.stop.run();
        }
        fights.remove(id); // the way back stays until the restart
    }

    void stop() {
        trips.values().forEach(t -> t.stop.run());
        trips.clear();
    }
}
