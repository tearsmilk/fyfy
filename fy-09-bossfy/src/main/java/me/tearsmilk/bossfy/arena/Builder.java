package me.tearsmilk.bossfy.arena;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The ready-made arena: a round hall in one of the {@link Style}s. The terrain it replaces is written to built/ID.yml
 * before the first block changes; the file says which of the two should be in the world, so work that
 * was cut off by a crash goes on at the next start.
 */
public final class Builder implements Listener {

    public static final int RADIUS = 35;
    /** So much air above the floor belongs to the arena. */
    static final int HEIGHT = 24;
    static final int DEPTH = 3;
    /** The wall and the pillars, without the battlements. */
    static final int WALL = 14;
    private static final int ENTRIES = 27;
    /** Leaves so far from a log that was taken away would wither. */
    static final int CROWN = 7;
    private static final int PER_TICK = 600;
    /** A slow machine changes fewer blocks in a tick. */
    private static final long NANOS = 8_000_000L;
    private static final long SETTLE = 20 * 60_000L;
    /** So long after the last block nobody is hurt by a fall: the ground has just changed. */
    private static final long QUIET = 8000;

    static final class Cell {
        final int x;
        final int y;
        final int z;
        /** Null until it is measured. */
        String original;
        /** Null for a place beside the hall: only leaves stay there in the plan, they are kept from withering. */
        String placed;

        Cell(int x, int y, int z, String placed) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.placed = placed;
        }

        boolean beside() {
            return placed == null || placed.contains("_leaves[");
        }

