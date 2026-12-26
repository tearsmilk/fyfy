package me.tearsmilk.bossfy.arena;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.fight.Fight;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Blocks that abilities change for a time. The original goes to temp-blocks.log and is synced to disk
 * before the world is touched. Restored blocks stay in the log for a while: the chunk may not be saved
 * yet, and after a crash the old copy of it would show the changed block again.
 */
public final class TempBlocks implements Listener {

    private static final long KEEP = 20 * 60_000L;

    private static final class Cell {
        final UUID world;
        final int x;
        final int y;
        final int z;
        final String original;
        volatile String placed;
        volatile long until;
        volatile long restoredAt;

        Cell(UUID world, int x, int y, int z, String original, String placed) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.original = original;
            this.placed = placed;
        }

        String key() {
            return key(world, x, y, z);
        }

        static String key(UUID world, int x, int y, int z) {
            return world + "\t" + x + "\t" + y + "\t" + z;
        }

        String added() {
            return "+\t" + key() + "\t" + original + "\t" + placed + "\n";
        }

        String removed() {
            return "-\t" + key() + "\n";
        }
    }

    private final BossFyPlugin plugin;
    private final File file;
    /** Fight id to its changed blocks. The inner maps belong to the thread of the arena but are read by the writer. */
    private final Map<String, Map<String, Cell>> live = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Cell> recent = new ConcurrentLinkedQueue<>();
    /** From the log of the last run, waiting for their world. */
    private final Map<UUID, List<Cell>> old = new ConcurrentHashMap<>();
    private final AtomicInteger restoring = new AtomicInteger();
    /** The last line of the file may be cut: the next one must not be glued to it. */
    private volatile boolean torn = true;

    public TempBlocks(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "temp-blocks.log");
    }

    // ---------------------------------------------------------------- during a fight

    /** On the thread of the arena. @param until tick of the fight */
    public void place(Fight fight, Map<Location, BlockData> blocks, long until) {
        Map<String, Cell> mine = live.computeIfAbsent(fight.id, k -> new ConcurrentHashMap<>());
        StringBuilder log = new StringBuilder();
        Map<Cell, BlockData> todo = new LinkedHashMap<>();
        blocks.forEach((at, data) -> {
            Block b = at.getBlock();
            String key = Cell.key(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
            Cell c = mine.get(key);
            if (c == null) {
                if (b.getState() instanceof TileState) {
                    return; // a chest or a sign would lose what is in it
                }
                c = new Cell(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ(), b.getBlockData().getAsString(), data.getAsString());
                mine.put(key, c);
            }
            c.placed = data.getAsString();
            c.until = until;
            log.append(c.added());
            todo.put(c, data);
        });
        if (todo.isEmpty()) {
            return;
        }
        plugin.io(() -> {
            if (!append(log.toString())) { // not written down: the world stays as it is
                todo.keySet().forEach(c -> mine.remove(c.key(), c));
                return;
            }
            plugin.sched().regionLater(fight.arena.center(), () -> {
                List<LivingEntity> bodies = plugin.footing().bodies(fight.arena.world(), area(todo.keySet()));
                todo.forEach((c, data) -> {
                    if (mine.get(c.key()) == c && c.placed.equals(data.getAsString()) // still wanted
                            && !(data.getMaterial().isSolid() && inside(bodies, c))) { // somebody has walked in since the ability looked
                        block(c).setBlockData(data, false);
                    }
                });
            }, 1L);
        });
    }

    private static BoundingBox area(Collection<Cell> cells) {
        BoundingBox all = null;
        for (Cell c : cells) {
            BoundingBox b = new BoundingBox(c.x, c.y, c.z, c.x + 1, c.y + 1, c.z + 1);
            all = all == null ? b : all.union(b);
        }
        return all;
    }

    private static boolean inside(List<LivingEntity> bodies, Cell c) {
        BoundingBox b = new BoundingBox(c.x, c.y, c.z, c.x + 1, c.y + 1, c.z + 1).expand(-0.02);
        for (LivingEntity e : bodies) {
            if (e.getBoundingBox().overlaps(b)) {
                return true;
            }
        }
        return false;
    }

    private static Block block(Cell c) {
        return Bukkit.getWorld(c.world).getBlockAt(c.x, c.y, c.z);
    }

    /** On the thread of the arena: put back what has had its time. */
    public void expire(String fight, long tick) {
        Map<String, Cell> mine = live.get(fight);
        if (mine != null && !mine.isEmpty()) {
            List<Cell> done = new ArrayList<>();
            mine.values().forEach(c -> {
                if (c.until <= tick) {
                    done.add(c);
                }
            });
            back(mine, done);
        }
    }

    public void restore(String fight, Collection<Location> blocks) {
        Map<String, Cell> mine = live.get(fight);
        if (mine != null) {
            List<Cell> done = new ArrayList<>();
            for (Location l : blocks) {
                Cell c = mine.get(Cell.key(l.getWorld().getUID(), l.getBlockX(), l.getBlockY(), l.getBlockZ()));
                if (c != null) {
                    done.add(c);
                }
            }
            back(mine, done);
        }
    }

    public void restoreAll(String fight) {
        Map<String, Cell> mine = live.get(fight);
        if (mine != null) {
            back(mine, new ArrayList<>(mine.values()));
            live.remove(fight);
        }
    }

    private void back(Map<String, Cell> mine, List<Cell> cells) {
        if (cells.isEmpty()) {
            return;
        }
        cells.sort((a, b) -> Integer.compare(a.y, b.y));
        StringBuilder log = new StringBuilder();
        for (Cell c : cells) {
            put(c);
            mine.remove(c.key(), c);
            c.restoredAt = System.currentTimeMillis();
            recent.add(c);
            log.append(c.removed());
        }
        plugin.io(() -> append(log.toString()));
        if (plugin.isEnabled()) { // a floor that comes back closes around the feet of who stands in the hole
            plugin.footing().free(Bukkit.getWorld(cells.get(0).world), area(cells), false);
        }
    }

    private void put(Cell c) {
        try {
            block(c).setBlockData(Bukkit.createBlockData(c.original), false);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().severe("A block at " + c.x + " " + c.y + " " + c.z + " could not be put back: this server does not know " + c.original);
        }
    }

    // ---------------------------------------------------------------- the file, on the writer thread

    private boolean append(String text) {
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(((torn ? "\n" : "") + text).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
            torn = false;
            return true;
        } catch (IOException e) {
            torn = true;
            plugin.getLogger().severe("temp-blocks.log cannot be written, abilities do not change blocks: " + e.getMessage());
            return false;
        }
    }

    /** Every few minutes: forget what was restored long ago. */
    public void compact() {
        plugin.io(this::rewrite);
    }

    private void rewrite() {
        if (!file.exists() || restoring.get() > 0) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean changed = recent.removeIf(c -> now - c.restoredAt > KEEP);
        StringBuilder text = new StringBuilder();
        recent.forEach(c -> text.append(c.added()).append(c.removed()));
        live.values().forEach(m -> m.values().forEach(c -> text.append(c.added())));
        old.values().forEach(l -> l.forEach(c -> text.append(c.added())));
        try {
            if (text.length() == 0) {
                Files.deleteIfExists(file.toPath());
            } else if (changed) {
                SafeFile.write(file, text.toString());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("temp-blocks.log: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- after a crash

    /** Read the log of the last run and put back what it left. */
    public void start() {
        if (!file.exists()) {
            return;
        }
        Map<String, Cell> cells = new LinkedHashMap<>();
        try {
            for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n")) {
                String[] p = line.split("\t");
                try {
                    if (p.length == 7 && p[0].equals("+")) {
                        Cell c = new Cell(UUID.fromString(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), p[5], p[6]);
                        Cell was = cells.get(c.key());
                        if (was != null && was.restoredAt == 0) {
                            was.placed = c.placed;
                        } else {
                            cells.put(c.key(), c);
                        }
                    } else if (p.length == 5 && p[0].equals("-")) {
                        Cell c = cells.get(Cell.key(UUID.fromString(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4])));
                        if (c != null) {
                            c.restoredAt = 1;
                        }
                    }
                } catch (IllegalArgumentException ignored) {
                    // the last line, cut by the crash: its blocks were not touched yet
                }
            }
        } catch (IOException e) {
            plugin.getLogger().severe("temp-blocks.log cannot be read, changed blocks were not put back: " + e.getMessage());
            return;
        }
        cells.values().forEach(c -> old.computeIfAbsent(c.world, k -> new ArrayList<>()).add(c));
        Bukkit.getWorlds().forEach(this::recover);
    }

    @EventHandler
    public void onWorld(WorldLoadEvent event) {
        World w = event.getWorld();
        recent.removeIf(c -> c.world.equals(w.getUID()) && old.computeIfAbsent(c.world, k -> new ArrayList<>()).add(c)); // it may have been unloaded without saving
        recover(w);
    }

    private void recover(World world) {
        List<Cell> cells = old.remove(world.getUID());
        if (cells == null) {
            return;
        }
        Map<Long, List<Cell>> chunks = new HashMap<>();
        cells.forEach(c -> chunks.computeIfAbsent((long) (c.x >> 4) << 32 | (c.z >> 4) & 0xFFFFFFFFL, k -> new ArrayList<>()).add(c));
        restoring.addAndGet(chunks.size());
        AtomicInteger count = new AtomicInteger();
        chunks.forEach((key, list) -> {
            int cx = (int) (key >> 32);
            int cz = key.intValue();
            plugin.chunks().load(world, cx, cz, false, ok -> {
                if (ok) {
                    StringBuilder log = new StringBuilder();
                    for (Cell c : list) {
                        Material now = block(c).getType();
                        Material was = type(c.original);
                        // An unfinished change is undone; a finished one only if the chunk went back in time.
                        if (c.restoredAt == 0 ? !block(c).getBlockData().getAsString().equals(c.original) : now == type(c.placed) && now != was) {
                            put(c);
                            count.incrementAndGet();
                        }
                        if (c.restoredAt == 0) {
                            log.append(c.removed());
                        }
                        c.restoredAt = System.currentTimeMillis();
                        recent.add(c);
                    }
                    if (log.length() > 0) { // else the next start would undo what is built here from now on
                        plugin.io(() -> append(log.toString()));
                    }
                    plugin.footing().free(world, area(list), false);
                    plugin.chunks().release(world, cx, cz);
                }
                if (restoring.decrementAndGet() == 0 && count.get() > 0) {
                    plugin.getLogger().info("Put back " + count.get() + " blocks that were changed when the server went down.");
                }
            });
        });
    }

    private static Material type(String data) {
        int end = data.indexOf('[');
        return Material.matchMaterial(end < 0 ? data : data.substring(0, end));
    }

    /** False while blocks of the last run are being put back; no fight begins then. */
    public boolean ready() {
        return restoring.get() == 0;
    }

    /** How many blocks are changed now. */
    public int count() {
        int n = 0;
        for (Map<String, Cell> m : live.values()) {
            n += m.size();
        }
        return n;
    }
}
