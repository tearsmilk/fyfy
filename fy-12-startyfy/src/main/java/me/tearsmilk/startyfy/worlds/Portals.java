package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.base.Spot;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Ground;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ThreadLocalRandom;

/** Portals of the owner and the links between worlds: data/portals.yml. The portals of the game are in {@link Passage}. */
final class Portals implements Listener {

    private static final int SEEN_FROM = 32;
    /** So many portals of the game are remembered, the oldest are forgotten first. */
    private static final int KNOWN = 5000;

    private final WorldsModule worlds;
    private final StartyFyPlugin plugin;
    private final DataFile file;
    private final Links links = new Links();
    private final Map<String, Portal> all = new ConcurrentSkipListMap<>();
    /** Portals of the game that were used or built, "world;x;y;z;axis". */
    private final Set<String> known = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
    /** The portal a player stands in: he has to leave it before it works again. */
    private final Map<UUID, String> in = new ConcurrentHashMap<>();
    /** "uuid portal" -> when it works again for him. */
    private final Map<String, Long> pauses = new ConcurrentHashMap<>();
    private final Map<UUID, Long> told = new ConcurrentHashMap<>();
    private final Map<UUID, String> what = new ConcurrentHashMap<>();
    private final Passage passage;
    private final PortalCommands commands;

    Portals(WorldsModule worlds, StartyFyPlugin plugin) {
        this.worlds = worlds;
        this.plugin = plugin;
        file = new DataFile(plugin, "portals", this::write);
        read();
        passage = new Passage(worlds, plugin, this);
        commands = new PortalCommands(worlds, plugin, this);
    }

    Passage passage() {
        return passage;
    }

    PortalCommands commands() {
        return commands;
    }

    Links links() {
        return links;
    }

    Map<String, Portal> all() {
        return all;
    }

    void put(Portal p) {
        all.put(p.name, p);
        file.save();
    }

    void remove(Portal p) {
        all.remove(p.name);
        file.save();
    }

    void save() {
        file.save();
    }

    // ---------------------------------------------------------------- the file

    private void read() {
        YamlConfiguration y = file.read();
        ConfigurationSection s = y.getConfigurationSection("links");
        for (String from : s == null ? new String[0] : s.getKeys(false).toArray(new String[0])) {
            for (Links.Side side : new Links.Side[] {Links.Side.NETHER, Links.Side.END}) {
                String to = s.getString(from + "." + side.name().toLowerCase(Locale.ROOT));
                if (to != null) {
                    links.set(from.toLowerCase(Locale.ROOT), side, to.toLowerCase(Locale.ROOT));
                }
            }
        }
        s = y.getConfigurationSection("portals");
        for (String name : s == null ? new String[0] : s.getKeys(false).toArray(new String[0])) {
            Portal p = Portal.read(name, s.getConfigurationSection(name));
            if (p == null) {
                plugin.getLogger().warning("data/portals.yml: the portal " + name + " is not understood and left out");
            } else {
                all.put(name, p);
            }
        }
        known.addAll(y.getStringList("known"));
    }

    private YamlConfiguration write() {
        YamlConfiguration y = new YamlConfiguration();
        links.all().forEach((from, l) -> {
            y.set("links." + from + ".nether", l.nether);
            y.set("links." + from + ".end", l.end);
        });
        all.forEach((name, p) -> p.write(y.createSection("portals." + name)));
        synchronized (known) {
            y.set("known", known.isEmpty() ? null : new ArrayList<>(known));
        }
        return y;
    }

