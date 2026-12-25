package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Ground;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Nether and end portals of the game lead to the nether and the end of their own world. Paper and Spigot ask in an event
 * where to go. Folia asks nobody, knows only the worlds of the server and lights no frame in ours: there the whole trip is made here.
 * The same goes for a server whose own nether or end is switched off: its portals are dead then, also those of our worlds.
 */
final class Passage implements Listener {

    private static final long WAIT = 4000;
    /** A trip that has not ended by then never will: he has died or the server has lost him. */
    private static final long TRIP = 30_000;

    private static final class Stay {
        final long since;
        volatile long last;
        volatile boolean going;
        /** Has just come out of it or was turned away: must leave it first. */
        volatile boolean over;
        /** Where he has come out, null = he did not leave. */
        volatile Location out;
        /** The server has looked for the portal there, it may stand far from the place it was asked for. */
        volatile boolean vague;

        Stay(long now) {
            since = now;
            last = now;
        }

        /** This step in a portal at this place begins something new. */
        boolean past(long now, Location at) {
            if (going) {
                return now - last > TRIP;
            }
            Location o = out;
            return o != null && (o.getWorld() != at.getWorld() || !vague && o.distanceSquared(at) > 36);
        }
    }

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final Portals portals;
    private final Map<UUID, Stay> stays = new ConcurrentHashMap<>();
    /** Before 1.21 the way out of an end is a respawn: who left and when. */
    private final Map<UUID, Long> leaving = new ConcurrentHashMap<>();
    final Links.Worlds view = new Links.Worlds() {
        @Override
        public Links.Side side(String name) {
            Realm r = worlds.get(name);
            return r == null ? null : Passage.this.side(r);
        }

        @Override
        public boolean server(String name) {
            Realm r = worlds.get(name);
            return r != null && r.kind == null;
        }

        @Override
        public Iterable<String> names() {
            List<String> out = new ArrayList<>();
            Bukkit.getWorlds().forEach(w -> out.add(worlds.of(w).name));
            worlds.all().forEach(r -> out.add(r.name));
            return out;
        }
    };

    Passage(WorldsModule worlds, StartyFyPlugin plugin, Portals portals) {
        this.worlds = worlds;
        this.plugin = plugin;
        this.portals = portals;
    }

    /** Nobody asks in an event, the trip is ours. The way back out of a nether or an end works also when that of the server is switched off. */
    private boolean ours(World from, boolean end) {
        return worlds.folia() || !(end ? Bukkit.getAllowEnd() : Bukkit.getAllowNether()) && side(worlds.of(from)) != (end ? Links.Side.END : Links.Side.NETHER);
    }

    /** Folia before 1.21: the event of the portal cannot be cancelled, but the one of the block can. @return null when it is not needed */
    Class<? extends Event> steps() {
        try {
            return !worlds.folia() || Cancellable.class.isAssignableFrom(EntityPortalEnterEvent.class) ? null
                    : Class.forName("io.papermc.paper.event.entity.EntityInsideBlockEvent").asSubclass(Event.class);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    void step(Event event) {
        try {
            Method block = event.getClass().getMethod("getBlock");
            Method entity = event.getClass().getMethod("getEntity");
            if (inside((Entity) entity.invoke(event), (Block) block.invoke(event))) {
                ((Cancellable) event).setCancelled(true);
            }
        } catch (ReflectiveOperationException e) {
            plugin.trouble("A portal", e);
        }
    }

    void gone(UUID id) {
        stays.remove(id);
        leaving.remove(id);
    }

    Links.Side side(Realm r) {
        if (r.kind != null) {
            return r.kind == Kind.NETHER ? Links.Side.NETHER : r.kind == Kind.END ? Links.Side.END : Links.Side.NORMAL;
        }
        World w = worlds.world(r);
        return w == null || w.getEnvironment() == World.Environment.NORMAL ? Links.Side.NORMAL
                : w.getEnvironment() == World.Environment.NETHER ? Links.Side.NETHER : w.getEnvironment() == World.Environment.THE_END ? Links.Side.END : Links.Side.NORMAL;
    }

    private String target(Realm from, boolean end) {
        return portals.links().target(view, from.name, end);
    }

    /** Between groups with different inventories only players go: anything else could carry things over. */
    private boolean apart(World a, World b) {
        return a != null && b != null && a != b && !worlds.groups().of(a).equals(worlds.groups().of(b));
    }

    /** Where the server itself leads, for the question whether he may go there. */
    private Realm usual(Realm from, boolean end) {
        Links.Side here = side(from);
        World.Environment to = here == Links.Side.NORMAL || end && here == Links.Side.NETHER ? end ? World.Environment.THE_END : World.Environment.NETHER : World.Environment.NORMAL;
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == to) {
                return worlds.of(w);
            }
        }
        return null;
    }

