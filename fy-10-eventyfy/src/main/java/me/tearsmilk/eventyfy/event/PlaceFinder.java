package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.kind.VolcanoKind;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.LeashHitch;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * Looks for a place: one candidate at a time, its chunks one after another. The server only makes a snapshot of each
 * chunk; the blocks are looked at on our own thread.
 */
public final class PlaceFinder {

    /** Depth under the ground that is looked at too: a mountain has roots. */
    private static final int ROOTS = 6;

    private final EventyFyPlugin plugin;

    PlaceFinder(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Whether there is any place to look at: false when the worlds are not loaded or the points are missing. */
    boolean possible() {
        String mode = mode();
        return !mode.equals("points") && !worlds().isEmpty() || !mode.equals("random") && !plugin.points().usable().isEmpty();
    }

    private String mode() {
        return plugin.getConfig().getString("place.mode").toLowerCase(Locale.ROOT);
    }

    private List<World> worlds() {
        ConfigurationSection worlds = plugin.getConfig().getConfigurationSection("place.worlds");
        List<World> loaded = new ArrayList<>();
        for (String name : worlds == null ? new ArrayList<String>() : new ArrayList<>(worlds.getKeys(false))) {
            World w = Bukkit.getWorld(name);
            if (w != null) {
                loaded.add(w);
            }
        }
        return loaded;
    }

    /**
     * @param wanted asked between the steps; the search gives its chunks back and stops silently on false
     * @param done   on the global thread: the place with its chunks held and the size that fitted, or null twice
     */
    void find(VolcanoKind kind, Request request, BooleanSupplier wanted, BiConsumer<Place, TerrainSpec> done) {
        new Search(kind, request, wanted, done).next();
    }

    void release(Place p) {
        release(p.world, p.held);
        p.held.clear();
    }

    private void release(World world, List<int[]> held) {
        for (int[] c : held) {
            plugin.chunks().release(world, c[0], c[1]);
        }
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    private static final class Candidate {
        final World world;
        final int x;
        final int z;
        /** Null: the ground of the column. */
        final Integer y;
        final boolean fixed;

        Candidate(World world, int x, Integer y, int z, boolean fixed) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.fixed = fixed;
        }
    }

    private final class Search {
        final VolcanoKind kind;
        final Request request;
        final BooleanSupplier wanted;
        final BiConsumer<Place, TerrainSpec> done;
        final Ground ground = plugin.ground();
        final Map<String, Integer> reasons = new TreeMap<>();
        final int attempts;
        final int spread = Math.max(6, Math.min(48, plugin.getConfig().getInt("place.loot-distance")));
        int attempt;
        TerrainSpec spec;
        int radius;
        int reach;
        /** Buildings are looked for up to this distance from the middle. */
        int near;

        // of the present candidate
        final Map<Long, ChunkSnapshot> snapshots = new HashMap<>();
        final List<int[]> tiles = new ArrayList<>();
        List<int[]> held = new ArrayList<>();

        Search(VolcanoKind kind, Request request, BooleanSupplier wanted, BiConsumer<Place, TerrainSpec> done) {
            this.kind = kind;
            this.request = request;
            this.wanted = wanted;
            this.done = done;
            this.attempts = exact() ? 1 : Math.max(1, plugin.getConfig().getInt(request.at != null ? "place.attempts-near" : "place.attempts"));
        }

        private boolean exact() {
            return request.at != null && request.around <= 0;
        }

        void next() {
            snapshots.clear();
            tiles.clear();
            held = new ArrayList<>();
            if (!wanted.getAsBoolean()) {
                return;
            }
            double[] sizes = {1, 0.8, 0.62};
            spec = exact() ? kind.mountain : kind.mountain.scaled(sizes[Math.min(2, attempt * 3 / attempts)]);
            radius = spec.reach();
            reach = radius + spread;
            Candidate c = null;
            for (int i = 0; i < 20 && c == null && attempt < attempts; i++) { // places refused without loading anything cost nothing
                c = candidate();
                String bad = c == null ? "no world or point" : refused(c);
                if (bad != null) {
                    refuse(bad);
                    c = null;
                }
            }
            if (c == null) {
                if (attempt >= attempts) {
                    plugin.getLogger().info("No place for " + kind.id + " after " + attempt + " attempts, refused: " + reasons);
                    done.accept(null, null);
                } else {
                    plugin.sched().globalLater(this::next, 2L);
                }
                return;
            }
            Candidate chosen = c;
            near = Math.min(reach, radius + (c.fixed ? 1 : Math.max(1, plugin.getConfig().getInt("place.building-distance"))));
            // The chunk in the middle first: most candidates are refused by it.
            load(c, Place.chunks(c.x, c.z, 0), () -> plugin.work(() -> {
                int y = column(chosen.world, chosen.x, chosen.z);
                String bad = chosen.fixed ? null : middle(chosen, y);
                step(chosen, bad, () -> load(chosen, Place.chunks(chosen.x, chosen.z, near), () -> plugin.work(() -> foot(chosen, chosen.y != null ? chosen.y : y))));
            }));
        }

        /** Back to the global thread: go on or take the next candidate. */
        private void step(Candidate c, String bad, Runnable go) {
            plugin.sched().global(() -> {
                if (bad != null) {
                    giveUp(c, bad);
                } else if (!wanted.getAsBoolean()) {
                    release(c.world, held);
                } else {
                    go.run();
                }
            });
        }

        private void giveUp(Candidate c, String reason) {
            release(c.world, held);
            refuse(reason);
            plugin.sched().globalLater(this::next, 3L);
        }

        private void refuse(String reason) {
            attempt++;
            reasons.merge(reason, 1, Integer::sum);
        }

        private boolean generate(Candidate c) {
            String mode = plugin.getConfig().getString("place.generate-chunks");
            return c.fixed || (mode.equalsIgnoreCase("auto") ? plugin.chunks().background() : Boolean.parseBoolean(mode));
        }

        /** Some chunks at a time, each with a snapshot and the list of its containers; then on the global thread. */
        private void load(Candidate c, List<int[]> chunks, Runnable then) {
            new Loading(c, chunks, then).more();
        }

        /** Global thread, except for the answers of the loader. */
        private final class Loading {
            final Candidate c;
            final Runnable then;
            final Iterator<int[]> left;
            final int window = plugin.chunks().background() ? 4 : 1;
            int running;
            String bad;

            Loading(Candidate c, List<int[]> chunks, Runnable then) {
                this.c = c;
                this.then = then;
                List<int[]> todo = new ArrayList<>(chunks);
                todo.removeIf(k -> held.stream().anyMatch(h -> h[0] == k[0] && h[1] == k[1]));
                left = todo.iterator();
            }

            void more() {
                while (bad == null && running < window && left.hasNext()) {
                    running++;
                    one(left.next());
                }
                if (running > 0) {
                    return;
                }
                if (bad != null) {
                    giveUp(c, bad);
                } else {
                    step(c, null, then);
                }
            }

            private void one(int[] k) {
                plugin.chunks().load(c.world, k[0], k[1], generate(c), ok -> {
                    ChunkSnapshot shot = null;
                    List<int[]> found = new ArrayList<>();
                    boolean[] crater = {false};
                    if (ok) {
                        try {
                            Chunk chunk = c.world.getChunkAt(k[0], k[1]);
                            crater[0] = plugin.mountains().crater(chunk);
                            shot = chunk.getChunkSnapshot(true, false, false);
                            for (BlockState t : chunk.getTileEntities()) {
                                found.add(new int[] {t.getX(), t.getY(), t.getZ()});
                            }
                        } catch (RuntimeException | LinkageError e) {
                            plugin.trouble("Looking at a chunk", e);
                            shot = null;
                        }
                    }
                    ChunkSnapshot got = shot;
                    plugin.sched().global(() -> {
                        running--;
                        if (ok) {
                            held.add(k);
                        }
                        if (got == null) {
                            bad = ok ? "error" : "chunk is not generated";
                        } else if (crater[0]) {
                            bad = "a crater of MeteorFy is still there";
                        } else {
                            snapshots.put(key(k[0], k[1]), got);
                            tiles.addAll(found);
                        }
                        more();
                    });
                });
            }
        }

        // ---- looking at snapshots, own thread ------------------------------------------

        private Material type(World w, int x, int y, int z) {
            ChunkSnapshot s = snapshots.get(key(x >> 4, z >> 4));
            return s == null ? Material.BEDROCK : s.getBlockType(x & 15, y, z & 15);
        }

        /** Ground of a column, or NO_GROUND. */
        private int column(World w, int x, int z) {
            ChunkSnapshot s = snapshots.get(key(x >> 4, z >> 4));
            if (s == null) {
                return Place.NO_GROUND;
            }
            int low = Ground.minHeight(w);
            int y;
            if (w.getEnvironment() == World.Environment.NETHER) { // under the roof: the first air pocket and its floor
                y = 110;
                while (y > low && !s.getBlockType(x & 15, y, z & 15).isAir()) {
                    y--;
                }
            } else {
                y = Math.min(w.getMaxHeight() - 1, s.getHighestBlockYAt(x & 15, z & 15) + 1);
            }
            while (y > low && Ground.overGround(s.getBlockType(x & 15, y, z & 15))) {
                y--;
            }
            return y <= low ? Place.NO_GROUND : y;
        }

        private int[][] heights;

        /** Quick look at the middle and the edges of its chunk. */
        private String middle(Candidate c, int y) {
            if (y == Place.NO_GROUND) {
                return "no ground";
            }
            Material m = type(c.world, c.x, y, c.z);
            if (!ground.surface(m)) {
                return m == Material.WATER || m == Material.LAVA ? "liquid" : "surface";
            }
            int bx = c.x >> 4 << 4;
            int bz = c.z >> 4 << 4;
            for (int i = 0; i < 4; i++) {
                int e = column(c.world, bx + (i & 1) * 15, bz + (i >> 1) * 15);
                if (e == Place.NO_GROUND || Math.abs(e - y) > ground.slope) {
                    return "slope";
                }
            }
            return null;
        }

        /** Under and around the mountain: natural, even ground and no buildings. Then the rest of the zone. */
        private void foot(Candidate c, int y) {
            World w = c.world;
            int low = Ground.minHeight(w);
            String bad = y == Place.NO_GROUND ? "no ground" : y + spec.height() + 4 >= w.getMaxHeight() ? "height" : null;
            int rough = 0;
            int columns = 0;
            for (int dx = -near; dx <= near && bad == null && !c.fixed; dx++) {
                for (int dz = -near; dz <= near && bad == null; dz++) {
                    double far = Math.hypot(dx, dz);
                    if (far > near) {
                        continue;
                    }
                    int g = column(w, c.x + dx, c.z + dz);
                    if (far <= radius) {
                        Material m = g == Place.NO_GROUND ? Material.AIR : type(w, c.x + dx, g, c.z + dz);
                        bad = g == Place.NO_GROUND ? "no ground" : ground.surface(m) ? null : m == Material.WATER || m == Material.LAVA ? "liquid" : "surface";
                        columns++;
                        rough += Math.abs(g - y) > ground.slope ? 1 : 0;
                    }
                    int to = Math.min(w.getMaxHeight() - 1, y + spec.height() + 2);
                    for (int by = Math.max(low, (g == Place.NO_GROUND ? y : g) - ROOTS); by <= to && bad == null; by++) {
                        bad = ground.forbidden(type(w, c.x + dx, by, c.z + dz)) ? "building" : null;
                    }
                }
            }
            if (bad == null && rough > columns / 25) { // a few steep columns are fine: the mountain covers them
                bad = "slope";
            }
            for (int[] t : tiles) {
                if (bad == null && Math.hypot(t[0] - c.x, t[2] - c.z) <= near && t[1] >= y - ground.slope - ROOTS && t[1] <= y + spec.height() + 4) {
                    bad = "container";
                }
            }
            step(c, bad, () -> load(c, Place.chunks(c.x, c.z, reach), () -> plugin.work(() -> {
                heights = new int[reach * 2 + 1][reach * 2 + 1];
                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        heights[dx + reach][dz + reach] = column(w, c.x + dx, c.z + dz);
                    }
                }
                step(c, null, () -> last(c, y));
            })));
        }

