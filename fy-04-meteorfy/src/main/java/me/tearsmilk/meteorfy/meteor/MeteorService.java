package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Effect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/** Runs the events: schedule, queue, and the steps of the current meteorite. One at a time. */
public final class MeteorService {

    private final MeteorFyPlugin plugin;
    private volatile Meteor current;
    /** When the next scheduled meteorite is due. */
    private volatile long nextAt;
    /** Nothing starts by itself before this moment. */
    private volatile long quietUntil;

    public MeteorService(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration config() {
        return plugin.getConfig();
    }

    public Meteor current() {
        return current;
    }

    /** Seconds to the next scheduled meteorite, or -1 when the schedule is off. */
    public long nextIn() {
        return config().getBoolean("schedule.enabled", true) ? Math.max(0, (nextAt - System.currentTimeMillis()) / 1000) : -1;
    }

    /** Whether the scheduled meteorite is due but too few players are online. */
    public boolean waitsForPlayers() {
        return config().getBoolean("schedule.enabled", true) && current == null && System.currentTimeMillis() >= nextAt
                && Bukkit.getOnlinePlayers().size() < config().getInt("schedule.min-players", 2);
    }

    public void schedule() {
        double extra = ThreadLocalRandom.current().nextDouble() * Math.max(0, config().getDouble("schedule.random-extra-minutes", 10));
        nextAt = System.currentTimeMillis() + (long) ((Math.max(0.1, config().getDouble("schedule.interval-minutes", 40)) + extra) * 60_000);
    }

    // ---- starting ----------------------------------------------------------

    /** Every second on the global thread. */
    public void tick() {
        Meteor m = current;
        if (m != null) {
            switch (m.state()) {
                case SEARCHING:
                    if (System.currentTimeMillis() - m.created > 10 * 60_000) {
                        abort(m, "the search of a place got stuck");
                    }
                    break;
                case COUNTDOWN:
                    countdown(m);
                    break;
                case FALLING:
                    if (System.currentTimeMillis() > m.fallDeadline) {
                        abort(m, "the landing area was not ticking");
                    }
                    break;
                case LANDED:
                    landed(m);
                    break;
                default:
            }
            return;
        }
        long now = System.currentTimeMillis();
        int online = Bukkit.getOnlinePlayers().size();
        if (now < quietUntil) {
            return;
        }
        Order o = plugin.queue().peek();
        if (o != null && online > 0) {
            MeteorType type = plugin.types().get(o.type);
            if (type == null) {
                plugin.getLogger().warning("The ordered type '" + o.type + "' is not in types.yml any more");
                plugin.queue().cancel(o);
            } else {
                begin(type, o, null, null);
            }
            return;
        }
        if (config().getBoolean("schedule.enabled", true) && now >= nextAt && online >= config().getInt("schedule.min-players", 2)) {
            schedule();
            MeteorType type = plugin.types().random(ThreadLocalRandom.current());
            if (type != null) {
                begin(type, null, null, null);
            }
        }
    }

    /**
     * Global thread only.
     *
     * @param at   a place from a command, or null for the configured places
     * @param from who gets the result of the search, or null
     * @return false when another meteorite is active
     */
    public boolean begin(MeteorType type, Order order, Location at, CommandSender from) {
        if (current != null) {
            return false;
        }
        Meteor m = new Meteor(type, order);
        current = m;
        plugin.finder().find(type, at, () -> current == m, site -> plugin.sched().global(() -> found(m, site, from)));
        return true;
    }

    private void found(Meteor m, Site site, CommandSender from) {
        if (current != m) {
            release(site);
            return;
        }
        if (site == null) {
            m.end();
            current = null;
            quietUntil = System.currentTimeMillis() + 60_000;
            if (from != null) {
                plugin.messages().send(from, plugin.finder().mountain() ? "admin.mountain" : "admin.no-place");
            }
            failed(m.order);
            return;
        }
        m.site = site;
        m.secondsLeft = Math.max(1, config().getInt("countdown.seconds", 120));
        m.move(Meteor.State.SEARCHING, Meteor.State.COUNTDOWN);
        plugin.getLogger().info("Meteorite " + m.type.id + " is coming to " + site.world.getName() + " " + site.x + " " + site.y + " " + site.z
                + " (" + site.form.shape + ", size " + site.form.size + ", places checked: " + site.attempts + ")");
        if (m.order != null && !m.order.name.isEmpty()) {
            broadcast(m, "announce.summoned");
        }
        broadcast(m, "announce.coming");
        title(m, "title.coming");
        soundAll("sounds.announce");
        plugin.guide().tick(m);
    }

    private void countdown(Meteor m) {
        int left = --m.secondsLeft;
        if (left <= 2 && m.landing == null) {
            m.landing = new Landing(plugin, m);
            m.landing.start();
        }
        if (left <= 0) {
            fall(m);
        } else if (config().getIntegerList("countdown.announce-at").contains(left)) {
            broadcast(m, "announce.countdown");
            soundAll("sounds.countdown");
        }
        plugin.guide().tick(m);
    }

    // ---- falling and landing -----------------------------------------------

    private void fall(Meteor m) {
        int ticks = Math.max(20, (int) (config().getDouble("fall.seconds", 4) * 20));
        m.fallDeadline = System.currentTimeMillis() + ticks * 50L * 4 + 20_000;
        if (m.move(Meteor.State.COUNTDOWN, Meteor.State.FALLING)) {
            broadcast(m, "announce.falling");
            plugin.effects().fall(m, ticks, () -> impact(m));
        }
    }

    /** On the thread that owns the landing area. */
    private void impact(Meteor m) {
        Site s = m.site;
        if (current != m || m.state() != Meteor.State.FALLING) {
            return;
        }
        Landing l = m.landing;
        if (!l.ready) { // a slow disk or a very short fall: it hangs over the crater until all is ready
            plugin.sched().regionLater(s.at(0), () -> impact(m), 1L);
            return;
        }
        String bad = l.bad != null ? l.bad : plugin.terrain().things(s);
        if (bad != null) {
            abort(m, l.bad != null ? bad : "the landing place has changed: " + bad);
            return;
        }
        m.journal = l.journal;
        plugin.effects().impact(m);
        ArrayDeque<Long> left = new ArrayDeque<>();
        int cx = s.x >> 4;
        int cz = s.z >> 4;
        m.journal.chunks.keySet().stream().sorted(Comparator.comparingInt((Long k) ->
                Math.max(Math.abs(Journal.chunkX(k) - cx), Math.abs(Journal.chunkZ(k) - cz)))).forEach(left::add);
        if (place(m, left)) {
            plugin.sched().steps(s.at(0), () -> place(m, left));
        }
    }

    /** The blocks of the crater, the middle first, over a few ticks behind the smoke. @return whether there are more */
    private boolean place(Meteor m, ArrayDeque<Long> left) {
        if (m.state() != Meteor.State.FALLING) {
            return false; // stopped; what stands is put back by the one who stopped it
        }
        try {
            plugin.craters().place(m.journal, m.site.world, left);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not write the crater file, the meteorite is cancelled", e);
            abort(m, "disk error");
            return false;
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not place the meteorite, the terrain is put back", e);
            abort(m, "internal error");
            return false;
        }
        if (left.isEmpty()) {
            stands(m);
        }
        return !left.isEmpty();
    }

    private void stands(Meteor m) {
        Site s = m.site;
        Landing l = m.landing;
        List<Cell> plan = l.plan;
        Journal j = m.journal;
        int total = 0;
        for (Cell c : plan) {
            if (c.kind == Cell.Kind.SHELL || c.kind == Cell.Kind.CORE) {
                total++;
                if (!c.late) {
                    m.blocks.put(c.key(), c.kind);
                }
            }
        }
        m.total = total;
        m.secondsLeft = m.type.duration;
        m.hotUntil = System.currentTimeMillis() + (long) (config().getDouble("core.hot-seconds", 10) * 1000);
        if (!m.move(Meteor.State.FALLING, Meteor.State.LANDED)) { // stopped by an admin at this very moment
            return;
        }
        if (m.order != null) {
            plugin.queue().done(m.order);
        }
        plugin.effects().hit(m, eject(m));
        for (Pieces.Piece p : l.pieces) {
            int ticks = plugin.effects().fly(m, p);
            plugin.sched().regionLater(s.at(0), () -> land(m, p), ticks);
        }
        broadcast(m, "announce.landed");
        title(m, "title.landed");
        plugin.hologram().update(m);
    }

    /** Whoever stood where the body is now comes out at the rim of the crater. @return them */
    private Set<UUID> eject(Meteor m) {
        Site s = m.site;
        Set<UUID> out = new HashSet<>();
        for (Entity e : s.world.getNearbyEntities(s.box())) {
            Location at = e.getLocation();
            if (!CraterStore.living(e) || !CraterStore.stuck(e) && !covered(m, at)) {
                continue;
            }
            double dx = at.getX() - s.x - 0.5;
            double dz = at.getZ() - s.z - 0.5;
            double far = Math.hypot(dx, dz);
            for (int i = 0; i < 16; i++) { // the way it was already going, else to the sides
                double angle = Math.atan2(far < 0.01 ? 1 : dz, dx) + (i + 1) / 2 * (i % 2 == 0 ? 1 : -1) * Math.PI / 8;
                int x = (int) Math.floor(s.x + 0.5 + Math.cos(angle) * (s.form.bowl + 1.5));
                int z = (int) Math.floor(s.z + 0.5 + Math.sin(angle) * (s.form.bowl + 1.5));
                Integer y = plugin.terrain().ground(s.world, x, z);
                if (y != null && s.world.getBlockAt(x, y + 1, z).isPassable() && s.world.getBlockAt(x, y + 2, z).isPassable()
                        && !s.world.getBlockAt(x, y + 1, z).isLiquid()) {
                    Compat.teleport(e, new Location(s.world, x + 0.5, y + 1, z + 0.5, at.getYaw(), at.getPitch()));
                    out.add(e.getUniqueId());
                    break;
                }
            }
        }
        plugin.craters().lift(s, s.at(0), s.radius(), s.maxY() - s.y); // no free place at the rim: on top
        return out;
    }

    /** In a crack or a hollow with the body over the head. */
    private static boolean covered(Meteor m, Location at) {
        for (int y = at.getBlockY(); y <= m.site.maxY(); y++) {
            if (m.blocks.containsKey(Cell.key(at.getBlockX(), y, at.getBlockZ()))) {
                return true;
            }
        }
        return false;
    }

    /** A piece comes down. On the thread that owns the crater, like the clean-up, so the two never mix. */
    private void land(Meteor m, Pieces.Piece p) {
        if (m.state() != Meteor.State.LANDED) {
            return; // its places were never changed
        }
        plugin.craters().placeLate(m.site.world, p.cells);
        for (Cell c : p.cells) {
            if (c.kind == Cell.Kind.SHELL || c.kind == Cell.Kind.CORE) {
                m.blocks.put(c.key(), c.kind);
            }
        }
        plugin.craters().lift(m.site, p.at, 4, 4);
        plugin.effects().land(m, p);
    }

    /** Global thread. An order that cannot land is tried a few times and then paid back, so that it never blocks the queue. */
    private void failed(Order o) {
        if (o == null) {
            return;
        }
        if (++o.failed < Math.max(1, config().getInt("queue.tries", 3))) {
            if (o.failed == 1) {
                plugin.queue().tell(o, "queue.retry", "");
            }
            return;
        }
        plugin.getLogger().warning("Order " + o.type + " of " + o.name + " could not land " + o.failed + " times and is removed from the queue");
        plugin.queue().tell(o, "queue.no-place", "");
        plugin.queue().cancel(o);
    }

    /** Before anything has changed in the world. A queued order stays and falls again later. */
    private void abort(Meteor m, String why) {
        Meteor.State was = m.end();
        if (was == Meteor.State.OVER || was == Meteor.State.LANDED) {
            return;
        }
        plugin.getLogger().warning("Meteorite " + m.type.id + " did not land: " + why);
        if (m.site != null) {
            broadcast(m, "announce.burned");
        }
        discard(m);
        putBack(m);
        plugin.sched().global(() -> failed(m.order));
        over(m);
    }

    /** Stopped while the blocks were being placed. */
    private void putBack(Meteor m) {
        if (m.journal != null) {
            plugin.sched().regionLater(m.site.at(0), () -> plugin.craters().restoreAll(m.journal, m.site), 1L);
        }
    }

    /** The crater file was written before the impact that did not happen. */
    private void discard(Meteor m) {
        Landing l = m.landing;
        if (l != null) {
            plugin.sched().async(() -> { // after the file, which is written by the same thread
                if (l.journal != null && m.journal == null) {
                    plugin.craters().discard(l.journal);
                }
            });
        }
    }

    // ---- on the ground -----------------------------------------------------

    private void landed(Meteor m) {
        int left = --m.secondsLeft;
        if (m.hot()) {
            burn(m);
        }
        if (m.blocks.isEmpty() && m.closeOnce()) {
            m.secondsLeft = Math.min(left, Math.max(0, config().getInt("finish.delay-when-mined", 15)));
            broadcast(m, "announce.mined-out");
        }
        if (m.secondsLeft <= 0) {
            finish(m);
            return;
        }
        plugin.hologram().update(m);
        plugin.guide().tick(m);
    }

    private void burn(Meteor m) {
        double radius = m.site.form.radius + config().getDouble("core.burn-distance", 3);
        double damage = config().getDouble("core.damage", 2);
        int fire = config().getInt("core.fire-ticks", 40);
        Location core = m.site.at(m.site.form.center);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> {
                if (p.isDead() || p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE
                        || !p.getWorld().equals(core.getWorld()) || p.getLocation().distance(core) > radius) {
                    return;
                }
                if (fire > 0) {
                    p.setFireTicks(Math.max(p.getFireTicks(), fire));
                }
                if (damage > 0) {
                    p.damage(damage);
                }
                Compat.actionBar(p, plugin.messages().get("mine.hot-near"));
            });
        }
    }

    /**
     * A player broke a block of the meteorite. Runs on the thread that owns the block.
     *
     * @return whether the block is gone
     */
    public boolean mine(Meteor m, Block block, Player player) {
        long key = Cell.key(block.getX(), block.getY(), block.getZ());
        Cell.Kind kind = m.blocks.get(key);
        if (kind == null || m.state() != Meteor.State.LANDED) {
            return false;
        }
        if (!player.hasPermission("meteorfy.mine")) {
            plugin.messages().send(player, "general.no-permission");
            return false;
        }
        if (player.getGameMode() == GameMode.CREATIVE && !config().getBoolean("loot.creative", false)) {
            Compat.actionBar(player, plugin.messages().get("mine.creative"));
            return false;
        }
        if (kind == Cell.Kind.CORE && m.hot()) {
            Compat.actionBar(player, plugin.messages().get("mine.hot-block", "time",
                    String.valueOf(Math.max(1, (m.hotUntil - System.currentTimeMillis() + 999) / 1000))));
            return false;
        }
        if (m.blocks.remove(key) == null) {
            return false;
        }
        block.setType(Material.AIR, false); // never through the vanilla break: no drops, no neighbour updates
        m.mined(player.getUniqueId(), player.getName());
        for (int[] c : Crumble.around(m.blocks, block.getX(), block.getY(), block.getZ(), kind, m.type.crumble)) {
            Block next = block.getWorld().getBlockAt(c[0], c[1], c[2]);
            if (plugin.sched().owns(next.getLocation()) && m.blocks.remove(Cell.key(c[0], c[1], c[2])) != null) {
                next.getWorld().playEffect(next.getLocation(), Effect.STEP_SOUND, next.getType());
                next.setType(Material.AIR, false);
                m.mined(player.getUniqueId(), player.getName());
            }
        }
        Random random = ThreadLocalRandom.current();
        Location at = block.getLocation().add(0.5, 0.5, 0.5);
        if (!plugin.drops().replaces(m.type.id)) {
            for (Loot.Entry e : (kind == Cell.Kind.CORE ? m.type.coreLoot : m.type.shellLoot).roll(random)) {
                reward(m, e, player, at, random);
            }
        }
        for (Drops.Drop d : plugin.drops().roll(m.type.id, kind == Cell.Kind.CORE, random)) {
            ItemStack item = d.item();
            String name = Drops.name(item);
            int amount = item.getAmount();
            give(player, item, at);
            if (d.announce) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    plugin.messages().send(p, "drops.found", "player", player.getName(), "item", name, "amount", String.valueOf(amount), "type", m.type.name);
                }
            }
        }
        return true;
    }

    private void give(Player player, ItemStack item, Location at) {
        if (!config().getBoolean("loot.to-inventory", true)) {
            at.getWorld().dropItemNaturally(at, item);
            return;
        }
        for (ItemStack rest : player.getInventory().addItem(item).values()) {
            at.getWorld().dropItem(player.getLocation(), rest);
        }
    }

    private void reward(Meteor m, Loot.Entry e, Player player, Location at, Random random) {
        ItemStack item = e.create(random);
        if (item != null) {
            give(player, item, at);
        } else if (!e.item.isEmpty()) {
            plugin.getLogger().warning("Loot of " + m.type.id + ": the item " + e.item + " does not exist");
        }
        String money = "";
        if (e.moneyMax > 0) {
            Economy economy = plugin.economy().resolve(e.currency);
            double amount = e.moneyMin + random.nextDouble() * (e.moneyMax - e.moneyMin);
            amount = economy != null && economy.whole() ? Math.rint(amount) : Math.round(amount * 100) / 100D;
            if (economy != null && economy.deposit(player, amount)) {
                money = plugin.purchases().money(economy, amount);
            } else {
                plugin.getLogger().warning("Loot of " + m.type.id + ": could not pay " + amount + " to " + player.getName());
            }
        }
        if (!e.commands.isEmpty()) {
            plugin.sched().global(() -> {
                for (String command : e.commands) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", player.getName())
                            .replace("{world}", at.getWorld().getName()).replace("{x}", String.valueOf(at.getBlockX()))
                            .replace("{y}", String.valueOf(at.getBlockY())).replace("{z}", String.valueOf(at.getBlockZ())));
                }
            });
        }
        if (!e.message.isEmpty()) {
            String prefix = plugin.messages().raw("prefix", "");
            for (Player p : e.broadcast ? Bukkit.getOnlinePlayers() : java.util.Collections.singleton(player)) {
                p.sendMessage(Messages.format(p, prefix + e.message, "player", player.getName(), "money", money, "type", m.type.name));
            }
        } else if (!money.isEmpty()) {
            plugin.messages().send(player, "mine.money", "money", money);
        }
    }

    // ---- the end -----------------------------------------------------------

    private void finish(Meteor m) {
        if (!m.move(Meteor.State.LANDED, Meteor.State.RESTORING)) {
            return;
        }
        plugin.hologram().clear();
        plugin.craters().restoreSlowly(m.journal, m.site, () -> {
            m.end();
            plugin.sched().global(() -> {
                String[] best = m.best();
                broadcast(m, best == null ? "announce.over" : "announce.over-best",
                        "player", best == null ? "" : best[0], "count", best == null ? "" : best[1]);
                over(m);
            });
        });
    }

    private void over(Meteor m) {
        plugin.sched().global(() -> {
            if (current == m) {
                current = null;
                quietUntil = System.currentTimeMillis() + Math.max(0, config().getInt("queue.pause-seconds", 60)) * 1000L;
            }
            plugin.guide().end();
            plugin.hologram().clear();
            release(m.site);
        });
    }

    private void release(Site s) {
        if (s != null) {
            for (int[] c : s.held) {
                plugin.chunks().release(s.world, c[0], c[1]);
            }
        }
    }

    /**
     * Stop the current event, global thread. A meteorite in the air is called off and its
     * order is refunded; one on the ground is cleared away.
     */
    public boolean stop() {
        Meteor m = current;
        if (m == null) {
            return false;
        }
        if (m.state() == Meteor.State.LANDED) {
            finish(m);
            return true;
        }
        if (m.state() == Meteor.State.RESTORING) {
            return true;
        }
        Meteor.State was = m.end();
        if (was == Meteor.State.LANDED) { // it landed between the two lines
            plugin.sched().regionLater(m.site.at(0), () -> plugin.craters().restoreAll(m.journal, m.site), 1L);
        } else {
            discard(m);
            putBack(m);
            if (m.order != null) {
                plugin.queue().cancel(m.order);
            }
        }
        over(m);
        return true;
    }

    /** Server stop or plugin reload. Folia lets no plugin touch blocks now; there the next start repairs the crater. */
    public void disable() {
        Meteor m = current;
        if (m == null) {
            return;
        }
        Meteor.State was = m.end();
        if (was == Meteor.State.LANDED && m.order != null && m.best() == null) {
            plugin.queue().giveBack(m.order); // nobody had time to touch it
        }
        plugin.guide().end();
        if (plugin.sched().isFolia() || m.journal == null) {
            current = null;
            return;
        }
        plugin.hologram().clear();
        plugin.craters().restoreAll(m.journal, m.site);
        current = null;
    }

    // ---- texts -------------------------------------------------------------

    public String[] values(Meteor m) {
        Site s = m.site;
        boolean landed = m.state() == Meteor.State.LANDED;
        return new String[] {
                "type", m.type.name,
                "rarity", plugin.messages().raw("rarity." + m.type.rarity.key(), m.type.rarity.key()),
                "world", s == null ? "-" : config().getString("world-names." + s.world.getName(), s.world.getName()),
                "x", s == null ? "-" : String.valueOf(s.x),
                "y", s == null ? "-" : String.valueOf(s.y),
                "z", s == null ? "-" : String.valueOf(s.z),
                "time", time(m.secondsLeft),
                "blocks", String.valueOf(landed ? m.blocks.size() : 0),
                "total", String.valueOf(m.total),
                "buyer", m.order == null ? "" : m.order.name};
    }

    public String time(long seconds) {
        long s = Math.max(0, seconds);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private void broadcast(Meteor m, String path, String... extra) {
        String[] base = values(m);
        String[] all = java.util.Arrays.copyOf(base, base.length + extra.length);
        System.arraycopy(extra, 0, all, base.length, extra.length);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.messages().send(p, path, all);
        }
    }

    private void title(Meteor m, String path) {
        if (!config().getBoolean("announce.title", true)) {
            return;
        }
        List<String> lines = plugin.messages().rawList(path);
        if (lines.isEmpty()) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendTitle(Messages.format(p, lines.get(0), values(m)), lines.size() < 2 ? "" : Messages.format(p, lines.get(1), values(m)), 10, 60, 20);
        }
    }

    private void soundAll(String path) {
        String key = config().getString(path, "");
        if (!key.isEmpty()) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(p, () -> p.playSound(p.getLocation(), key, 0.8f, 1f));
            }
        }
    }
}