    private double factor() {
        double f = worlds.conf().getDouble("nether-scale");
        return f >= 1 && f <= 1000 ? f : 8;
    }

    /** The place in the other world that belongs to this one, not looked at yet. */
    private Location place(Location at, World to, Links.Side side) {
        WorldBorder b = to.getWorldBorder();
        double x = Links.scale(at.getX(), side, factor(), b.getCenter().getX(), b.getSize());
        double z = Links.scale(at.getZ(), side, factor(), b.getCenter().getZ(), b.getSize());
        double y = Math.max(Ground.min(to) + 5, Math.min(top(to, side), at.getY()));
        return new Location(to, x, y, z, at.getYaw(), at.getPitch());
    }

    /** Under the roof of a nether. */
    private static int top(World w, Links.Side side) {
        return Math.min(w.getMaxHeight() - 6, side == Links.Side.NETHER ? 117 : Integer.MAX_VALUE);
    }

    // ---------------------------------------------------------------- Paper and Spigot: the server asks

    /** @return false = he stays here */
    private boolean may(Player p, Realm to) {
        String no = worlds.closed(p, to);
        if (no != null) {
            portals.tell(p, no, "world", to.alias());
            return false;
        }
        double price = worlds.price(p, to);
        Economy e = price > 0 ? plugin.economy().resolve(null) : null;
        if (price > 0 && (e == null || e.balance(p) < price)) {
            portals.tell(p, "worlds.no-money", "price", plugin.messages().number(price));
            return false;
        }
        return true;
    }

