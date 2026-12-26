package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.LineStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The waiting place: until the login a player stands there and does not see where he really is. His real place is in
 * data/limbo.txt before he is moved and leaves the file only after he is back, so neither a crash nor a quit loses it.
 */
final class Limbo {

    private final StartyFyPlugin plugin;
    private final AuthModule auth;
    private final LineStore store;
    private final Map<UUID, String[]> real = new ConcurrentHashMap<>();
    /** This server tells who comes before it sends anything about the world. */
    static volatile boolean askedBefore;
    volatile boolean on;
    /** null = the spawn of the server */
    volatile Location point;

    Limbo(StartyFyPlugin plugin, AuthModule auth) throws IOException {
        this.plugin = plugin;
        this.auth = auth;
        store = new LineStore(new File(plugin.getDataFolder(), "data/limbo.txt"));
        store.load().forEach((id, f) -> real.put(UUID.fromString(id), f));
    }

    private Location place() {
        Location p = point;
        return p != null && p.getWorld() != null ? p.clone() : plugin.spawn();
    }

    /** Asks the server to be told before a player gets his place: new versions of Paper with an event of their own, the others with the old one. */
    void listen(java.util.function.Consumer<Listener> register) {
        try {
            @SuppressWarnings("unchecked")
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent");
            Method connection = type.getMethod("getConnection");
            Method get = type.getMethod("getSpawnLocation");
            Method set = type.getMethod("setSpawnLocation", Location.class);
            Method profile = connection.getReturnType().getMethod("getProfile");
            Method address = Class.forName("io.papermc.paper.connection.PlayerConnection").getMethod("getClientAddress");
            Method name = profile.getReturnType().getMethod("getName");
            Method id = profile.getReturnType().getMethod("getId");
            askedBefore = true;
            Listener empty = new Listener() { };
            register.accept(empty);
            Bukkit.getPluginManager().registerEvent(type, empty, EventPriority.HIGHEST, (l, event) -> {
                if (!type.isInstance(event)) {
                    return;
                }
                try {
                    Object c = connection.invoke(event);
                    Object who = profile.invoke(c);
                    boolean atOnce = auth.entersAtOnce((String) name.invoke(who), Channels.ip((InetSocketAddress) address.invoke(c)));
                    if (!atOnce) {
                        Curtain.close(auth, Channels.behind(c), false); // these versions send the things before the join event
                    }
                    Location to = place((UUID) id.invoke(who), atOnce, (Location) get.invoke(event));
                    if (to != null) {
                        set.invoke(event, to);
                    }
                } catch (ReflectiveOperationException e) {
                    plugin.trouble("The waiting place", e); // he is brought there after the join
                }
            }, plugin);
        } catch (ReflectiveOperationException e) {
            register.accept(new Old());
        }
    }

    private final class Old implements Listener {

        @EventHandler(priority = EventPriority.HIGHEST)
        @SuppressWarnings("deprecation")
        public void onSpawn(PlayerSpawnLocationEvent event) {
            Location to = place(event.getPlayer().getUniqueId(), auth.entersAtOnce(event.getPlayer()), event.getSpawnLocation());
            if (to != null) {
                event.setSpawnLocation(to);
            }
        }
    }

    /** Folia before 1.21 has the old event but never calls it: the server has sent the real place before the join. */
    boolean late() {
        return on && !askedBefore && plugin.sched().isFolia();
    }

    /** The chunk of the waiting place. */
    int[] chunk() {
        Location to = place();
        return new int[] {to.getBlockX() >> 4, to.getBlockZ() >> 4};
    }

    /** Brings him to the waiting place while the way is not told; the end of it is told once more. */
    private void bringHidden(Visitor v, Location to, int tries) {
        Player p = v.player;
        if (v.leaving || v.passed) {
            return;
        }
        Compat.teleport(p, to).whenComplete((ok, error) -> plugin.sched().with(p, () -> {
            if (v.leaving || v.passed) { // his mod typed the password at once
                return;
            }
            if (!Boolean.TRUE.equals(ok)) {
                if (tries > 1) {
                    plugin.sched().entityLater(p, () -> bringHidden(v, to, tries - 1), 5L);
                } else { // he would stand at the real place
                    p.kickPlayer(plugin.messages().get("gate.closed"));
                }
                return;
            }
            Curtain.hideSeat(p, false);
            Compat.teleport(p, to);
        }));
    }

    /** Where he shall appear instead, null = where the server says. */
    private Location place(UUID id, boolean atOnce, Location now) {
        if (atOnce) {
            Location back = saved(id);
            if (back != null) {
                forget(id);
            }
            return back;
        }
        if (!on) {
            return null;
        }
        keep(id, now);
        return place();
    }

    /** At the join: servers that do not ask for the place before are corrected now. On the thread of the player. */
    void arrive(Visitor v) {
        if (!on) {
            v.moved = real.containsKey(v.player.getUniqueId());
            return;
        }
        Location to = place();
        Location now = v.player.getLocation();
        if (!real.containsKey(v.player.getUniqueId())) {
            keep(v.player.getUniqueId(), now);
        }
        v.moved = true;
        Location home = askedBefore || plugin.sched().isFolia() ? null : saved(v.player.getUniqueId());
        for (int i = 0; home != null && i < 4; i++) { // right after this event the server puts back the animal he rode, on 1.16.5 only into a loaded chunk
            home.getWorld().getChunkAt(home.getBlockX() + (i % 2 == 0 ? -2 : 2) >> 4, home.getBlockZ() + (i < 2 ? -2 : 2) >> 4);
        }
        if (late()) {
            if (!v.player.isDead()) { // inside the join event this server cannot move him yet
                plugin.sched().entityLater(v.player, () -> bringHidden(v, to, 5), 1L);
            }
        } else if (now.getWorld() != to.getWorld() || now.distanceSquared(to) > 4) {
            Compat.teleport(v.player, to);
        }
    }

