package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.select.Selections;
import me.tearsmilk.startyfy.util.ChunkLoader;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** World editing: selections, patterns, clipboard, brushes, undo that survives a restart. */
public final class AxeModule extends Module implements Listener {

    static final String PERMISSION = "startyfy.axe";
    private static final String LIMIT = "startyfy.axe.limit.";

    private final ServerBlocks blocks = new ServerBlocks();
    private final Tiles tiles;
    private final Budget budget = new Budget();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> bars = new ConcurrentHashMap<>();
    private Selections selections;
    private UndoStore store;
    private volatile Set<String> guarded = Collections.emptySet();
    volatile String wand = "WOODEN_AXE glow";
    volatile long limit;
    volatile long mostEver;
    volatile int brushSize;
    volatile int range;
    private Brushes brushes;

    public AxeModule(StartyFyPlugin plugin) {
        super(plugin, "axe", "WorldEdit", "FastAsyncWorldEdit");
        tiles = new Tiles(plugin.getLogger());
    }

    @Override
    protected void reload(Problems problems) {
        limit = Math.max(1, conf().getLong("limit"));
        mostEver = Math.min(200_000_000L, Math.max(1000, conf().getLong("most")));
        budget.nanos = (long) (Math.max(1, Math.min(45, conf().getDouble("ms-per-tick"))) * 1_000_000);
        brushSize = Math.max(1, Math.min(50, conf().getInt("brush.max-size")));
        range = Math.max(5, Math.min(250, conf().getInt("brush.range")));
        wand = conf().getString("wand");
        Set<String> g = new HashSet<>();
        for (String s : conf().getStringList("admin-blocks")) {
            g.add("minecraft:" + s.toLowerCase(java.util.Locale.ROOT).replace("minecraft:", ""));
        }
        guarded = g;
        if (store != null) {
            store.keep = Math.max(1, conf().getInt("undo.keep"));
        }
    }

    @Override
    protected void enable() {
        store = new UndoStore(new File(plugin.getDataFolder(), "data/undo"));
        store.keep = Math.max(1, conf().getInt("undo.keep"));
        store.clean(System.currentTimeMillis() - Math.max(1, conf().getInt("undo.days")) * 86_400_000L);
        identity("axe", this::moveOwner);
        selections = Selections.hold(plugin, this);
        brushes = new Brushes(this, plugin);
        listen(this);
        listen(brushes);
        every(1, budget::tick);
        every(10, this::showProgress);
        every(20L * 60, () -> sessions.values().removeIf(s -> s.left > 0 && System.currentTimeMillis() - s.left > 600_000 && !s.busy() && forget(s.id)));
        new AxeCommands(this, plugin).register();
        for (Player p : Bukkit.getOnlinePlayers()) {
            session(p).left = 0;
        }
    }

    /** Undo, brushes and the copied piece go to the new UUID. */
    private void moveOwner(UUID from, UUID to) throws IOException {
        store.move(from, to);
        Session s = sessions.get(from);
        if (s != null && !from.equals(to)) {
            sessions.put(to, s.of(to));
            if (!s.busy()) {
                sessions.remove(from, s);
            }
        }
    }

    private boolean forget(UUID id) {
        store.forget(id);
        return true;
    }

    @Override
    protected void disable() {
        for (Session s : sessions.values()) {
            Edit e = s.running;
            s.cancel();
            if (e != null && !plugin.isEnabled()) { // the server stops: nobody comes back to finish it
                plugin.getLogger().info("The axe was stopped in the middle of " + e.name + ": " + e.changed.get() + " blocks changed, //undo takes them back");
                e.close(f -> { });
            }
        }
        sessions.clear();
        bars.values().forEach(BossBar::removeAll);
        bars.clear();
        if (selections != null) {
            selections.drop(this);
        }
    }

    ServerBlocks blocks() {
        return blocks;
    }

    Tiles tiles() {
        return tiles;
    }

    Budget budget() {
        return budget;
    }

    ChunkLoader chunks() {
        return ChunkLoader.of(plugin, plugin.sched());
    }

    Selections selections() {
        return selections;
    }

    UndoStore store() {
        return store;
    }

