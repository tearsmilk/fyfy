package me.tearsmilk.bossfy.arena;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The ready-made arena: a round hall of blackstone. The terrain it replaces is written to built/ID.yml
 * before the first block changes; the file says which of the two should be in the world, so work that
 * was cut off by a crash goes on at the next start.
 */
public final class Builder implements Listener {

    public static final int RADIUS = 20;
    private static final int HEIGHT = 14;
    private static final int DEPTH = 3;
    private static final int PER_TICK = 600;
    private static final long SETTLE = 20 * 60_000L;
    /** So long after the last block nobody is hurt by a fall: the ground has just changed. */
    private static final long QUIET = 8000;

    private static final class Cell {
        final int x;
        final int y;
        final int z;
        String original;
        final String placed;

        Cell(int x, int y, int z, String placed) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.placed = placed;
        }
    }

    /** Everything about one built arena. */
    private static final class Job {
        final String id;
        final String world;
        final Map<Long, List<Cell>> chunks = new ConcurrentHashMap<>();
        /** What should be in the world: the arena, or the terrain that was there before. */
        volatile boolean arena = true;
        volatile long doneAt;
        /** Done so long ago that all chunks have been saved. */
        volatile boolean settled;

        Job(String id, String world) {
            this.id = id;
            this.world = world;
        }

        /** Around all cells; null without any. */
        volatile Cuboid box;

        void add(Cell c) {
            Cuboid b = box;
            if (b == null || !b.contains(c.x, c.y, c.z, 0)) {
                box = b == null ? new Cuboid(c.x, c.y, c.z, c.x, c.y, c.z)
                        : new Cuboid(Math.min(b.minX, c.x), Math.min(b.minY, c.y), Math.min(b.minZ, c.z), Math.max(b.maxX, c.x), Math.max(b.maxY, c.y), Math.max(b.maxZ, c.z));
            }
            chunks.computeIfAbsent((long) (c.x >> 4) << 32 | (c.z >> 4) & 0xFFFFFFFFL, k -> new ArrayList<>()).add(c);
        }
    }

    private final BossFyPlugin plugin;
    private final File folder;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    /** "world x y z x y z" of removed arenas to the time when the terrain was back, for players who come back later. */
    private final Map<String, Long> removed = new ConcurrentHashMap<>();
    private final File removedFile;

    public Builder(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "built");
        this.removedFile = new File(plugin.getDataFolder(), "removed-arenas.txt");
    }

    // ---------------------------------------------------------------- the plan

    static String look(int dx, int dy, int dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > RADIUS + 0.5) {
            return null;
        }
        boolean edge = d > RADIUS - 0.9;
        boolean cracked = (dx * 31 + dz * 17 + dy * 7 & 7) == 0;
        String bricks = cracked ? "CRACKED_POLISHED_BLACKSTONE_BRICKS" : "POLISHED_BLACKSTONE_BRICKS";
        if (dy < -1) {
            return "BLACKSTONE";
        }
        if (dy == -1) {
            if (d < 1.5) {
                return "GILDED_BLACKSTONE";
            }
            if (Math.abs(d - 10) < 0.5 || Math.abs(d - 4) < 0.5) {
                return "CHISELED_POLISHED_BLACKSTONE";
            }
            boolean ray = dx == 0 || dz == 0 || Math.abs(dx) == Math.abs(dz);
            return ray && d < 16 ? Math.abs(d - 13) < 0.8 ? "SHROOMLIGHT" : "POLISHED_BASALT" : bricks;
        }
        boolean gate = (Math.abs(dx) <= 1 || Math.abs(dz) <= 1) && dy < 3;
        if (edge && dy < 4) {
            return gate ? "AIR" : bricks;
        }
        if (edge && dy == 4) {
            return (dx + dz & 1) == 0 ? "POLISHED_BLACKSTONE_BRICKS" : "POLISHED_BLACKSTONE_BRICK_SLAB";
        }
        for (int i = 0; i < 8 && dy < 6; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            if (Math.abs(dx - Math.round(Math.cos(a) * 15)) <= (dy < 4 ? 1 : 0) && Math.abs(dz - Math.round(Math.sin(a) * 15)) <= (dy < 4 ? 1 : 0)) {
                return dy == 5 ? "SHROOMLIGHT" : dy == 4 ? "POLISHED_BASALT" : bricks;
            }
        }
        return "AIR";
    }

    public static Cuboid box(Location floor) {
        int x = floor.getBlockX();
        int y = floor.getBlockY();
        int z = floor.getBlockZ();
        return new Cuboid(x - RADIUS - 1, y - DEPTH, z - RADIUS - 1, x + RADIUS + 1, y + HEIGHT, z + RADIUS + 1);
    }

    /**
     * Build around this place, its block becomes the first one above the floor.
     *
     * @param tell gets a key of the messages: "arena.built", or a reason under "arena.build-"
     */
    public void build(String id, Location at, Consumer<String> tell) {
        World w = at.getWorld();
        Cuboid box = box(at);
        Job job = new Job(id, w.getName());
        for (int dy = -DEPTH; dy <= HEIGHT; dy++) {
            for (int dx = -RADIUS - 1; dx <= RADIUS + 1; dx++) {
                for (int dz = -RADIUS - 1; dz <= RADIUS + 1; dz++) {
                    String m = look(dx, dy, dz);
                    if (m != null) {
                        job.add(new Cell(at.getBlockX() + dx, at.getBlockY() + dy, at.getBlockZ() + dz, Material.valueOf(m).createBlockData().getAsString()));
                    }
                }
            }
        }
        Job was = jobs.get(id);
        if (was != null && (was.arena || was.doneAt == 0)) {
            tell.accept("arena.build-busy");
            return;
        }
        jobs.put(id, job);
        List<Long> todo = new ArrayList<>(job.chunks.keySet());
        capture(job, w, box, todo, 0, problem -> {
            if (problem != null) {
                jobs.remove(id);
                tell.accept(problem);
                return;
            }
            Arena arena = new Arena(id, w.getName(), box, true);
            arena.working = true;
            arena.boss = new Spot(at.getBlockX() + 0.5, at.getBlockY(), at.getBlockZ() + 0.5, 0, 0);
            List<Spot> entries = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                entries.add(new Spot(at.getBlockX() + 0.5 + Math.cos(a) * 16, at.getBlockY(), at.getBlockZ() + 0.5 + Math.sin(a) * 16,
                        (float) Math.toDegrees(a) + 90, 0));
            }
            arena.entries = entries;
            forget(job);
            plugin.io(() -> {
                if (!save(job)) {
                    jobs.remove(id);
                    tell.accept("arena.build-disk");
                    return;
                }
                plugin.arenas().add(arena);
                run(job, () -> tell.accept("arena.built"));
            });
        });
    }

    /** Where a new arena stands now, the terrain of one removed a moment ago must not come back. */
    private void forget(Job job) {
        Set<String> mine = new HashSet<>();
        job.chunks.values().forEach(l -> l.forEach(c -> mine.add(c.x + " " + c.y + " " + c.z)));
        for (Job other : jobs.values()) {
            if (other != job && !other.arena && other.world.equals(job.world)) {
                boolean[] any = {false};
                other.chunks.replaceAll((k, l) -> {
                    List<Cell> rest = new ArrayList<>(l);
                    any[0] |= rest.removeIf(c -> mine.contains(c.x + " " + c.y + " " + c.z));
                    return rest;
                });
                if (any[0]) {
                    plugin.io(() -> save(other));
                }
            }
        }
    }

    /** Read the terrain chunk by chunk. The callback gets null or the reason why the place is no good. */
    private void capture(Job job, World w, Cuboid box, List<Long> todo, int n, Consumer<String> done) {
        if (n >= todo.size()) {
            done.accept(null);
            return;
        }
        long key = todo.get(n);
        int cx = (int) (key >> 32);
        int cz = (int) key;
        plugin.chunks().load(w, cx, cz, true, ok -> {
            if (!ok) {
                done.accept("arena.build-chunks");
                return;
            }
            String problem = null;
            for (BlockState tile : w.getChunkAt(cx, cz).getTileEntities()) {
                if (box.contains(tile.getX(), tile.getY(), tile.getZ(), 0)) {
                    problem = "arena.build-container"; // its contents cannot be kept
                }
            }
            for (Entity e : w.getChunkAt(cx, cz).getEntities()) {
                if (e instanceof Hanging && box.contains(e.getLocation(), 1)) {
                    problem = "arena.build-container";
                }
            }
            for (Cell c : job.chunks.get(key)) {
                c.original = w.getBlockAt(c.x, c.y, c.z).getBlockData().getAsString();
            }
            plugin.chunks().release(w, cx, cz);
            if (problem != null) {
                done.accept(problem);
            } else {
                capture(job, w, box, todo, n + 1, done);
            }
        });
    }

    /** Take a built arena down and bring the terrain back. The arena disappears from the list when it is done. */
    public void remove(Arena arena, Runnable done) {
        Job job = jobs.get(arena.id);
        arena.working = true;
        if (job == null) { // its file is gone: only the arena can be forgotten
            plugin.getLogger().warning("built/" + arena.id + ".yml is missing, the terrain cannot be brought back.");
            plugin.arenas().remove(arena);
            done.run();
            return;
        }
        job.arena = false;
        job.doneAt = 0;
        job.settled = false;
        plugin.io(() -> {
            save(job);
            run(job, () -> {
                plugin.arenas().remove(arena);
                done.run();
            });
        });
    }

    public boolean busy(String id) {
        Job job = jobs.get(id);
        return job != null && job.doneAt == 0;
    }

    // ---------------------------------------------------------------- people on the site

    /** The blocks here are changing, or have changed a moment ago. Any thread. */
    public boolean moving(Location at) {
        for (Job job : jobs.values()) {
            if (near(job, at) && (job.doneAt == 0 || System.currentTimeMillis() - job.doneAt < QUIET)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the blocks here have changed since that time. Any thread. */
    public boolean changed(Location at, long since) {
        for (Job job : jobs.values()) {
            if (near(job, at) && (job.doneAt == 0 || job.doneAt > since)) {
                return true;
            }
        }
        for (Map.Entry<String, Long> e : removed.entrySet()) {
            String[] p = e.getKey().split(" ", 7);
            if (e.getValue() > since && p[6].equals(at.getWorld().getName()) && box(p).contains(at, 2)) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(Job job, Location at) {
        return job.box != null && at.getWorld() != null && job.world.equals(at.getWorld().getName()) && job.box.contains(at, 2);
    }

    private static Cuboid box(String[] p) {
        return new Cuboid(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]));
    }

    private void remember(Job job) {
        Cuboid b = job.box;
        if (b != null) {
            removed.put(b.minX + " " + b.minY + " " + b.minZ + " " + b.maxX + " " + b.maxY + " " + b.maxZ + " " + job.world, job.doneAt);
            StringBuilder text = new StringBuilder();
            removed.forEach((k, t) -> text.append(t).append(' ').append(k).append('\n'));
            try {
                SafeFile.write(removedFile, text.toString());
            } catch (IOException e) {
                plugin.getLogger().warning("removed-arenas.txt cannot be written: " + e.getMessage());
            }
        }
    }

    private void recall() {
        if (!removedFile.exists()) {
            return;
        }
        try {
            for (String line : new String(Files.readAllBytes(removedFile.toPath()), StandardCharsets.UTF_8).split("\n")) {
                String[] p = line.split(" ", 2);
                try {
                    box(p[1].split(" ", 7));
                    removed.put(p[1], Long.parseLong(p[0]));
                } catch (RuntimeException ignored) {
                    // not a line of ours
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("removed-arenas.txt cannot be read: " + e.getMessage());
        }
    }

    /** The part of the site in this chunk, with the shoulders of those beside it. */
    private static BoundingBox area(Job job, int cx, int cz) {
        return new BoundingBox(cx << 4, job.box.minY, cz << 4, (cx << 4) + 16, job.box.maxY + 1, (cz << 4) + 16);
    }

    /** Somebody may still have been on his way when the last block came. */
    private void sweep(Job job, World w) {
        for (long key : job.chunks.keySet()) {
            int cx = (int) (key >> 32);
            int cz = (int) key;
            for (long delay : new long[] {2, 20, 60}) {
                plugin.sched().regionLater(new Location(w, (cx << 4) + 8, 64, (cz << 4) + 8), () -> {
                    if (w.isChunkLoaded(cx, cz)) {
                        plugin.footing().free(w, area(job, cx, cz), true);
                    }
                }, delay);
            }
        }
    }

    // ---------------------------------------------------------------- the work

    private void run(Job job, Runnable done) {
        run(job, false, done);
    }

    /** @param check the work was finished before: only chunks that went back in time are written again */
    private void run(Job job, boolean check, Runnable done) {
        chunk(job, job.arena, check, new ArrayList<>(job.chunks.keySet()), 0, done);
    }

    private void chunk(Job job, boolean arena, boolean check, List<Long> todo, int n, Runnable done) {
        World w = Bukkit.getWorld(job.world);
        if (!plugin.isEnabled() || job.arena != arena || w == null) {
            return; // goes on at the next start
        }
        if (n >= todo.size()) {
            job.doneAt = System.currentTimeMillis();
            Arena a = plugin.arenas().get(job.id);
            if (a != null && arena) {
                a.working = false;
            }
            sweep(job, w);
            plugin.io(() -> {
                save(job);
                if (!arena) {
                    remember(job);
                }
            });
            done.run();
            return;
        }
        long key = todo.get(n);
        int cx = (int) (key >> 32);
        int cz = (int) key;
        plugin.chunks().load(w, cx, cz, true, ok -> {
            if (!ok) {
                plugin.sched().globalLater(() -> chunk(job, arena, check, todo, n, done), 100L);
                return;
            }
            List<Cell> cells = new ArrayList<>(job.chunks.get(key));
            cells.sort((a, b) -> Integer.compare(a.y, b.y));
            if (check) {
                cells = lost(w, cells, arena);
            } else if (!arena) {
                out(job);
            }
            some(job, w, cells, 0, arena, new Location(w, (cx << 4) + 8, 64, (cz << 4) + 8), () -> {
                plugin.chunks().release(w, cx, cz);
                chunk(job, arena, check, todo, n + 1, done);
            });
        });
    }

    /**
     * The cells of a finished chunk that a crash has taken back. The work goes in the order of this list, so an
     * old copy of the chunk always shows the last cells unchanged; anything else is what people did there later.
     */
    private static List<Cell> lost(World w, List<Cell> cells, boolean arena) {
        List<Cell> out = new ArrayList<>();
        int same = 0;
        for (int i = cells.size() - 1; i >= 0; i--) {
            Cell c = cells.get(i);
            if (!c.placed.equals(c.original)) {
                if (w.getBlockAt(c.x, c.y, c.z).getBlockData().getAsString().equals(arena ? c.original : c.placed)) {
                    out.add(0, c);
                } else if (out.size() < 8) {
                    return new ArrayList<>();
                } else {
                    same++;
                }
            }
        }
        return out.size() < 8 && same > 0 ? new ArrayList<>() : out;
    }

    /** Nobody may stand where the terrain comes back. */
    private void out(Job job) {
        Arena a = plugin.arenas().get(job.id);
        World w = Bukkit.getWorld(job.world);
        if (a != null && w != null) {
            for (Player p : w.getPlayers()) {
                if (plugin.sched().owns(p) && a.contains(p)) {
                    plugin.fights().leave(p, a);
                }
            }
        }
    }

    private void some(Job job, World w, List<Cell> cells, int from, boolean arena, Location at, Runnable done) {
        int changed = 0;
        int i = from;
        for (; i < cells.size() && changed < PER_TICK; i++) {
            Cell c = cells.get(i);
            String want = arena ? c.placed : c.original;
            Block b = w.getBlockAt(c.x, c.y, c.z);
            if (!b.getBlockData().getAsString().equals(want)) {
                try {
                    b.setBlockData(Bukkit.createBlockData(want), false);
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().severe("built/: this server does not know the block " + want);
                }
                changed++;
            }
        }
        if (changed > 0) {
            plugin.footing().free(w, area(job, at.getBlockX() >> 4, at.getBlockZ() >> 4), true);
        }
        int next = i;
        if (next < cells.size()) {
            plugin.sched().regionLater(at, () -> some(job, w, cells, next, arena, at, done), 1L);
        } else {
            done.run();
        }
    }

    // ---------------------------------------------------------------- the files

    private boolean save(Job job) {
        Map<String, Integer> palette = new LinkedHashMap<>();
        List<String> cells = new ArrayList<>();
        job.chunks.values().forEach(list -> list.forEach(c -> cells.add(c.x + " " + c.y + " " + c.z + " "
                + palette.computeIfAbsent(c.original, k -> palette.size()) + " " + palette.computeIfAbsent(c.placed, k -> palette.size()))));
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("The terrain under a built arena. Do not edit or delete: it is brought back from this file.");
        yaml.set("world", job.world);
        yaml.set("in-world", job.arena ? "arena" : "terrain");
        yaml.set("done-at", job.doneAt);
        yaml.set("settled", job.settled);
        yaml.set("palette", new ArrayList<>(palette.keySet()));
        yaml.set("cells", cells);
        try {
            SafeFile.write(new File(folder, job.id + ".yml"), yaml.saveToString());
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("built/" + job.id + ".yml cannot be written: " + e.getMessage());
            return false;
        }
    }

    /** Read all files and go on with what is not finished or may have been lost in a crash. */
    public void start() {
        recall();
        File[] files = folder.listFiles((d, name) -> name.endsWith(".yml"));
        for (File f : files == null ? new File[0] : files) {
            YamlConfiguration yaml = new YamlConfiguration();
            Job job;
            try {
                yaml.load(f);
                job = new Job(f.getName().replace(".yml", ""), yaml.getString("world", ""));
                List<String> palette = yaml.getStringList("palette");
                for (String line : yaml.getStringList("cells")) {
                    String[] p = line.split(" ");
                    Cell c = new Cell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), palette.get(Integer.parseInt(p[4])));
                    c.original = palette.get(Integer.parseInt(p[3]));
                    job.add(c);
                }
                job.arena = !"terrain".equals(yaml.getString("in-world"));
                job.doneAt = yaml.getLong("done-at");
                job.settled = yaml.getBoolean("settled");
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                plugin.getLogger().severe("built/" + f.getName() + " cannot be read, this arena and its terrain are left as they are: " + e.getMessage());
                continue;
            }
            jobs.put(job.id, job);
            if (!job.settled) {
                Arena a = plugin.arenas().get(job.id);
                if (a != null) {
                    a.working = true;
                }
                resume(job);
            }
        }
    }

    private void resume(Job job) {
        if (Bukkit.getWorld(job.world) != null) {
            boolean check = job.doneAt > 0;
            job.doneAt = 0;
            run(job, check, () -> {
                Arena a = plugin.arenas().get(job.id);
                if (!job.arena && a != null) {
                    plugin.arenas().remove(a);
                }
                plugin.getLogger().info("Checked " + (job.arena ? "the built arena " : "the terrain of the removed arena ") + job.id + ".");
            });
        }
    }

    @EventHandler
    public void onWorld(WorldLoadEvent event) {
        for (Job job : jobs.values()) {
            if (job.world.equals(event.getWorld().getName()) && !job.settled) {
                resume(job);
            }
        }
    }

    /** Every few minutes: what has been saved for sure needs no more checks. */
    public void settle() {
        long now = System.currentTimeMillis();
        for (Job job : jobs.values()) {
            if (!job.settled && job.doneAt > 0 && now - job.doneAt > SETTLE) {
                job.settled = true;
                if (job.arena) {
                    plugin.io(() -> save(job));
                } else {
                    jobs.remove(job.id);
                    plugin.io(() -> new File(folder, job.id + ".yml").delete());
                }
            }
        }
    }
}