    /** At his join the server has just put him on the animal or boat he left on, at the real place. */
    void mounted(Visitor v, Entity seat) {
        v.seat = seat;
        if (on) {
            Curtain.hideSeat(v.player, true);
        }
    }

    /** A tick after the join. */
    void settle(Visitor v) {
        v.arriving = false;
        Entity seat = v.seat != null ? v.seat : v.player.getVehicle();
        v.seat = null;
        if (seat == null) {
            return;
        }
        v.player.leaveVehicle();
        if (!on) {
            return;
        }
        Location real = saved(v.player.getUniqueId());
        // new servers load it into the world of the waiting place, Folia may put it right there
        if (real != null && (real.getWorld() != seat.getWorld() || real.distanceSquared(seat.getLocation()) > 25)) {
            plugin.sched().with(seat, () -> Compat.teleport(seat, real));
        }
        Curtain.hideSeat(v.player, false);
        Compat.teleport(v.player, place());
    }

    /** The owner had left dead. @return where he shall appear instead of his real place, or null */
    Location respawns(Player p, Location real) {
        if (!on) {
            return null;
        }
        if (real != null) {
            forget(p.getUniqueId());
            keep(p.getUniqueId(), real);
        }
        return place();
    }

    /** Folia has no event for a respawn. */
    void watchRespawn(Visitor v) {
        if (on) {
            Curtain.expectRespawn(v.player, chunk()[0], chunk()[1]);
        }
        Runnable[] timer = {() -> { }};
        timer[0] = plugin.sched().entityTimer(v.player, () -> {
            if (v.passed || auth.visitor(v.player) != v) {
                timer[0].run();
            } else if (!v.player.isDead()) {
                timer[0].run();
                Location to = respawns(v.player, v.player.getLocation());
                if (to != null) { // what the server tells about the way is held back, so the end of it is told once more
                    bringHidden(v, to, 5);
                }
            }
        }, 1L);
    }

    /** Back to where he was. The rest of his arrival goes on when he is there. */
    void leave(Visitor v, Runnable then) {
        Curtain.hideSeat(v.player, false); // his mod may have typed the password while he was still brought here
        UUID id = v.player.getUniqueId();
        Location back = v.moved ? saved(id) : null;
        if (back == null && v.moved && real.containsKey(id)) { // kept for the day the world is there again
            plugin.getLogger().warning(v.name + " stays at the waiting place: the world " + real.get(id)[0] + " is not loaded");
            then.run();
        } else if (back == null || v.player.isDead()) { // a dead one appears where the dead appear
            forget(id);
            then.run();
        } else {
            bring(v, back, 3, then);
        }
    }

    private void bring(Visitor v, Location back, int tries, Runnable then) {
        Compat.teleport(v.player, back).whenComplete((ok, error) -> plugin.sched().with(v.player, () -> {
            if (!Boolean.TRUE.equals(ok) && tries > 1) {
                plugin.sched().entityLater(v.player, () -> bring(v, back, tries - 1, then), 5L);
                return;
            }
            if (!Boolean.TRUE.equals(ok)) {
                plugin.getLogger().warning(v.name + " could not be brought back from the waiting place to " + back);
            }
            forget(v.player.getUniqueId()); // from now on he walks: an old place must not catch him at the next login
            then.run();
        }));
    }

    /** The real place follows the player to his new UUID. */
    void move(UUID from, UUID to) throws IOException {
        String[] f = real.get(from);
        if (f == null) {
            return;
        }
        store.put(to.toString(), f);
        real.put(to, f);
        real.remove(from);
        store.remove(from.toString());
    }

    private void keep(UUID id, Location l) {
        if (l.getWorld() == null || real.containsKey(id)) { // what is there already is the real one, this is only where he left the server
            return;
        }
        String[] f = {l.getWorld().getName(), String.valueOf(l.getX()), String.valueOf(l.getY()), String.valueOf(l.getZ()),
                String.valueOf(l.getYaw()), String.valueOf(l.getPitch())};
        real.put(id, f);
        write(() -> store.put(id.toString(), f));
    }

    private void forget(UUID id) {
        if (real.remove(id) != null) {
            write(() -> store.remove(id.toString()));
        }
    }

    private interface Write {
        void run() throws IOException;
    }

    private void write(Write w) {
        plugin.io(() -> {
            try {
                w.run();
            } catch (IOException e) {
                plugin.trouble("data/limbo.txt", e);
            }
        });
    }

    /** null when there is none or its world is not loaded */
    private Location saved(UUID id) {
        String[] f = real.get(id);
        World w = f == null ? null : Bukkit.getWorld(f[0]);
        return w == null ? null : new Location(w, Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                Float.parseFloat(f[4]), Float.parseFloat(f[5]));
    }
}
