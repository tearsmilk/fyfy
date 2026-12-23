package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Puts craters into the world and takes them out again.
 * <p>
 * Every chunk with a crater carries the crater's id in its own persistent data. The
 * server saves that mark together with the blocks, so after a crash it tells exactly
 * whether the saved chunk still has the crater (put the originals back) or not (leave
 * it alone: somebody may have dug there since). Blocks that this server version does not
 * know stay listed in the mark, and the file is kept, until a version comes that knows them. A journal file is written before the
 * first block changes and deleted only after a later start has seen all its chunks
 * come clean from the disk.
 */
public final class CraterStore implements Listener {

    /** Blocks that one tick reads or puts back. */
    static final int PER_TICK = 3000;

    private final MeteorFyPlugin plugin;
    private final File folder;
    private final NamespacedKey mark;
    private final long serverStart = ManagementFactory.getRuntimeMXBean().getStartTime();
    private final Map<String, Journal> journals = new ConcurrentHashMap<>();
    /** Chunks of a journal that are known to be clean on the disk. */
    private final Map<String, Set<Long>> verified = new ConcurrentHashMap<>();

    public CraterStore(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "craters");
        this.mark = new NamespacedKey(plugin, "crater");
    }

    /** Read what the last run left behind and start repairing it. */
    public void start() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        for (File f : files == null ? new File[0] : files) {
            try {
                Journal j = Journal.read(f);
                journals.put(j.id, j);
            } catch (IOException e) {
                plugin.getLogger().severe("craters/" + f.getName() + " cannot be read, its terrain is not restored: " + e.getMessage());
            }
        }
        journals.values().forEach(this::repair);
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        for (Journal j : journals.values()) {
            if (j.world.equals(event.getWorld().getName())) {
                repair(j);
            }
        }
    }

    private void repair(Journal j) {
        World world = Bukkit.getWorld(j.world);
        if (world == null || active(j)) {
            return;
        }
        if (!world.getUID().equals(j.worldId)) {
            plugin.getLogger().info("Crater " + j.id + ": the world " + j.world + " was replaced by another one, nothing to restore");
            forget(j);
            return;
        }
        for (long key : j.chunks.keySet()) {
            int cx = Journal.chunkX(key);
            int cz = Journal.chunkZ(key);
            plugin.chunks().load(world, cx, cz, false, ok -> {
                if (ok) {
                    reconcile(j, world.getChunkAt(cx, cz));
                    plugin.chunks().release(world, cx, cz);
                } // otherwise the chunk was never saved: checked again when somebody comes there
            });
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        if (journals.isEmpty()) {
            return;
        }
        Chunk chunk = event.getChunk();
        long key = Journal.chunk(chunk.getX(), chunk.getZ());
        for (Journal j : journals.values()) {
            if (j.chunks.containsKey(key) && j.world.equals(chunk.getWorld().getName()) && !active(j)) {
                Location at = new Location(chunk.getWorld(), (chunk.getX() << 4) + 8, 64, (chunk.getZ() << 4) + 8);
                plugin.sched().regionLater(at, () -> {
                    if (chunk.getWorld().isChunkLoaded(chunk.getX(), chunk.getZ())) {
                        reconcile(j, chunk.getWorld().getChunkAt(chunk.getX(), chunk.getZ()));
                    }
                }, 1L);
            }
        }
    }

    private boolean active(Journal j) {
        Meteor m = plugin.meteors().current();
        return m != null && m.journal == j;
    }

    private void reconcile(Journal j, Chunk chunk) {
        if (!journals.containsKey(j.id) || active(j)) {
            return;
        }
        if (restore(j, chunk)) {
            plugin.getLogger().info("Terrain of crater " + j.id + " restored in chunk " + chunk.getX() + " " + chunk.getZ());
            touched(j);
        } else if (j.restoredAt < serverStart && !marked(j, chunk)) {
            // Repaired in an earlier run, so this clean chunk did come from the disk. One repaired in this
            // run may have been unloaded and loaded again without having reached the disk yet.
            verified(j, Journal.chunk(chunk.getX(), chunk.getZ()));
        }
    }

    private void verified(Journal j, long key) {
        Set<Long> done = verified.computeIfAbsent(j.id, k -> ConcurrentHashMap.newKeySet());
        done.add(key);
        if (done.containsAll(j.chunks.keySet())) {
            forget(j);
        }
    }

    private void forget(Journal j) {
        journals.remove(j.id);
        verified.remove(j.id);
        discard(j);
    }

    /** Delete the file of a crater that is not in the world. */
    public void discard(Journal j) {
        plugin.sched().async(() -> {
            File file = new File(folder, j.id + ".yml");
            if (file.exists() && !file.delete()) {
                plugin.getLogger().warning("Could not delete " + file);
            }
        });
    }

    private void touched(Journal j) {
        j.restoredAt = System.currentTimeMillis();
        plugin.sched().async(() -> {
            if (!journals.containsKey(j.id)) {
                return; // forgotten since
            }
            try {
                save(j);
            } catch (IOException e) {
                // The old file stays; at worst the marks are checked once more after a restart.
                plugin.getLogger().warning("Could not update crater " + j.id + ": " + e.getMessage());
            }
        });
    }

    /** Any thread. */
    public void save(Journal j) throws IOException {
        SafeFile.write(new File(folder, j.id + ".yml"), j.write());
    }

    /** Read the originals of some planned cells; cells that would change nothing are not added. */
    public void capture(World world, List<Cell> plan, List<Cell> cells) {
        for (Cell c : plan) {
            Block b = world.getBlockAt(c.x, c.y, c.z);
            if (c.kind == Cell.Kind.AIR && b.getType().isAir() || c.kind == Cell.Kind.CRATER && !b.getType().isSolid()) {
                continue;
            }
            c.original = b.getBlockData().getAsString();
            cells.add(c);
        }
    }

    /** The journal has been saved while the meteorite was falling: write it again if somebody changed a block since. */
    private void refresh(Journal j, World world, List<Cell> cells) throws IOException {
        Map<String, BlockData> cache = new HashMap<>();
        boolean changed = false;
        for (Cell c : cells) {
            BlockData now = world.getBlockAt(c.x, c.y, c.z).getBlockData();
            if (!now.equals(cache.computeIfAbsent(c.original, Bukkit::createBlockData))) {
                c.original = now.getAsString();
                changed = true;
            }
        }
        if (changed) {
            save(j);
        }
    }

    /** Place as many chunks as one tick can take; what is placed is taken off the list. The journal is on the disk. */
    public void place(Journal j, World world, ArrayDeque<Long> left) throws IOException {
        journals.put(j.id, j);
        int blocks = 0;
        while (!left.isEmpty() && blocks < PER_TICK) {
            long key = left.poll();
            List<Cell> cells = j.chunks.get(key);
            refresh(j, world, cells);
            world.getChunkAt(Journal.chunkX(key), Journal.chunkZ(key)).getPersistentDataContainer().set(mark, PersistentDataType.STRING, j.id);
            put(world, cells, false);
            blocks += cells.size();
        }
    }

    /** Blocks of a piece that has just landed. Their originals are in the journal since {@link #place}. */
    public void placeLate(World world, List<Cell> cells) {
        put(world, cells, true);
    }

    private static void put(World world, List<Cell> cells, boolean late) {
        Map<String, BlockData> cache = new HashMap<>();
        for (int i = cells.size() - 1; i >= 0; i--) { // plants before the ground under them
            Cell c = cells.get(i);
            if (c.late == late && !c.original.isEmpty()) {
                world.getBlockAt(c.x, c.y, c.z).setBlockData(cache.computeIfAbsent(c.placed, Bukkit::createBlockData), false);
            }
        }
    }

    /** The mark is "id", or "id 3 17 40": only these cells of the chunk are still to be put back. */
    private String[] mark(Journal j, Chunk chunk) {
        String value = chunk.getPersistentDataContainer().get(mark, PersistentDataType.STRING);
        String[] parts = value == null ? new String[0] : value.split(" ");
        return parts.length > 0 && parts[0].equals(j.id) ? parts : null;
    }

    private boolean marked(Journal j, Chunk chunk) {
        return mark(j, chunk) != null;
    }

    /** Put back one chunk if it still has this crater. @return whether anything was put back */
    private boolean restore(Journal j, Chunk chunk) {
        List<Cell> cells = j.chunks.get(Journal.chunk(chunk.getX(), chunk.getZ()));
        String[] parts = mark(j, chunk);
        if (cells == null || parts == null) {
            return false;
        }
        boolean rest = parts.length > 1;
        List<Cell> todo = cells;
        if (rest) {
            todo = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                todo.add(cells.get(Integer.parseInt(parts[i])));
            }
        }
        World world = chunk.getWorld();
        StringBuilder unknown = new StringBuilder();
        Set<String> names = new TreeSet<>();
        boolean changed = !rest;
        Map<String, BlockData> cache = new HashMap<>();
        for (Cell c : todo) {
            BlockData data = cache.computeIfAbsent(c.original, BlockNames::data);
            Block block = world.getBlockAt(c.x, c.y, c.z);
            if (data == null) {
                unknown.append(' ').append(cells.indexOf(c));
                names.add(c.original);
            } else if (!rest || block.getBlockData().equals(BlockNames.data(c.placed))) { // later: only where nobody has built since
                block.setBlockData(data, false); // no physics: exactly as it was
                changed = true;
            }
        }
        if (unknown.length() == 0) {
            chunk.getPersistentDataContainer().remove(mark);
            return true;
        }
        chunk.getPersistentDataContainer().set(mark, PersistentDataType.STRING, j.id + unknown);
        if (!rest) {
            plugin.getLogger().severe("Crater " + j.id + ": this server does not know the blocks " + names + " in chunk " + chunk.getX() + " "
                    + chunk.getZ() + ". Their places and craters/" + j.id + ".yml are kept for a version that does.");
        }
        return changed;
    }

    /** End of an event, at once. Chunks that are not loaded are repaired as soon as they load. */
    public void restoreAll(Journal j, Site s) {
        restore(j, s, new ArrayDeque<>(j.chunks.keySet()), Integer.MAX_VALUE);
    }

    /** The same over several ticks: a big crater has thousands of blocks. The last step runs the task. */
    public void restoreSlowly(Journal j, Site s, Runnable done) {
        ArrayDeque<Long> left = new ArrayDeque<>(j.chunks.keySet());
        plugin.sched().steps(s.at(0), () -> {
            restore(j, s, left, PER_TICK);
            if (left.isEmpty()) {
                done.run();
            }
            return !left.isEmpty();
        });
    }

    private void restore(Journal j, Site s, ArrayDeque<Long> left, int limit) {
        int blocks = 0;
        while (!left.isEmpty() && blocks < limit) {
            long key = left.poll();
            int cx = Journal.chunkX(key);
            int cz = Journal.chunkZ(key);
            if (s.world.isChunkLoaded(cx, cz)) {
                restore(j, s.world.getChunkAt(cx, cz));
                blocks += j.chunks.get(key).size();
            }
        }
        if (left.isEmpty()) {
            touched(j);
            lift(s, s.at(0), s.reach(), s.maxY() - s.y);
        }
    }

    static boolean living(Entity e) {
        return e instanceof LivingEntity && !(e instanceof org.bukkit.entity.ArmorStand)
                && !(e instanceof Player && ((Player) e).getGameMode() == GameMode.SPECTATOR);
    }

    /** Whether somebody stands inside of blocks. */
    static boolean stuck(Entity e) {
        return living(e)
                && !(e.getLocation().getBlock().isPassable() && ((LivingEntity) e).getEyeLocation().getBlock().isPassable());
    }

    /** Nobody may end up inside the blocks that have just come. */
    void lift(Site s, Location middle, double wide, double high) {
        for (Entity e : s.world.getNearbyEntities(middle, wide, high, wide)) {
            if (!stuck(e)) {
                continue;
            }
            Location at = e.getLocation();
            for (int y = at.getBlockY(); y <= s.maxY() + 1; y++) {
                Block feet = s.world.getBlockAt(at.getBlockX(), y, at.getBlockZ());
                if (feet.isPassable() && s.world.getBlockAt(at.getBlockX(), y + 1, at.getBlockZ()).isPassable()) {
                    Location to = at.clone();
                    to.setY(y);
                    Compat.teleport(e, to);
                    break;
                }
            }
        }
    }

    public int pending() {
        return journals.size();
    }
}