    /** Paid when nobody has anything against the trip any more. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGone(PlayerPortalEvent event) {
        PlayerTeleportEvent.TeleportCause c = event.getCause();
        World w = event.getTo() == null ? null : event.getTo().getWorld();
        if ((c == PlayerTeleportEvent.TeleportCause.END_PORTAL || c == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) && w != null && w != event.getFrom().getWorld()
                && !portals.pay(event.getPlayer(), worlds.price(event.getPlayer(), worlds.of(w)))) {
            event.setCancelled(true);
        }
        if (!event.isCancelled() && event.getTo() != null) { // there he stands in a portal again
            Stay s = new Stay(System.currentTimeMillis());
            s.over = true;
            s.out = event.getTo();
            s.vague = true;
            stays.put(event.getPlayer().getUniqueId(), s);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        boolean end = event.getCause() == PlayerTeleportEvent.TeleportCause.END_PORTAL;
        if (!end && event.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            return;
        }
        Player p = event.getPlayer();
        Realm from = worlds.of(event.getFrom().getWorld());
        String name = target(from, end);
        Realm to = name == null ? event.getTo() == null || event.getTo().getWorld() == null ? null : worlds.of(event.getTo().getWorld()) : worlds.get(name);
        if (name != null && (to == null || worlds.world(to) == null)) {
            event.setCancelled(true);
            portals.tell(p, name.equals(Links.NONE) ? "link.closed" : "worlds.not-loaded", "world", to == null ? name : to.alias());
        } else if (to != null && worlds.world(to) != p.getWorld() && !may(p, to)) {
            event.setCancelled(true);
        } else if (name != null) {
            event.setTo(there(event.getFrom(), from, to, end));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(EntityPortalEvent event) {
        Material m = event.getFrom().getBlock().getType();
        boolean end = m == Material.END_PORTAL || event.getTo() != null && event.getTo().getWorld() != null && event.getTo().getWorld().getEnvironment() == World.Environment.THE_END;
        Realm from = worlds.of(event.getFrom().getWorld());
        String name = m == Material.END_GATEWAY ? null : target(from, end);
        if (name != null) {
            Realm to = worlds.get(name);
            if (to == null || worlds.world(to) == null) {
                event.setCancelled(true);
            } else {
                event.setTo(there(event.getFrom(), from, to, end));
            }
        }
        if (event.getTo() != null && apart(event.getFrom().getWorld(), event.getTo().getWorld())) {
            event.setCancelled(true);
        }
    }

    private Location there(Location at, Realm from, Realm to, boolean end) {
        World w = worlds.world(to);
        return !end ? place(at, w, side(to)) : side(to) == Links.Side.END ? new Location(w, 100.5, 49, 0.5, 90, 0) : worlds.spawn(to);
    }

    /** Old versions show the credits at the way out of an end, then he respawns. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Long since = leaving.remove(p.getUniqueId());
        if (since == null || p.getHealth() <= 0) {
            return;
        }
        String name = target(worlds.of(p.getWorld()), true);
        Realm to = name == null ? null : worlds.get(name);
        if (to != null && side(to) == Links.Side.NORMAL && worlds.world(to) != null) {
            event.setRespawnLocation(worlds.spawn(to));
        }
    }

    // ---------------------------------------------------------------- Folia: nobody asks

    @EventHandler(priority = EventPriority.HIGH)
    public void onEnter(EntityPortalEnterEvent event) {
        Block b = event.getLocation().getBlock();
        if (!ours(b.getWorld(), b.getType() == Material.END_PORTAL)) {
            if (b.getType() == Material.END_PORTAL && event.getEntity() instanceof Player && side(worlds.of(b.getWorld())) == Links.Side.END) {
                leaving.put(event.getEntity().getUniqueId(), System.currentTimeMillis());
            }
        } else if ((Object) event instanceof Cancellable) {
            if (!((Cancellable) (Object) event).isCancelled() && inside(event.getEntity(), b)) {
                ((Cancellable) (Object) event).setCancelled(true);
            }
        } else if (!worlds.folia()) { // the server does nothing here anyway; for old Folia see steps()
            inside(event.getEntity(), b);
        }
    }

    /** Every tick while somebody is in a portal, on his thread. @return whether the server has to leave him alone */
    private boolean inside(Entity e, Block b) {
        boolean end = b.getType() == Material.END_PORTAL;
        if (!end && b.getType() != Material.NETHER_PORTAL) {
            return false;
        }
        Player p = e instanceof Player ? (Player) e : null;
        Realm from = worlds.of(b.getWorld());
        String name = target(from, end);
        if (name == null) {
            Realm to = usual(from, end);
            if (to != null && apart(b.getWorld(), worlds.world(to)) && (p == null || rides(e))) {
                onFoot(e);
                return true;
            }
            String no = p == null || to == null ? null : worlds.closed(p, to);
            if (no != null) {
                portals.tell(p, no, "world", to.alias());
            }
            return no != null;
        }
        if (rides(e)) {
            onFoot(e);
            return true;
        }
        if (p != null && (!plugin.logins().passed(p) || p.getGameMode() == GameMode.SPECTATOR) || p == null && (e.getPortalCooldown() > 0 || closed(b.getWorld(), name))) {
            return true;
        }
        long now = System.currentTimeMillis();
        Location at = b.getLocation();
        Stay s = stays.compute(e.getUniqueId(), (id, old) -> old == null || old.past(now, at) ? new Stay(now) : old);
        if (!s.going) {
            s.last = now;
        }
        boolean waits = p != null && !end && p.getGameMode() != GameMode.CREATIVE;
        if (!s.going && !s.over && now - s.since >= (waits ? WAIT : 0)) {
            s.going = true;
            leave(e, p, b, from, name, end, s);
        }
        return true;
    }

    private boolean closed(World from, String name) {
        Realm to = worlds.get(name);
        return to == null || worlds.world(to) == null || apart(from, worlds.world(to));
    }

    private static boolean rides(Entity e) {
        return e.isInsideVehicle() || !e.getPassengers().isEmpty();
    }

    /** New versions report only the animal, not who sits on it. */
    private void onFoot(Entity e) {
        List<Entity> all = new ArrayList<>(e.getPassengers());
        all.add(e);
        for (Entity x : all) {
            if (x instanceof Player && plugin.logins().passed((Player) x)) {
                portals.tell((Player) x, "portal.on-foot");
            }
        }
    }