        /** Measured. @return whether this place belongs to the plan */
        boolean found(String was) {
            original = was;
            if (placed == null) {
                if (!was.contains("_leaves[") || !was.contains("persistent=false")) {
                    return false;
                }
                placed = was.replace("persistent=false", "persistent=true");
            }
            return true;
        }
    }

    /** Of a block without the distance of leaves to their log: the game changes that by itself. */
    private static String steady(String data) {
        int i = data.indexOf("distance=");
        return i < 0 || !data.contains("_leaves[") ? data : data.substring(0, i) + data.substring(Math.min(data.length(), i + 10));
    }

    private static String kind(String data) {
        int i = data.indexOf('[');
        return i < 0 ? data : data.substring(0, i);
    }

    /** Everything about one built arena. */
    static final class Job {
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

        /** Each text of a block is kept once. */
        final Map<String, String> texts = new ConcurrentHashMap<>();

        /** Around all cells; null without any. */
        volatile Cuboid box;

        void add(Cell c) {
            Cuboid b = box;
            if (!c.beside() && (b == null || !b.contains(c.x, c.y, c.z, 0))) {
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

    /** Pillars, lamps in the floor and in the wall: offsets from the middle. */
    private static final int[][] PILLARS = circle(8, 26, 0.5);
    private static final Set<Long> LAMPS = new HashSet<>();
    /** Places of the wall that carry a lamp and a lantern. */
    private static final Set<Long> LIGHTS = new HashSet<>();

    static {
        for (int[][] ring : new int[][][] {circle(8, 12, 0), circle(8, 21, 0.5), circle(16, 30, 0)}) {
            for (int[] at : ring) {
                LAMPS.add(flat(at[0], at[1]));
            }
        }
        for (double a = 0.5; a < 24; a++) { // where the ray meets the wall
            for (double d = RADIUS + 1; d > RADIUS - 2; d -= 0.1) {
                int x = (int) Math.round(Math.cos(a * Math.PI / 12) * d);
                int z = (int) Math.round(Math.sin(a * Math.PI / 12) * d);
                if (edge(x, z)) {
                    LIGHTS.add(flat(x, z));
                    break;
                }
            }
        }
    }

    private static long flat(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    /** @param shift 0.5 = turned by half a step */
    private static int[][] circle(int count, int radius, double shift) {
        int[][] out = new int[count][];
        for (int i = 0; i < count; i++) {
            double a = (i + shift) * 2 * Math.PI / count;
            out[i] = new int[] {(int) Math.round(Math.cos(a) * radius), (int) Math.round(Math.sin(a) * radius)};
        }
        return out;
    }

    private static boolean edge(int dx, int dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        return d <= RADIUS + 0.5 && d > RADIUS - 0.9;
    }

    /** Names of the block here, or null outside of the hall. dy 0 is the first block above the floor. */
    static String look(Style s, int dx, int dy, int dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > RADIUS + 0.5) {
            return null;
        }
        boolean mixed = (dx * 31 + dz * 17 + dy * 7 & 7) == 0;
        if (dy < -1) {
            return s.base;
        }
        if (dy == -1) {
            return floor(s, dx, dz, d, mixed);
        }
        if (edge(dx, dz)) {
            return wall(s, dx, dy, dz, mixed);
        }
        for (int[] p : PILLARS) {
            int off = Math.max(Math.abs(dx - p[0]), Math.abs(dz - p[1]));
            if (off <= 1 && dy < WALL + 1) {
                if (dy == 0 || dy == WALL - 1) {
                    return s.capital;
                }
                return dy < WALL ? s.pillar : off == 0 ? s.lamp : "AIR";
            }
        }
        return "AIR";
    }

    private static String floor(Style s, int dx, int dz, double d, boolean mixed) {
        if (d < 2.5) {
            return s.heart;
        }
        if (LAMPS.contains(flat(dx, dz))) {
            return s.lamp;
        }
        if (Math.abs(d - 7) < 0.5 || Math.abs(d - 17) < 0.5 || Math.abs(d - 33) < 0.5) {
            return s.ring;
        }
        boolean ray = dx == 0 || dz == 0 || Math.abs(dx) == Math.abs(dz);
        return ray && d < 33 ? s.ray : mixed ? s.floorMixed : s.floor;
    }

    /** Four gates, a band half way up, battlements with lanterns. */
    private static String wall(Style s, int dx, int dy, int dz, boolean mixed) {
        boolean light = LIGHTS.contains(flat(dx, dz));
        if (dy < WALL) {
            if (Math.min(Math.abs(dx), Math.abs(dz)) <= 2 && dy < 6) {
                return "AIR";
            }
            return light && (dy == 4 || dy == 10) ? s.lamp : dy == 0 || dy == 7 ? s.band : mixed ? s.wallMixed : s.wall;
        }
        boolean full = light || (dx + dz & 1) == 0;
        return dy == WALL ? full ? s.wall : s.slab : dy == WALL + 1 && light ? s.lantern : "AIR";
    }

    /** Between the pillars, each looks at the middle. */
    static List<Spot> entries(int x, int y, int z) {
        List<Spot> out = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            out.add(new Spot(x + 0.5 + Math.cos(a) * ENTRIES, y, z + 0.5 + Math.sin(a) * ENTRIES, (float) Math.toDegrees(a) + 90, 0));
        }
        return out;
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
    public void build(String id, Location at, Style style, Consumer<String> tell) {
        World w = at.getWorld();
        Cuboid box = box(at);
        if (box.maxY >= w.getMaxHeight() || box.minY < Compat.minHeight(w)) {
            tell.accept("arena.build-height");
            return;
        }
        Job job = new Job(id, w.getName());
        synchronized (jobs) {
            Job was = jobs.get(id);
            boolean busy = was != null && (was.arena || was.doneAt == 0);
            for (Job other : jobs.values()) { // another one is measured or built here at this moment
                busy |= other.arena && other.doneAt == 0 && other.world.equals(job.world) && other.box != null && other.box.overlaps(box);
            }
            if (busy) {
                tell.accept("arena.build-busy");
                return;
            }
            job.box = box;
            jobs.put(id, job);
        }
        plugin.io(() -> { // more than a hundred thousand blocks: not on the thread of the player
            plan(job, style, at.getBlockX(), at.getBlockY(), at.getBlockZ(), Compat.minHeight(w), w.getMaxHeight() - 1, m -> Compat.material(m).createBlockData().getAsString());
            capture(job, w, box, new ArrayList<>(job.chunks.keySet()), 0, problem -> {
                if (problem != null) {
                    jobs.remove(id);
                    tell.accept(problem);
                    return;
                }
                Arena arena = new Arena(id, w.getName(), box, true);
                arena.working = true;
                arena.style = style;
                arena.boss = new Spot(at.getBlockX() + 0.5, at.getBlockY(), at.getBlockZ() + 0.5, 0, 0);
                arena.entries = entries(at.getBlockX(), at.getBlockY(), at.getBlockZ());
                plugin.io(() -> {
                    forget(job);
                    if (!save(job)) {
                        jobs.remove(id);
                        tell.accept("arena.build-disk");
                        return;
                    }
                    plugin.arenas().add(arena);
                    run(job, () -> tell.accept("arena.built"));
                });
            });
        });
    }

    static void plan(Job job, Style style, int x, int y, int z, int lowest, int highest, Function<String, String> text) {
        Map<String, String> data = new HashMap<>();
        int far = RADIUS + CROWN;
        for (int dy = Math.max(-DEPTH - CROWN, lowest - y); dy <= Math.min(HEIGHT + CROWN, highest - y); dy++) {
            for (int dx = -far; dx <= far; dx++) {
                for (int dz = -far; dz <= far; dz++) {
                    String m = dy > HEIGHT || dy < -DEPTH ? null : look(style, dx, dy, dz);
                    if (m != null) {
                        job.add(new Cell(x + dx, y + dy, z + dz, data.computeIfAbsent(m, text)));
                    } else if (dx * dx + dz * dz <= far * far) {
                        job.add(new Cell(x + dx, y + dy, z + dz, null));
                    }
                }
            }
        }
    }

    /** Where a new arena stands now, the terrain of one removed a moment ago must not come back. */
    private void forget(Job job) {
        for (Job other : jobs.values()) {
            if (other != job && !other.arena && other.world.equals(job.world) && other.box != null && other.box.overlaps(job.box)) {
                boolean[] any = {false};
                other.chunks.replaceAll((k, l) -> {
                    Set<String> mine = new HashSet<>();
                    job.chunks.getOrDefault(k, Collections.emptyList()).forEach(c -> mine.add(c.x + " " + c.y + " " + c.z));
                    List<Cell> rest = new ArrayList<>(l);
                    any[0] |= rest.removeIf(c -> mine.contains(c.x + " " + c.y + " " + c.z));
                    return rest;
                });
                if (any[0]) {
                    save(other);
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
            if (problem != null) {
                plugin.chunks().release(w, cx, cz);
                done.accept(problem);
                return;
            }
            Location at = new Location(w, (cx << 4) + 8, 64, (cz << 4) + 8);
            read(job, w, job.chunks.get(key), 0, at, () -> {
                plugin.chunks().release(w, cx, cz);
                next(at, () -> capture(job, w, box, todo, n + 1, done));
            });
        });
    }

    /** Chunks that are loaded already answer at once: without a break all of them would be done in one tick. */
    private void next(Location at, Runnable code) {
        plugin.sched().regionLater(at, code, 1L);
    }

    /** The blocks of one chunk, over several ticks when the machine is slow. */
    private void read(Job job, World w, List<Cell> cells, int from, Location at, Runnable done) {
        long end = System.nanoTime() + NANOS;
        int i = from;
        for (; i < cells.size() && (i - from < 50 || System.nanoTime() < end); i++) {
            Cell c = cells.get(i);
            String was = w.getBlockAt(c.x, c.y, c.z).getBlockData().getAsString();
            String known = job.texts.putIfAbsent(was, was);
            c.found(known == null ? was : known);
        }
        int next = i;
        if (next < cells.size()) {
            plugin.sched().regionLater(at, () -> read(job, w, cells, next, at, done), 1L);
        } else {
            cells.removeIf(c -> c.placed == null);
            done.run();
        }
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
        boolean arena = job.arena;
        chunk(job, arena, check, new ArrayList<>(job.chunks.keySet()), 0, () -> {
            if (arena) {
                finish(job, true, done);
            } else {
                leaves(job, new ArrayList<>(job.chunks.keySet()), 0, () -> finish(job, false, done));
            }
        });
    }

    /** While a part of the trunks was missing, the game may have changed the leaves that were back already. */
    private void leaves(Job job, List<Long> todo, int n, Runnable done) {
        World w = Bukkit.getWorld(job.world);
        if (!plugin.isEnabled() || job.arena || w == null) {
            return; // the whole work goes on at the next start
        }
        if (n >= todo.size()) {
            done.run();
            return;
        }
        List<Cell> cells = new ArrayList<>(job.chunks.get(todo.get(n)));
        cells.removeIf(c -> !c.original.contains("_leaves["));
        if (cells.isEmpty()) {
            leaves(job, todo, n + 1, done);
            return;
        }
        int cx = (int) (todo.get(n) >> 32);
        int cz = (int) (long) todo.get(n);
        plugin.chunks().load(w, cx, cz, true, ok -> {
            Location at = new Location(w, (cx << 4) + 8, 64, (cz << 4) + 8);
            Runnable on = () -> next(at, () -> leaves(job, todo, n + 1, done));
            if (!ok) {
                on.run();
                return;
            }
            for (Cell c : cells) {
                Block b = w.getBlockAt(c.x, c.y, c.z);
                String now = b.getBlockData().getAsString();
                if (!now.equals(c.original) && kind(now).equals(kind(c.original))) {
                    b.setBlockData(Bukkit.createBlockData(c.original), false);
                }
            }
            plugin.chunks().release(w, cx, cz);
            on.run();
        });
    }

    private void finish(Job job, boolean arena, Runnable done) {
        World w = Bukkit.getWorld(job.world);
        if (!plugin.isEnabled() || job.arena != arena || w == null) {
            return;
        }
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
    }

    private void chunk(Job job, boolean arena, boolean check, List<Long> todo, int n, Runnable done) {
        World w = Bukkit.getWorld(job.world);
        if (!plugin.isEnabled() || job.arena != arena || w == null) {
            return; // goes on at the next start
        }
        if (n >= todo.size()) {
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
            Location at = new Location(w, (cx << 4) + 8, 64, (cz << 4) + 8);
            some(job, w, cells, 0, arena, at, () -> {
                plugin.chunks().release(w, cx, cz);
                next(at, () -> chunk(job, arena, check, todo, n + 1, done));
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
                if (steady(w.getBlockAt(c.x, c.y, c.z).getBlockData().getAsString()).equals(steady(arena ? c.original : c.placed))) {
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
        long end = System.nanoTime() + NANOS;
        for (; i < cells.size() && changed < PER_TICK && (i - from < 50 || System.nanoTime() < end); i++) {
            Cell c = cells.get(i);
            String want = arena ? c.placed : c.original;
            Block b = w.getBlockAt(c.x, c.y, c.z);
            String now = b.getBlockData().getAsString();
            if (!now.equals(want) && !(c.beside() && !kind(now).equals(kind(want)))) { // cut down by somebody: stays so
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
        List<String> columns = new ArrayList<>();
        job.chunks.values().forEach(list -> columns(list, palette, columns));
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("The terrain under a built arena. Do not edit or delete: it is brought back from this file.");
        yaml.set("world", job.world);
        yaml.set("in-world", job.arena ? "arena" : "terrain");
        yaml.set("done-at", job.doneAt);
        yaml.set("settled", job.settled);
        yaml.set("palette", new ArrayList<>(palette.keySet()));
        yaml.set("columns", columns);
        try {
            SafeFile.write(new File(folder, job.id + ".yml"), yaml.saveToString());
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("built/" + job.id + ".yml cannot be written: " + e.getMessage());
            return false;
        }
    }

    /** "x z y N:OLD:NEW N:OLD:NEW ...": upwards from y, N blocks with these numbers of the palette. */
    static void columns(List<Cell> cells, Map<String, Integer> palette, List<String> out) {
        List<Cell> all = new ArrayList<>(cells);
        all.sort(Comparator.<Cell>comparingInt(c -> c.x).thenComparingInt(c -> c.z).thenComparingInt(c -> c.y));
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < all.size(); ) {
            Cell c = all.get(i);
            Cell last = i == 0 ? null : all.get(i - 1);
            if (last == null || last.x != c.x || last.z != c.z || last.y + 1 != c.y) {
                if (line.length() > 0) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                line.append(c.x).append(' ').append(c.z).append(' ').append(c.y);
            }
            int n = 1;
            while (i + n < all.size() && follows(c, all.get(i + n), n)) {
                n++;
            }
            line.append(' ').append(n).append(':').append(palette.computeIfAbsent(c.original, k -> palette.size()))
                    .append(':').append(palette.computeIfAbsent(c.placed, k -> palette.size()));
            i += n;
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
    }

    private static boolean follows(Cell c, Cell next, int n) {
        return next.x == c.x && next.z == c.z && next.y == c.y + n && next.original.equals(c.original) && next.placed.equals(c.placed);
    }

    /** The cells of a file; one written before there were columns has a line for each. */
    static void read(YamlConfiguration yaml, Job job) {
        List<String> palette = yaml.getStringList("palette");
        for (String line : yaml.getStringList("cells")) {
            String[] p = line.split(" ");
            Cell c = new Cell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), palette.get(Integer.parseInt(p[4])));
            c.original = palette.get(Integer.parseInt(p[3]));
            job.add(c);
        }
        for (String line : yaml.getStringList("columns")) {
            String[] p = line.split(" ");
            int y = Integer.parseInt(p[2]);
            for (int i = 3; i < p.length; i++) {
                String[] run = p[i].split(":");
                for (int n = Integer.parseInt(run[0]); n > 0; n--) {
                    Cell c = new Cell(Integer.parseInt(p[0]), y++, Integer.parseInt(p[1]), palette.get(Integer.parseInt(run[2])));
                    c.original = palette.get(Integer.parseInt(run[1]));
                    job.add(c);
                }
            }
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
                read(yaml, job);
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
