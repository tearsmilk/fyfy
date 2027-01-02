package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Place;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.util.BlockNames;
import me.tearsmilk.eventyfy.util.Mark;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Makes mountains, repairs the land after a crash, protects the zone.
 * <p>
 * Every chunk with blocks of a mountain carries its id in the data of the chunk. The server saves this mark together
 * with the blocks, so after a crash it tells exactly whether the saved chunk has mountain in it (put the land back) or
 * not (leave it alone: somebody may have dug there since). The journal is on the disk before the first block changes and
 * is deleted only after a later start has seen all its chunks come clean from the disk.
 */
public final class Mountains implements Module, Listener {

    private final EventyFyPlugin plugin;
    private final File folder;
    private final Mark mark;
    private final long run = ManagementFactory.getRuntimeMXBean().getStartTime();
    private final Travellers travellers;
    private final ZoneProtection protection;
    private final List<Mountain> active = new CopyOnWriteArrayList<>();
    /** The one that has just gone: some may still be falling. */
    private volatile Mountain last;
    /** What earlier runs of the server left behind, not yet known to be clean. */
    private final Map<String, LandJournal> left = new ConcurrentHashMap<>();
    private final Map<String, Set<Long>> clean = new ConcurrentHashMap<>();
    /** Chunks to look at without hurry: {journal, chunk}. Global thread. */
    private final Deque<Object[]> review = new ArrayDeque<>();

