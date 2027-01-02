package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.holo.Displays;
import me.tearsmilk.startyfy.holo.Holo;
import me.tearsmilk.startyfy.holo.Stage;
import me.tearsmilk.startyfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps one npc in the world while somebody is near. */
final class NpcStage {

    /** From here it turns to a player. */
    private static final double LOOKS = 8;

    private final StartyFyPlugin plugin;
    final Npc npc;
    /** Players near, and whether their game knows the fake player already. */
    private final Map<UUID, Boolean> viewers = new ConcurrentHashMap<>();
    private volatile FakePlayer fake;
    private volatile Stage text;
    private volatile boolean closed;

    // these belong to the thread that owns the place
    private Entity body;
    private int built = -1;
    private Location at;
    private volatile double height = 1.8;

    NpcStage(StartyFyPlugin plugin, Npc npc) {
        this.plugin = plugin;
        this.npc = npc;
        this.fake = isFake() ? new FakePlayer(plugin) : null;
    }

    private boolean isFake() {
        return npc.isPlayer() && !Body.mannequins() && FakePlayer.works();
    }

    // ---------------------------------------------------------------- threads of the players

    /** Twice a second. */
    void look(Player p, boolean near) {
        Stage t = text;
        if (t != null) {
            t.look(p, near && !closed);
        }
        UUID id = p.getUniqueId();
        if (!near || closed) {
            Boolean known = viewers.remove(id);
            FakePlayer f = fake;
            if (Boolean.TRUE.equals(known) && f != null) {
                f.hide(p);
            }
            if (known != null) {
                run();
            }
            return;
        }
        FakePlayer f = fake;
        Location l = npc.place();
        if (viewers.put(id, f != null) != Boolean.TRUE && f != null && l != null) {
            f.show(p, l, npc.skin, npc.gear);
        }
        run();
    }

    /** Five times a second: a fake player looks at everybody at once. */
    void turn(Player p) {
        FakePlayer f = fake;
        Location l = npc.looks && f != null && Boolean.TRUE.equals(viewers.get(p.getUniqueId())) ? npc.place() : null;
        if (l != null) {
            Location eye = p.getEyeLocation();
            if (eye.getWorld() == l.getWorld() && eye.distanceSquared(l) <= LOOKS * LOOKS) {
                Location to = towards(l, 1.62, eye);
                f.turn(p, to.getYaw(), to.getPitch());
            }
        }
    }

    private static Location towards(Location l, double eyes, Location target) {
        Vector v = target.toVector().subtract(l.toVector().add(new Vector(0, eyes, 0)));
        return v.lengthSquared() < .01 ? l : l.clone().setDirection(v);
    }

    /** His game has forgotten everything: another world, death. */
    void forget(Player p) {
        viewers.remove(p.getUniqueId());
        Stage t = text;
        if (t != null) {
            t.leave(p.getUniqueId());
        }
        run();
    }

    // ---------------------------------------------------------------- the thread that owns the place

    private void run() {
        Location l = at != null ? at : npc.place();
        if (l != null && plugin.isEnabled()) {
            plugin.sched().regionLater(l, this::build, 1L);
        }
    }

    void close() {
        closed = true;
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            FakePlayer f = fake;
            if (Boolean.TRUE.equals(viewers.remove(p.getUniqueId())) && f != null) {
                f.hide(p);
            }
        }
        viewers.clear();
        Stage t = text;
        if (t != null) {
            t.close();
        }
        run();
    }

    void closeNow() {
        FakePlayer f = fake;
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (Boolean.TRUE.equals(viewers.remove(p.getUniqueId())) && f != null) {
                f.hide(p);
            }
        }
        closed = true;
        viewers.clear();
        if (text != null) {
            text.closeNow();
        }
        if (at != null && !plugin.sched().isFolia()) { // a stopping Folia removes entities itself, and nothing of ours is saved
            clear();
        }
    }

    private void clear() {
        if (body != null) {
            body.remove();
            body = null;
        }
        at = null;
    }

    private void build() {
        if (closed || viewers.isEmpty() || built != npc.version) {
            clear();
            built = npc.version;
        }
        Location now = npc.place();
        if (closed || viewers.isEmpty() || now == null) {
            return;
        }
        if (!plugin.sched().owns(now)) {
            plugin.sched().regionLater(now, this::build, 1L);
            return;
        }
        if (!now.getWorld().isChunkLoaded(now.getBlockX() >> 4, now.getBlockZ() >> 4)) {
            return;
        }
        at = now;
        if (body == null || !body.isValid()) {
            body = fake != null ? Displays.button(now, .7, 1.9) : Body.spawn(npc, now);
            NpcModule.mark(plugin, body, npc.name);
            height = fake != null ? 1.8 : body.getHeight();
        } else if (fake == null && body.getLocation().distanceSquared(now) > .0025) { // pushed by a piston or water
            Compat.teleport(body, now);
        }
        if (text == null && !npc.lines.isEmpty() && !closed) {
            Displays.Look look = new Displays.Look();
            text = new Stage(plugin, Holo.above(now.clone().add(0, height + .2 + npc.lines.size() * .25 * look.scale, 0), npc.lines));
        }
        if (body != null && fake == null && npc.looks) {
            face(now);
        }
    }

    /** A real entity can look at one player only: the nearest. */
    private void face(Location now) {
        Player best = null;
        double least = LOOKS * LOOKS;
        for (Entity e : body.getNearbyEntities(LOOKS, LOOKS, LOOKS)) {
            if (e instanceof Player && viewers.containsKey(e.getUniqueId())) {
                double d = e.getLocation().distanceSquared(now);
                if (d < least) {
                    least = d;
                    best = (Player) e;
                }
            }
        }
        Location to = best == null ? now : towards(now, height * .9, best.getEyeLocation());
        if (Math.abs(to.getYaw() - body.getLocation().getYaw()) > 1 || Math.abs(to.getPitch() - body.getLocation().getPitch()) > 1) {
            body.setRotation(to.getYaw(), to.getPitch());
        }
    }

    boolean watched() {
        return !viewers.isEmpty();
    }

    /** Turns a real entity between the slower looks. */
    void turnBody() {
        if (fake == null && npc.looks && watched()) {
            run();
        }
    }
}