    /** Portals of the game in this world: {x, y, z, 1 = along x}. */
    List<int[]> known(World w) {
        List<int[]> out = new ArrayList<>();
        synchronized (known) {
            for (String line : known) {
                String[] p = line.split(";");
                if (p.length == 5 && p[0].equals(w.getName())) {
                    try {
                        out.add(new int[] {Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), p[4].equals("x") ? 1 : 0});
                    } catch (NumberFormatException ignored) {
                        // not ours
                    }
                }
            }
        }
        return out;
    }

    void know(World w, int[] at, boolean there) {
        String line = w.getName() + ";" + at[0] + ";" + at[1] + ";" + at[2] + ";" + (at[3] == 1 ? "x" : "z");
        boolean changed;
        synchronized (known) {
            changed = there ? known.add(line) : known.remove(line);
            if (known.size() > KNOWN) {
                known.remove(known.iterator().next());
            }
        }
        if (changed) {
            file.save();
        }
    }

    // ---------------------------------------------------------------- texts and money

    /** Not every tick while he stands there. */
    void tell(Player p, String key, String... values) {
        long now = System.currentTimeMillis();
        Long last = told.get(p.getUniqueId());
        if (!key.equals(what.put(p.getUniqueId(), key)) || last == null || now - last > 3000 || now < last) {
            told.put(p.getUniqueId(), now);
            plugin.messages().send(p, key, values);
        }
    }

    /** @return false when he cannot pay; he is told */
    boolean pay(Player p, double price) {
        Economy e = price > 0 ? plugin.economy().resolve(null) : null;
        if (price > 0 && (e == null || !e.available() || !e.withdraw(p, price))) {
            tell(p, "worlds.no-money", "price", plugin.messages().number(price));
            return false;
        }
        return true;
    }

    void giveBack(Player p, double price) {
        Economy e = price > 0 ? plugin.economy().resolve(null) : null;
        if (e != null) {
            e.deposit(p, price);
        }
    }

    // ---------------------------------------------------------------- portals of the owner

    Portal at(Location l) {
        if (all.isEmpty() || l.getWorld() == null) {
            return null;
        }
        String w = l.getWorld().getName();
        for (Portal p : all.values()) {
            if (p.world.equals(w) && (p.box.contains(l.getBlockX(), l.getBlockY(), l.getBlockZ()) || p.box.contains(l.getBlockX(), l.getBlockY() + 1, l.getBlockZ()))) {
                return p;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location a = event.getFrom();
        Location b = event.getTo();
        if (all.isEmpty() || b == null || a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ() && a.getWorld() == b.getWorld()) {
            return;
        }
        Player p = event.getPlayer();
        Portal now = at(b);
        String was = now == null ? in.remove(p.getUniqueId()) : in.put(p.getUniqueId(), now.name);
        if (now != null && !now.name.equals(was)) {
            use(p, now);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Portal now = at(event.getPlayer().getLocation());
        if (now != null) {
            in.put(event.getPlayer().getUniqueId(), now.name);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        in.remove(event.getPlayer().getUniqueId());
        told.remove(event.getPlayer().getUniqueId());
        what.remove(event.getPlayer().getUniqueId());
        passage.gone(event.getPlayer().getUniqueId());
        long now = System.currentTimeMillis();
        pauses.values().removeIf(t -> t < now);
    }

    private Location goal(Portal portal) {
        switch (portal.way()) {
            case "world":
                Realm r = worlds.get(portal.goal());
                return r == null || worlds.world(r) == null ? null : worlds.spawn(r);
            case "warp":
                return plugin.warp(portal.goal());
            case "place":
                return Spot.read(portal.goal());
            default:
                return null;
        }
    }

    /** On the thread of the player. */
    void use(Player p, Portal portal) {
        if (!plugin.logins().passed(p) || p.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            return;
        }
        boolean free = p.hasPermission("startyfy.portals.free");
        if (portal.permission && !p.hasPermission("startyfy.portal." + portal.name)) {
            tell(p, "portal.no-entry");
            return;
        }
        long fight = plugin.travel().fighting(p);
        if (fight > 0) {
            tell(p, "portal.fight", "time", plugin.messages().time(fight));
            return;
        }
        String pause = p.getUniqueId() + " " + portal.name;
        long left = free || portal.cooldown <= 0 ? 0 : pauses.getOrDefault(pause, 0L) - System.currentTimeMillis();
        if (left > 0) {
            tell(p, "portal.wait", "time", plugin.messages().time((left + 999) / 1000));
            return;
        }
        Location to = goal(portal);
        if (to == null) {
            tell(p, portal.to.isEmpty() ? "portal.no-target" : "portal.target-gone", "portal", portal.name);
            return;
        }
        Realm there = worlds.of(to.getWorld());
        boolean other = to.getWorld() != p.getWorld();
        String no = other && there != null ? worlds.closed(p, there) : null;
        if (no != null) {
            tell(p, no, "world", there.alias());
            return;
        }
        double price = (free ? 0 : portal.price) + (other && there != null ? worlds.price(p, there) : 0);
        Ground.safe(plugin.sched(), to, safe -> {
            boolean enter = plugin.lands().mayEnter(p, to);
            plugin.sched().with(p, () -> {
                boolean flies = p.getGameMode() == org.bukkit.GameMode.CREATIVE;
                if (!p.isOnline() || p.isDead()) {
                    return;
                }
                if (!enter) {
                    tell(p, "travel.closed");
                } else if (safe == null && !flies) {
                    tell(p, "travel.not-safe");
                } else if (pay(p, price)) {
                    if (portal.cooldown > 0) {
                        pauses.put(pause, System.currentTimeMillis() + portal.cooldown * 1000);
                    }
                    send(p, safe == null ? to : safe, () -> {
                        Portal other2 = at(p.getLocation());
                        if (other2 != null) { // the way back stands right here
                            in.put(p.getUniqueId(), other2.name);
                        }
                        if (price > 0) {
                            plugin.messages().send(p, "portal.paid", "price", plugin.messages().number(price));
                        }
                    }, () -> {
                        giveBack(p, price);
                        pauses.remove(pause);
                    });
                }
            });
        });
    }

    /** At once, a portal does not wait. On the thread of the player. */
    void send(Player p, Location to, Runnable arrived, Runnable failed) {
        Location from = p.getLocation();
        p.eject();
        p.leaveVehicle();
        p.setFallDistance(0);
        Compat.teleport(p, to).whenComplete((ok, error) -> plugin.sched().with(p, () -> {
            if (!Boolean.TRUE.equals(ok)) {
                failed.run();
                tell(p, "travel.failed");
                return;
            }
            plugin.travel().remember(p, from);
            p.setFallDistance(0);
            arrived.run();
        }));
    }

    // ---------------------------------------------------------------- what one sees

    static Particle particle(String look) {
        Particle x = Compat.particle(look);
        return x != null && (x.getDataType() == Void.class || x.getDataType() == Particle.DustOptions.class) ? x : null;
    }

    /** Every half second: who has left a portal of the game, and the sparks of our own. */
    void draw() {
        if (all.isEmpty() && !passage.busy()) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                passage.look(p);
                Location me = p.getLocation();
                for (Portal portal : all.values()) {
                    Particle x = portal.world.equals(me.getWorld().getName()) && near(portal, me) && !portal.look.equals("none") ? particle(portal.look) : null;
                    if (x != null) {
                        sparks(p, portal, x);
                    }
                }
            });
        }
    }

    private static boolean near(Portal p, Location me) {
        return me.getX() > p.box.x1 - SEEN_FROM && me.getX() < p.box.x2 + SEEN_FROM && me.getZ() > p.box.z1 - SEEN_FROM && me.getZ() < p.box.z2 + SEEN_FROM
                && me.getY() > p.box.y1 - SEEN_FROM && me.getY() < p.box.y2 + SEEN_FROM;
    }

    private static void sparks(Player p, Portal portal, Particle x) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Object data = x.getDataType() == Void.class ? null : new Particle.DustOptions(org.bukkit.Color.fromRGB(0x38, 0xBD, 0xF8), 1.4f);
        for (int i = (int) Math.min(16, 3 + portal.box.volume() * 2); i > 0; i--) {
            p.spawnParticle(x, portal.box.x1 + r.nextDouble() * portal.box.width(), portal.box.y1 + r.nextDouble() * portal.box.height(),
                    portal.box.z1 + r.nextDouble() * portal.box.length(), 1, 0, 0, 0, 0, data);
        }
    }
}