    public Mountains(EventyFyPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "land");
        this.mark = new Mark(plugin, "mountain");
        this.travellers = new Travellers(plugin, this);
        this.protection = new ZoneProtection(plugin, this);
    }

    /** MeteorFy will put land back in this chunk: whatever stands there then would be mixed with it for ever. Region thread. */
    @SuppressWarnings("deprecation") // the other plugin may not be here any more, its mark may
    public boolean crater(Chunk chunk) {
        return chunk.getPersistentDataContainer().has(new NamespacedKey("meteorfy", "crater"), PersistentDataType.STRING);
    }

    Travellers travellers() {
        return travellers;
    }

    /** Mountains whose zone is guarded, the planned ones included. Any thread. */
    List<Mountain> active() {
        return active;
    }

    /** The mountain that guards this place, or null. Any thread. */
    public Mountain at(Location l) {
        for (Mountain m : active) {
            if (m.contains(l)) {
                return m;
            }
        }
        return null;
    }

    /** Nobody is hurt here by falling or by blocks right now. Any thread. */
    boolean moving(Location l) {
        for (Mountain m : active) {
            if (m.moving(l)) {
                return true;
            }
        }
        Mountain m = last;
        return m != null && m.moving(l);
    }

    // ---- start and end of the server -------------------------------------------------

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getPluginManager().registerEvents(travellers, plugin);
        plugin.getServer().getPluginManager().registerEvents(protection, plugin);
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".vol"));
        for (File f : files == null ? new File[0] : files) {
            try {
                LandJournal j = LandJournal.read(f);
                left.put(j.id, j);
            } catch (IOException e) {
                plugin.getLogger().severe("land/" + f.getName() + " cannot be read, the land under that event is not put back: " + e.getMessage());
            }
        }
        left.values().forEach(this::repair);
        plugin.sched().globalTimer(this::reviewNext, 5L);
    }

    @Override
    public void disable() {
        if (plugin.sched().isFolia()) {
            for (Mountain m : active) {
                plugin.getLogger().info("The land under event " + m.land.id + " comes back at the next start");
            }
            return;
        }
        for (Mountain m : active) {
            try {
                m.restoreNow();
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("Land under event " + m.land.id, e); // the marks stay, the next start does it
            }
        }
    }

    private World worldOf(LandJournal j) {
        World world = Bukkit.getWorld(j.world);
        if (world != null && !world.getUID().equals(j.worldId)) {
            plugin.getLogger().info("Event " + j.id + ": the world " + j.world + " was replaced by another one, nothing to put back");
            forget(j);
            return null;
        }
        return world;
    }

    private void repair(LandJournal j) {
        World world = worldOf(j);
        if (world == null) {
            return;
        }
        if (j.restoredIn == 0) {
            plugin.getLogger().info("The server stopped while event " + j.id + " stood in " + j.world + " at " + j.baseX + " " + j.baseY + " "
                    + j.baseZ + ": putting the land back");
            for (long key : j.chunks.keySet()) {
                look(j, world, key);
            }
        } else {
            plugin.sched().global(() -> j.chunks.keySet().forEach(key -> review.add(new Object[]{j, key})));
        }
    }

    private void reviewNext() {
        Object[] next = review.poll();
        if (next != null) {
            LandJournal j = (LandJournal) next[0];
            World world = left.containsKey(j.id) ? Bukkit.getWorld(j.world) : null;
            if (world != null) {
                look(j, world, (Long) next[1]);
            }
        }
    }

    private void look(LandJournal j, World world, long key) {
        int cx = LandJournal.chunkX(key);
        int cz = LandJournal.chunkZ(key);
        plugin.chunks().load(world, cx, cz, false, ok -> {
            if (ok) {
                try {
                    reconcile(j, world.getChunkAt(cx, cz));
                } finally {
                    plugin.chunks().release(world, cx, cz);
                }
            } // otherwise the chunk was never saved: looked at again when somebody comes there
        });
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        for (LandJournal j : left.values()) {
            if (j.world.equals(event.getWorld().getName())) {
                repair(j);
            }
        }
        if (!plugin.sched().isFolia()) {
            comeAgain(event.getWorld());
        }
    }

    /** A world unloaded without saving and loaded again shows the old state of the disk: a mountain that went in this run may be back. */
    private void comeAgain(World world) {
        String name = world.getName();
        plugin.io(() -> {
            File[] files = folder.listFiles((dir, file) -> file.endsWith(".vol"));
            for (File f : files == null ? new File[0] : files) {
                String id = f.getName().substring(0, f.getName().length() - 4);
                if (left.containsKey(id) || active.stream().anyMatch(m -> m.land.id.equals(id))) {
                    continue;
                }
                try {
                    LandJournal j = LandJournal.read(f);
                    if (j.world.equals(name) && j.restoredIn != 0) {
                        plugin.sched().global(() -> {
                            if (left.putIfAbsent(j.id, j) == null) {
                                repair(j);
                            }
                        });
                    }
                } catch (IOException e) {
                    plugin.getLogger().warning("land/" + f.getName() + ": " + e.getMessage());
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        for (Mountain m : active) {
            if (m.place.world.equals(event.getWorld())) {
                m.restoreNow();
                plugin.sched().global(() -> plugin.volcanoes().stop());
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        if (left.isEmpty()) {
            return;
        }
        Chunk chunk = event.getChunk();
        long key = LandJournal.chunk(chunk.getX(), chunk.getZ());
        World world = chunk.getWorld();
        for (LandJournal j : left.values()) {
            if (j.chunks.containsKey(key) && j.worldId.equals(world.getUID())) {
                plugin.sched().regionLater(new Location(world, (chunk.getX() << 4) + 8, 64, (chunk.getZ() << 4) + 8), () -> {
                    if (world.isChunkLoaded(chunk.getX(), chunk.getZ())) {
                        reconcile(j, world.getChunkAt(chunk.getX(), chunk.getZ()));
                    }
                }, 1L);
            }
        }
    }

    /** On the thread that owns the chunk. */
    private void reconcile(LandJournal j, Chunk chunk) {
        if (!left.containsKey(j.id)) {
            return;
        }
        if (marked(chunk, j.id)) {
            putBack(j, chunk);
            unmark(chunk, j.id);
            plugin.getLogger().info("Land under event " + j.id + " is back in chunk " + chunk.getX() + " " + chunk.getZ());
            if (j.restoredIn != run) {
                j.restoredIn = run;
                stamp(j);
            }
        } else if (j.restoredIn != run) {
            // Nobody has touched it in this run, so this clean chunk did come from the disk. One put back in this run may have
            // been unloaded and loaded again without having reached the disk.
            Set<Long> done = clean.computeIfAbsent(j.id, k -> ConcurrentHashMap.newKeySet());
            done.add(LandJournal.chunk(chunk.getX(), chunk.getZ()));
            if (done.containsAll(j.chunks.keySet())) {
                forget(j);
            }
        }
    }

    private void putBack(LandJournal j, Chunk chunk) {
        Map<String, BlockData> known = new HashMap<>();
        Set<String> unknown = new TreeSet<>();
        for (int i : j.chunks.get(LandJournal.chunk(chunk.getX(), chunk.getZ()))) {
            if (j.original[i] == LandJournal.SKIP) {
                continue;
            }
            String state = j.states.get(j.original[i]);
            BlockData data = known.computeIfAbsent(state, BlockNames::data);
            if (data == null) { // the world was moved to an older server: the nearest thing it knows
                unknown.add(state);
                data = known.computeIfAbsent(state.replaceAll("\\[.*", ""), BlockNames::data);
                data = data != null ? data : (j.y[i] > 0 ? Material.AIR : Material.STONE).createBlockData();
            }
            chunk.getWorld().getBlockAt(j.baseX + j.x[i], j.baseY + j.y[i], j.baseZ + j.z[i]).setBlockData(data, false);
        }
        if (!unknown.isEmpty()) {
            plugin.getLogger().severe("Event " + j.id + ": this server does not know the blocks " + unknown + ", something similar was put there");
        }
    }

    private void stamp(LandJournal j) {
        plugin.io(() -> {
            try {
                LandJournal.stamp(file(j.id), run);
            } catch (IOException e) {
                // at worst the chunks are looked at once more after the next start
                plugin.getLogger().warning("Could not update land/" + j.id + ".vol: " + e.getMessage());
            }
        });
    }

    private void forget(LandJournal j) {
        left.remove(j.id);
        clean.remove(j.id);
        delete(j.id);
    }

    private void delete(String id) {
        plugin.io(() -> {
            try {
                Files.deleteIfExists(file(id).toPath());
            } catch (IOException e) {
                plugin.getLogger().warning("Could not delete land/" + id + ".vol: " + e.getMessage());
            }
        });
    }

    private File file(String id) {
        return new File(folder, id + ".vol");
    }

    // ---- marks of chunks, on the thread that owns them ---------------------------------

    void mark(Chunk chunk, String id) {
        mark.set(chunk.getPersistentDataContainer(), PersistentDataType.STRING, id);
    }

    void unmark(Chunk chunk, String id) {
        if (marked(chunk, id)) {
            mark.remove(chunk.getPersistentDataContainer());
        }
    }

    private boolean marked(Chunk chunk, String id) {
        String have = mark.get(chunk.getPersistentDataContainer(), PersistentDataType.STRING);
        return have != null && (id == null || have.equals(id));
    }

    /** Whether the land at this place is still to be put back. Region thread. */
    boolean waits(Location at) {
        return at(at) == null && marked(at.getChunk(), null);
    }

    // ---- one mountain ----------------------------------------------------------------

    /** Any thread: land of an earlier volcano still waits for its repair within the square. */
    public boolean busy(World world, int x, int z, int reach) {
        for (LandJournal j : left.values()) {
            if (j.restoredIn == 0 && j.worldId.equals(world.getUID())) {
                for (long key : j.chunks.keySet()) {
                    int cx = LandJournal.chunkX(key) << 4;
                    int cz = LandJournal.chunkZ(key) << 4;
                    if (cx <= x + reach && cx + 15 >= x - reach && cz <= z + reach && cz + 15 >= z - reach) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Look again at everything that will change (containers, signs, paintings, forbidden blocks: the search was minutes
     * ago), plan off-thread, write the journal. No block changes. Chunks of v.place() are loaded and held already.
     *
     * @param spec   the size that fitted, not always v.kind.mountain
     * @param ready  on the global thread
     * @param failed on the global thread: "changed" or "error"
     */
    public void prepare(Volcano v, TerrainSpec spec, long seed, Consumer<Mountain> ready, Consumer<String> failed) {
        Place place = v.place();
        LandScan scan = new LandScan(place, plugin.ground());
        List<int[]> chunks = Place.chunks(place.x, place.z, spec.reach() + 2);
        scan(v, spec, seed, scan, chunks, 0, ready, reason -> plugin.sched().global(() -> failed.accept(reason)));
    }

    /** One chunk per tick. */
    private void scan(Volcano v, TerrainSpec spec, long seed, LandScan scan, List<int[]> chunks, int n, Consumer<Mountain> ready,
                      Consumer<String> failed) {
        Place place = v.place();
        if (n == chunks.size()) {
            plugin.work(() -> plan(v, spec, seed, scan, ready, failed));
            return;
        }
        int[] c = chunks.get(n);
        plugin.sched().regionLater(new Location(place.world, (c[0] << 4) + 8, 64, (c[1] << 4) + 8), () -> {
            try {
                Chunk chunk = place.world.getChunkAt(c[0], c[1]);
                if (marked(chunk, null)) {
                    failed.accept("changed"); // another mountain is still in there
                    return;
                }
                scan.take(chunk);
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble(v.kind.event.title() + " " + v.id + ", looking at the land", e);
                failed.accept("error");
                return;
            }
            scan(v, spec, seed, scan, chunks, n + 1, ready, failed);
        }, 1L);
    }

    /** Off the server threads. */
    private void plan(Volcano v, TerrainSpec spec, long seed, LandScan scan, Consumer<Mountain> ready, Consumer<String> failed) {
        Place place = v.place();
        try {
            Plan plan = spec.plan(scan, seed);
            List<String> states = new ArrayList<>();
            Map<String, Integer> index = new HashMap<>();
            char[] original = new char[plan.count];
            for (int i = 0; i < plan.count; i++) {
                String state = scan.state(place.x + plan.x[i], place.y + plan.y[i], place.z + plan.z[i]);
                original[i] = (char) (int) index.computeIfAbsent(state, s -> {
                    states.add(s);
                    return states.size() - 1;
                });
            }
            LandJournal land = new LandJournal(v.id, place.world.getName(), place.world.getUID(), place.x, place.y, place.z, states,
                    plan.x, plan.y, plan.z, original);
            Mountain m = new Mountain(plugin, this, place, plan, spec, land, file(v.id), seed);
            land.save(file(v.id));
            plugin.sched().global(() -> {
                active.add(m);
                protection.watch(true);
                ready.accept(m);
            });
        } catch (IOException | RuntimeException | LinkageError e) {
            plugin.trouble(v.kind.event.title() + " " + v.id + ", planning the mountain", e);
            failed.accept("error");
        }
    }

    /** It never grew: nothing was changed. */
    void untouched(Mountain m) {
        end(m);
        delete(m.land.id);
    }

    void restored(Mountain m) {
        last = m;
        end(m);
        stamp(m.land);
    }

    private void end(Mountain m) {
        active.remove(m);
        if (active.isEmpty()) {
            protection.watch(false);
        }
    }
}