    /**
     * Twice a second for everybody who has been in a portal: is he still? The server says something only when he moves,
     * old versions nothing at all while he stands still. On his thread.
     */
    void look(Player p) {
        Stay s = stays.get(p.getUniqueId());
        if (s == null ? !deaf() : s.going) {
            return;
        }
        Block b = touched(p);
        if (b == null) {
            stays.remove(p.getUniqueId());
        } else if (ours(b.getWorld(), b.getType() == Material.END_PORTAL)) {
            inside(p, b);
        }
    }

    /** Some portals here are ours and the server may say nothing about somebody who stands still in one. */
    private boolean deaf() {
        return !worlds.folia() && !(Bukkit.getAllowNether() && Bukkit.getAllowEnd());
    }

    /** Whether there is anybody to {@link #look} at. */
    boolean busy() {
        long now = System.currentTimeMillis();
        stays.values().removeIf(s -> now - s.last > 60_000); // animals that were turned away
        return deaf() || !stays.isEmpty();
    }

    private static Block touched(Player p) {
        org.bukkit.util.BoundingBox b = p.getBoundingBox();
        for (int x = (int) Math.floor(b.getMinX()); x <= Math.floor(b.getMaxX()); x++) {
            for (int y = (int) Math.floor(b.getMinY()); y <= Math.floor(b.getMaxY()); y++) {
                for (int z = (int) Math.floor(b.getMinZ()); z <= Math.floor(b.getMaxZ()); z++) {
                    Block k = p.getWorld().getBlockAt(x, y, z);
                    if (k.getType() == Material.NETHER_PORTAL || k.getType() == Material.END_PORTAL) {
                        return k;
                    }
                }
            }
        }
        return null;
    }

    private void stay(Stay s) {
        s.over = true;
        s.going = false;
        s.last = System.currentTimeMillis();
    }

    private void leave(Entity e, Player p, Block b, Realm from, String name, boolean end, Stay s) {
        Realm to = worlds.get(name);
        World w = to == null ? null : worlds.world(to);
        String no = to == null || w == null ? name.equals(Links.NONE) ? "link.closed" : "worlds.not-loaded" : p == null ? null : worlds.closed(p, to);
        if (no != null) {
            stay(s);
            if (p != null) {
                portals.tell(p, no, "world", to == null ? name : to.alias());
            }
            return;
        }
        Consumer<Location> go = at -> plugin.sched().with(e, () -> {
            if (at == null || !e.isValid() || p != null && p.isDead() || e.getWorld() != b.getWorld()) {
                stay(s);
                if (p != null && at == null) {
                    portals.tell(p, "portal.no-room", "world", to.alias());
                }
                return;
            }
            at.setYaw(e.getLocation().getYaw());
            at.setPitch(e.getLocation().getPitch());
            go(e, p, to, at, s);
        });
        if (!end) {
            int[] here = foot(b);
            portals.know(b.getWorld(), here, true);
            nether(place(e.getLocation(), w, side(to)), side(to), p, go);
        } else if (side(to) == Links.Side.END) {
            platform(w, () -> go.accept(new Location(w, 100.5, 49, 0.5, 90, 0)));
        } else {
            Location spawn = worlds.spawn(to);
            Ground.safe(plugin.sched(), spawn, safe -> go.accept(safe == null ? spawn : safe));
        }
    }

    private void go(Entity e, Player p, Realm to, Location at, Stay s) {
        double price = p == null ? 0 : worlds.price(p, to);
        if (p == null) {
            Compat.teleport(e, at).whenComplete((ok, error) -> plugin.sched().with(e, () -> {
                e.setPortalCooldown(300);
                stays.remove(e.getUniqueId());
            }));
        } else if (!portals.pay(p, price)) {
            stay(s);
        } else {
            portals.send(p, at, () -> {
                stay(s);
                s.out = at;
                if (price > 0) {
                    plugin.messages().send(p, "portal.paid", "price", plugin.messages().number(price));
                }
            }, () -> {
                portals.giveBack(p, price);
                stay(s);
            });
        }
    }

    // ---------------------------------------------------------------- portals in the other world

    /** The lowest corner of the portal this block belongs to: {x, y, z, 1 = along x}. */
    private static int[] foot(Block b) {
        BlockData d = b.getBlockData();
        boolean alongX = !(d instanceof Orientable) || ((Orientable) d).getAxis() == Axis.X;
        while (b.getRelative(0, -1, 0).getType() == Material.NETHER_PORTAL) {
            b = b.getRelative(0, -1, 0);
        }
        while (b.getRelative(alongX ? -1 : 0, 0, alongX ? 0 : -1).getType() == Material.NETHER_PORTAL) {
            b = b.getRelative(alongX ? -1 : 0, 0, alongX ? 0 : -1);
        }
        return new int[] {b.getX(), b.getY(), b.getZ(), alongX ? 1 : 0};
    }