    boolean guarded(me.tearsmilk.startyfy.axe.State s) {
        return guarded.contains(s.type);
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases).perm(PERMISSION);
    }

    Session session(Player p) {
        return sessions.computeIfAbsent(p.getUniqueId(), Session::new);
    }

    Session sessionOf(UUID id) {
        return sessions.get(id);
    }

    /** How many blocks one action of this player may change. */
    long limit(Player p) {
        if (p.hasPermission(LIMIT + "unlimited")) {
            return mostEver;
        }
        long best = -1;
        for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
            if (i.getValue() && i.getPermission().startsWith(LIMIT)) {
                try {
                    best = Math.max(best, Long.parseLong(i.getPermission().substring(LIMIT.length())));
                } catch (NumberFormatException ignored) {
                    // not a number
                }
            }
        }
        return Math.min(mostEver, best < 0 ? limit : best);
    }

    // ---------------------------------------------------------------- running

    /** One or more works with their results between them. */
    interface Steps {
        /** @param edit run your works with it, one after another, then call end */
        void go(Edit edit, Runnable end);
    }

    /** Puts an action into the player's queue. On his thread. */
    void act(Player p, String name, Steps steps) {
        World world = p.getWorld();
        Session s = session(p);
        Edit edit = edit(p, name, world, store.fresh(p.getUniqueId(), "undo"), limit(p));
        boolean taken = s.add(done -> {
            s.running = edit;
            AtomicBoolean ended = new AtomicBoolean();
            Runnable end = () -> {
                if (ended.compareAndSet(false, true)) {
                    edit.close(file -> {
                        if (file != null) {
                            store.done(s.id, file);
                        }
                        finished(p, edit, "axe.done");
                        done.run();
                    });
                }
            };
            try {
                steps.go(edit, end);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("The axe: " + edit.name, e);
                edit.failed = true;
                edit.stop = true;
                end.run();
            }
        });
        if (!taken) {
            plugin.messages().send(p, "axe.busy");
        }
    }

    private Edit edit(Player p, String name, World world, File file, long limit) {
        Predicate<Location> allowed = p.hasPermission("startyfy.axe.anywhere") ? null : at -> plugin.lands().mayBuild(p, at);
        return new Edit(this, plugin, name, world, file, allowed, limit, p.hasPermission("startyfy.axe.admin-blocks"));
    }

    /** Takes back the last action of `whose`, or repeats the last one taken back. */
    void back(Player p, UUID whose, boolean redo) {
        Session s = session(p);
        boolean taken = s.add(done -> plugin.io(() -> {
            File file = store.top(whose, redo);
            if (file == null) {
                plugin.messages().send(p, redo ? "axe.no-redo" : "axe.no-undo");
                done.run();
                return;
            }
            Work work;
            UndoLog.Head head;
            try (UndoLog.Reader r = new UndoLog.Reader(file)) {
                head = r.head;
                work = Work.back(UndoLog.reversed(r));
            } catch (IOException | RuntimeException e) {
                plugin.trouble("Undo file " + file, e);
                store.used(whose, file, redo, null);
                plugin.messages().send(p, "command.error");
                done.run();
                return;
            }
            World world = Bukkit.getWorld(head.world) != null ? Bukkit.getWorld(head.world) : Bukkit.getWorld(head.worldName);
            if (world == null) {
                plugin.messages().send(p, "axe.no-world", "world", head.worldName);
                done.run();
                return;
            }
            Edit edit = edit(p, head.name, world, store.fresh(whose, redo ? "undo" : "part"), Long.MAX_VALUE);
            s.running = edit;
            edit.run(work, () -> edit.close(opposite -> {
                if (edit.stop) {
                    store.half(whose, redo, opposite);
                } else {
                    store.used(whose, file, redo, opposite);
                }
                finished(p, edit, redo ? "axe.redone" : "axe.undone");
                done.run();
            }));
        }));
        if (!taken) {
            plugin.messages().send(p, "axe.busy");
        }
    }

    private void finished(Player p, Edit e, String key) {
        BossBar bar = bars.remove(p.getUniqueId());
        if (bar != null) {
            bar.removeAll();
        }
        if (!p.isOnline()) {
            return;
        }
        Messages m = plugin.messages();
        double seconds = (System.currentTimeMillis() - e.started) / 1000.0;
        String[] values = {"count", m.number(e.changed.get()), "time", String.format(java.util.Locale.ROOT, "%.1f", seconds), "name", Messages.literal(e.name)};
        if (!e.quiet) {
            m.send(p, key, values);
        } else if (e.changed.get() > 0) {
            Compat.actionBar(p, m.get(key, values));
        }
        if (e.refused.get() > 0) {
            m.send(p, "axe.refused", "count", m.number(e.refused.get()));
        }
        if (e.overLimit) {
            m.send(p, "axe.over-limit", "limit", m.number(limit(p)));
        } else if (e.failed) {
            m.send(p, "axe.failed");
        } else if (e.stop) {
            m.send(p, "axe.stopped");
        }
    }

    /** A bar for whatever takes longer than a second. */
    private void showProgress() {
        for (Session s : sessions.values()) {
            Edit e = s.running;
            Player p = e == null ? null : Bukkit.getPlayer(s.id);
            if (p == null || System.currentTimeMillis() - e.started < 1000) {
                continue;
            }
            double part = Math.max(0, Math.min(1, e.done.get() / (double) e.total));
            BossBar bar = bars.computeIfAbsent(s.id, id -> {
                BossBar b = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SEGMENTED_10);
                b.addPlayer(p);
                return b;
            });
            bar.setTitle(plugin.messages().get("axe.progress", "percent", String.valueOf((int) (part * 100)), "count", plugin.messages().number(e.changed.get()),
                    "name", Messages.literal(e.name)));
            bar.setProgress(part);
            if (s.running != e) { // it ended while the bar was being drawn
                bars.remove(s.id);
                bar.removeAll();
            }
        }
    }

    // ---------------------------------------------------------------- events

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(ItemSpawnEvent event) {
        if (Edit.QUIET.get()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Session s = sessions.get(event.getPlayer().getUniqueId());
        if (s != null) {
            s.left = 0;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Session s = sessions.get(event.getPlayer().getUniqueId());
        if (s != null) {
            s.left = System.currentTimeMillis();
        }
        BossBar bar = bars.remove(event.getPlayer().getUniqueId());
        if (bar != null) {
            bar.removeAll();
        }
    }

    // ---------------------------------------------------------------- reading what players type

    Pattern pattern(Player p, String text) throws Pattern.Wrong {
        Pattern.Extra extra = new Pattern.Extra();
        extra.clip = session(p).clip;
        extra.group = blocks::group;
        Material hand = p.getInventory().getItemInMainHand().getType();
        extra.hand = hand.isBlock() ? blocks.of(hand.createBlockData()) : null;
        return Pattern.parse(text, blocks, extra);
    }

    /** The first block that is no air in the line of sight, or null. Only what the region of the player owns. */
    static Location target(StartyFyPlugin plugin, Player p, int range) {
        Location eye = p.getEyeLocation();
        org.bukkit.util.Vector step = eye.getDirection().normalize().multiply(.1);
        World w = p.getWorld();
        int lx = Integer.MIN_VALUE;
        int ly = 0;
        int lz = 0;
        for (int i = 0; i < range * 10; i++) {
            eye.add(step);
            int x = eye.getBlockX();
            int y = eye.getBlockY();
            int z = eye.getBlockZ();
            if (x == lx && y == ly && z == lz) {
                continue;
            }
            lx = x;
            ly = y;
            lz = z;
            if (y < ServerBlocks.minY(w) || y >= w.getMaxHeight()) {
                continue;
            }
            if (!plugin.sched().owns(eye) || !w.isChunkLoaded(x >> 4, z >> 4)) {
                return null;
            }
            org.bukkit.block.Block b = w.getBlockAt(x, y, z);
            if (!b.getType().isAir() && !b.isPassable()) {
                return b.getLocation();
            }
        }
        return null;
    }

    static final List<String> WAYS = Arrays.asList("north", "south", "east", "west", "up", "down");

    /** {dx, dy, dz} of a word; "me" or null = where the player looks. Null when the word means nothing. */
    static int[] way(Player p, String word) {
        String w = word == null ? "me" : word.toLowerCase(java.util.Locale.ROOT);
        if (w.equals("me") || w.equals("back") || w.equals("left") || w.equals("right") || w.equals("назад") || w.equals("влево") || w.equals("вправо")) {
            org.bukkit.util.Vector d = p.getLocation().getDirection();
            int[] look = Math.abs(d.getY()) > .8 && w.equals("me") ? new int[] {0, d.getY() > 0 ? 1 : -1, 0}
                    : Math.abs(d.getX()) > Math.abs(d.getZ()) ? new int[] {d.getX() > 0 ? 1 : -1, 0, 0} : new int[] {0, 0, d.getZ() > 0 ? 1 : -1};
            switch (w) {
                case "back": case "назад": return new int[] {-look[0], 0, -look[2]};
                case "right": case "вправо": return new int[] {-look[2], 0, look[0]};
                case "left": case "влево": return new int[] {look[2], 0, -look[0]};
                default: return look;
            }
        }
        switch (w) {
            case "north": case "n": case "север": return new int[] {0, 0, -1};
            case "south": case "s": case "юг": return new int[] {0, 0, 1};
            case "east": case "e": case "восток": return new int[] {1, 0, 0};
            case "west": case "w": case "запад": return new int[] {-1, 0, 0};
            case "up": case "u": case "вверх": return new int[] {0, 1, 0};
            case "down": case "d": case "вниз": return new int[] {0, -1, 0};
            default: return null;
        }
    }
}