        /** Paintings are entities: only the thread of the place can look for them. */
        private void last(Candidate c, int y) {
            Place p = new Place(c.world, c.x, y, c.z, c.fixed, radius, reach, heights);
            p.attempts = attempt + 1;
            plugin.sched().regionLater(p.at(0), () -> {
                BoundingBox box = new BoundingBox(c.x - near, y - ground.slope - ROOTS, c.z - near, c.x + near + 1, y + spec.height() + 4, c.z + near + 1);
                boolean hanging = false;
                for (Entity e : c.world.getNearbyEntities(box)) {
                    hanging |= e instanceof Hanging || e instanceof LeashHitch;
                }
                step(c, hanging ? "painting or frame" : null, () -> {
                    p.held.addAll(held);
                    done.accept(p, spec);
                });
            }, 1L);
        }

        // ---- candidates ----------------------------------------------------------------

        private Candidate candidate() {
            Random random = ThreadLocalRandom.current();
            if (request.at != null) {
                Location l = request.at;
                if (exact()) {
                    return new Candidate(l.getWorld(), l.getBlockX(), Double.isNaN(l.getY()) ? null : (Integer) l.getBlockY(), l.getBlockZ(), true);
                }
                double angle = random.nextDouble() * Math.PI * 2;
                double far = Math.sqrt(random.nextDouble()) * request.around;
                return new Candidate(l.getWorld(), (int) Math.floor(l.getX() + Math.cos(angle) * far), null, (int) Math.floor(l.getZ() + Math.sin(angle) * far), false);
            }
            String mode = mode();
            List<Location> points = plugin.points().usable();
            if (!points.isEmpty() && (mode.equals("points") || mode.equals("mixed") && random.nextBoolean())) {
                Location p = points.get(random.nextInt(points.size()));
                return new Candidate(p.getWorld(), p.getBlockX(), p.getBlockY(), p.getBlockZ(), true);
            }
            List<World> loaded = worlds();
            if (mode.equals("points") || loaded.isEmpty()) {
                return null;
            }
            World w = loaded.get(random.nextInt(loaded.size()));
            ConfigurationSection s = plugin.getConfig().getConfigurationSection("place.worlds." + w.getName());
            Location spawn = w.getSpawnLocation();
            boolean own = s != null && (s.isSet("x") || s.isSet("z"));
            double max = Math.max(1, s == null ? 1000 : s.getDouble("radius", 1000));
            double min = Math.max(0, Math.min(max, s == null ? 150 : s.getDouble("min-radius", 150)));
            double far = Math.sqrt(min * min + random.nextDouble() * (max * max - min * min));
            double angle = random.nextDouble() * Math.PI * 2;
            return new Candidate(w, (int) Math.floor((own ? s.getDouble("x") : spawn.getX()) + Math.cos(angle) * far), null,
                    (int) Math.floor((own ? s.getDouble("z") : spawn.getZ()) + Math.sin(angle) * far), false);
        }

        /** What can be told without loading a chunk. */
        private String refused(Candidate c) {
            WorldBorder border = c.world.getWorldBorder();
            double half = border.getSize() / 2 - reach - 2;
            Location center = border.getCenter();
            if (Math.abs(c.x - center.getX()) > half || Math.abs(c.z - center.getZ()) > half) {
                return "world border";
            }
            if (plugin.mountains().busy(c.world, c.x, c.z, reach)) {
                return "the land of an earlier event is not repaired yet";
            }
            if (c.fixed || !plugin.getConfig().getBoolean("place.avoid-claims")) {
                return null;
            }
            int low = Ground.minHeight(c.world);
            String owner = plugin.lands().owner(c.world, c.x - reach, low, c.z - reach, c.x + reach, c.world.getMaxHeight() - 1, c.z + reach);
            return owner == null ? null : "land of " + owner;
        }
    }
}