    private static Location middle(World w, int[] foot) {
        return new Location(w, foot[0] + (foot[3] == 1 ? 1 : .5), foot[1], foot[2] + (foot[3] == 1 ? .5 : 1));
    }

    /** The nearest one that is there, else a new one. The answer comes on some thread, null = no room. */
    private void nether(Location near, Links.Side side, Player p, Consumer<Location> answer) {
        int far = side == Links.Side.NETHER ? 16 : 128;
        List<int[]> all = portals.known(near.getWorld());
        all.removeIf(k -> Math.abs(k[0] - near.getX()) > far || Math.abs(k[2] - near.getZ()) > far);
        all.sort(java.util.Comparator.comparingDouble(k -> middle(near.getWorld(), k).distanceSquared(near)));
        next(all, 0, near, side, p, answer);
    }

    private void next(List<int[]> all, int i, Location near, Links.Side side, Player p, Consumer<Location> answer) {
        World w = near.getWorld();
        if (i >= all.size()) {
            build(near, side, p, 0, answer);
            return;
        }
        int[] k = all.get(i);
        Location at = middle(w, k);
        Ground.at(plugin.sched(), at, () -> {
            if (w.getBlockAt(k[0], k[1], k[2]).getType() == Material.NETHER_PORTAL) {
                answer.accept(at);
            } else {
                portals.know(w, k, false);
                next(all, i + 1, near, side, p, answer);
            }
        });
    }

    private static final int[][] AROUND = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

    /** One chunk after another, everything inside of one chunk. */
    private void build(Location near, Links.Side side, Player p, int n, Consumer<Location> answer) {
        if (n >= AROUND.length || !worlds.conf().getBoolean("build-portals")) {
            answer.accept(null);
            return;
        }
        World w = near.getWorld();
        int cx = (near.getBlockX() >> 4) + AROUND[n][0];
        int cz = (near.getBlockZ() >> 4) + AROUND[n][1];
        Location middle = new Location(w, (cx << 4) + 8, near.getY(), (cz << 4) + 8);
        if (!w.getWorldBorder().isInside(middle)) {
            build(near, side, p, n + 1, answer);
            return;
        }
        Ground.at(plugin.sched(), middle, () -> {
            int[] foot = site(w, cx, cz, near, side);
            boolean natural = foot != null;
            if (!natural) {
                foot = new int[] {Math.max((cx << 4) + 2, Math.min((cx << 4) + 12, near.getBlockX())),
                        (int) Math.max(Ground.min(w) + 6, Math.min(top(w, side) - 4, Math.max(70, near.getY()))), Math.max((cz << 4) + 2, Math.min((cz << 4) + 12, near.getBlockZ())), 1};
            }
            if (p != null && !free(p, w, foot)) {
                build(near, side, p, n + 1, answer);
                return;
            }
            raise(w, foot, !natural);
            portals.know(w, foot, true);
            answer.accept(middle(w, foot));
        });
    }

    private static boolean open(Block b) {
        return b.isPassable() && !b.isLiquid();
    }

    /** Ground for a frame with room before and behind it, as near as this chunk has one. */
    private static int[] site(World w, int cx, int cz, Location near, Links.Side side) {
        int[] best = null;
        double least = Double.MAX_VALUE;
        int top = top(w, side) - 4;
        for (int x = (cx << 4) + 2; x <= (cx << 4) + 12; x += 2) {
            for (int z = (cz << 4) + 2; z <= (cz << 4) + 13; z += 2) {
                int from = side == Links.Side.NETHER ? top : Math.min(top, w.getHighestBlockYAt(x, z) + 1);
                for (int y = from; y > Ground.min(w) + 5; y--) {
                    Location at = new Location(w, x + 1, y, z + .5);
                    double d = at.distanceSquared(near);
                    if (d < least && w.getBlockAt(x, y - 1, z).getType().isOccluding() && open(w.getBlockAt(x, y, z)) && fits(w, x, y, z)) {
                        least = d;
                        best = new int[] {x, y, z, 1};
                    }
                }
            }
        }
        return best;
    }

    private static boolean fits(World w, int x, int y, int z) {
        for (int dx = -1; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!w.getBlockAt(x + dx, y - 1, z + dz).getType().isOccluding()) {
                    return false;
                }
                for (int dy = 0; dy <= 3; dy++) {
                    if (!open(w.getBlockAt(x + dx, y + dy, z + dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static void raise(World w, int[] f, boolean floor) {
        BlockData air = Material.AIR.createBlockData();
        BlockData stone = Material.OBSIDIAN.createBlockData();
        for (int dx = -1; dx <= 2; dx++) {
            for (int dy = -1; dy <= 3; dy++) {
                boolean rim = dx == -1 || dx == 2 || dy == -1 || dy == 3;
                w.getBlockAt(f[0] + dx, f[1] + dy, f[2]).setBlockData(rim ? stone : air, false);
                for (int dz = -1; dz <= 1 && floor; dz += 2) {
                    w.getBlockAt(f[0] + dx, f[1] + dy, f[2] + dz).setBlockData(dy == -1 ? stone : air, false);
                }
            }
        }
        fill(w, new Box(f[0], f[1], f[2], f[0] + 1, f[1] + 2, f[2]), true);
    }

    private static void fill(World w, Box b, boolean alongX) {
        Orientable d = (Orientable) Material.NETHER_PORTAL.createBlockData();
        d.setAxis(alongX ? Axis.X : Axis.Z);
        for (int x = b.x1; x <= b.x2; x++) {
            for (int y = b.y1; y <= b.y2; y++) {
                for (int z = b.z1; z <= b.z2; z++) {
                    w.getBlockAt(x, y, z).setBlockData(d, false);
                }
            }
        }
    }

    /** The obsidian under those who come into an end, as the server makes it. */
    private void platform(World w, Runnable then) {
        Ground.at(plugin.sched(), new Location(w, 100, 49, 0), () -> {
            half(w, 0, 2);
            Ground.at(plugin.sched(), new Location(w, 100, 49, -1), () -> { // it lies on two chunks
                half(w, -2, -1);
                then.run();
            });
        });
    }

    private static void half(World w, int z1, int z2) {
        for (int x = 98; x <= 102; x++) {
            for (int z = z1; z <= z2; z++) {
                w.getBlockAt(x, 48, z).setType(Material.OBSIDIAN, false);
                for (int y = 49; y <= 51; y++) {
                    w.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
            }
        }
    }

    /** Whether no part of a new portal, with the ground around it, lies in the land of others. */
    private boolean free(Player p, World w, int[] foot) {
        for (int x = -1; x <= 2; x++) {
            for (int y = -1; y <= 3; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (!plugin.lands().mayBuild(p, new Location(w, foot[0] + x, foot[1] + y, foot[2] + z))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** A frame in one of our worlds: Folia lets the fire burn and does nothing. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        Block b = event.getBlock();
        Realm r = worlds.folia() ? worlds.of(b.getWorld()) : null;
        String to = r == null || r.kind == null ? null : target(r, false);
        if (to == null || to.equals(Links.NONE) || event.getPlayer() != null && !plugin.lands().mayBuild(event.getPlayer(), b.getLocation())) {
            return;
        }
        plugin.sched().regionLater(b.getLocation(), () -> {
            World w = b.getWorld();
            Frame f = Frame.find(new Frame.Ground() {
                @Override
                public boolean wall(int x, int y, int z) {
                    return w.getBlockAt(x, y, z).getType() == Material.OBSIDIAN;
                }

                @Override
                public boolean free(int x, int y, int z) {
                    String t = w.getBlockAt(x, y, z).getType().name();
                    return t.equals("AIR") || t.equals("CAVE_AIR") || t.equals("FIRE") || t.equals("SOUL_FIRE");
                }
            }, b.getX(), b.getY(), b.getZ(), 2, 3);
            if (f != null) {
                fill(w, f.inside, f.alongX);
                portals.know(w, new int[] {f.inside.x1, f.inside.y1, f.inside.z1, f.alongX ? 1 : 0}, true);
                Compat.sound(b.getLocation(), "block.portal.trigger", .4f, 1.4f);
            }
        }, 1L);
    }
}
