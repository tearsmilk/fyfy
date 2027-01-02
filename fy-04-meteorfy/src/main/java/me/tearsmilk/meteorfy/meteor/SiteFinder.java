package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Looks for a landing place: one random candidate at a time, its chunks one after
 * another, the next candidate a few ticks later.
 */
public final class SiteFinder {

    private static final class Candidate {
        final World world;
        final int x;
        final int z;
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

    private final MeteorFyPlugin plugin;
    /** Every place of the last search was refused because of a volcano. */
    private volatile boolean mountain;

    public SiteFinder(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param forced   a place given in a command, or null
     * @param wanted   asked between attempts; the search stops silently on false
     * @param done     gets the place with its chunks loaded and held, or null
     */
    public void find(MeteorType type, Location forced, BooleanSupplier wanted, Consumer<Site> done) {
        new Search(type, forced, wanted, done).next();
    }

    /** After a search without a place: whether a volcano is the only reason. */
    public boolean mountain() {
        return mountain;
    }

    /** Whether there is any place to look at: false when the worlds are not loaded or the points are missing. */
    public boolean possible() {
        String mode = plugin.getConfig().getString("landing.mode", "random");
        return !mode.equalsIgnoreCase("points") && !worlds().isEmpty()
                || !mode.equalsIgnoreCase("random") && !plugin.points().usable().isEmpty();
    }

    private List<World> worlds() {
        ConfigurationSection worlds = plugin.getConfig().getConfigurationSection("landing.worlds");
        List<World> loaded = new ArrayList<>();
        for (String name : worlds == null ? new ArrayList<String>() : new ArrayList<>(worlds.getKeys(false))) {
            World w = Bukkit.getWorld(name);
            if (w != null) {
                loaded.add(w);
            }
        }
        return loaded;
    }

    private final class Search {
        final MeteorType type;
        final Location forced;
        final BooleanSupplier wanted;
        final Consumer<Site> done;
        final Terrain terrain = plugin.terrain();
        final Map<String, Integer> reasons = new TreeMap<>();
        final int attempts;
        int attempt;
        Form form;

        Search(MeteorType type, Location forced, BooleanSupplier wanted, Consumer<Site> done) {
            this.type = type;
            this.forced = forced;
            this.wanted = wanted;
            this.done = done;
            this.attempts = forced != null ? 3 : Math.max(1, plugin.getConfig().getInt("landing.attempts", 100));
        }

        void next() {
            if (!wanted.getAsBoolean()) {
                return;
            }
            int size = wantedSize();
            if (form == null || form.size > size) {
                plugin.sched().async(() -> { // a big one takes some time to calculate
                    Form made = Form.of(type, size, plugin.getConfig().getBoolean("impact.break", true), new Random());
                    plugin.sched().global(() -> {
                        form = made;
                        next();
                    });
                });
                return;
            }
            Candidate c = null;
            // Places that are refused without loading anything cost nothing, so try several.
            for (int i = 0; i < 20 && c == null && attempt < attempts; i++) {
                c = candidate();
                String bad = c == null ? "no world or point" : refused(c);
                if (bad != null) {
                    refuse(bad);
                    c = null;
                }
            }
            if (c == null) {
                if (attempt >= attempts) {
                    plugin.getLogger().info("No landing place for " + type.id + " after " + attempt + " attempts, refused: " + reasons);
                    mountain = reasons.size() == 1 && reasons.containsKey(Terrain.MOUNTAIN);
                    done.accept(null);
                } else {
                    plugin.sched().globalLater(this::next, 2L);
                }
                return;
            }
            Candidate chosen = c;
            if (c.fixed) {
                load(c, 0, new ArrayList<>());
                return;
            }
            // The chunk in the middle first: most candidates are refused by it, and it may have a better column.
            int cx = c.x >> 4;
            int cz = c.z >> 4;
            plugin.chunks().load(c.world, cx, cz, generate(), ok -> {
                Candidate better = ok ? column(chosen) : null;
                if (better == null) {
                    if (ok) {
                        plugin.chunks().release(chosen.world, cx, cz);
                    }
                    refuse(ok ? "ground in the middle" : "chunk is not generated");
                    plugin.sched().globalLater(this::next, 3L);
                    return;
                }
                List<int[]> held = new ArrayList<>();
                held.add(new int[] {cx, cz});
                load(better, 1, held);
            });
        }

        /** Big ones do not fit everywhere: after a quarter of the attempts a smaller one is tried, then a small one. */
        private int wantedSize() {
            int step = Math.min(2, attempt * 4 / attempts);
            return Math.max(Math.min(2, type.size), (int) Math.round(type.size * (1 - step * 0.25)));
        }

        private boolean generate() {
            String mode = plugin.getConfig().getString("landing.generate-chunks", "auto");
            return mode.equalsIgnoreCase("auto") ? plugin.chunks().background() : Boolean.parseBoolean(mode);
        }

        /** The candidate itself or another column of its chunk whose surroundings look flat and natural. */
        private Candidate column(Candidate c) {
            Random random = ThreadLocalRandom.current();
            int baseX = c.x >> 4 << 4;
            int baseZ = c.z >> 4 << 4;
            int bowl = form.bowl;
            for (int i = 0; i < 12; i++) {
                int x = i == 0 ? c.x : baseX + random.nextInt(16);
                int z = i == 0 ? c.z : baseZ + random.nextInt(16);
                Integer y = terrain.ground(c.world, x, z);
                boolean good = terrain.surface(c.world, x, y, z) == null;
                for (int k = 0; k < 4 && good; k++) { // the edges of the bowl, as far as this chunk goes
                    int ex = Math.max(baseX, Math.min(baseX + 15, x + (k == 0 ? bowl : k == 1 ? -bowl : 0)));
                    int ez = Math.max(baseZ, Math.min(baseZ + 15, z + (k == 2 ? bowl : k == 3 ? -bowl : 0)));
                    Integer ey = terrain.ground(c.world, ex, ez);
                    good = terrain.surface(c.world, ex, ey, ez) == null && terrain.level(y, ey, form);
                }
                Candidate found = new Candidate(c.world, x, y, z, false);
                if (good && inside(found) && refused(found) == null) {
                    return found;
                }
            }
            return null;
        }

        private void refuse(String reason) {
            attempt++;
            reasons.merge(reason, 1, Integer::sum);
        }

        /** Load the chunks of the zone one by one, then check the whole zone. */
        private void load(Candidate c, int i, List<int[]> held) {
            int[][] chunks = Site.chunks(c.x, c.z, form.bowl + Form.MARGIN);
            if (i < chunks.length) {
                plugin.chunks().load(c.world, chunks[i][0], chunks[i][1], c.fixed || generate(), ok -> {
                    if (!ok) {
                        giveUp(c, held, "chunk is not generated");
                        return;
                    }
                    held.add(chunks[i]);
                    String bad = terrain.mountain(c.world, chunks[i][0], chunks[i][1]) ? Terrain.MOUNTAIN
                            : c.fixed ? null : terrain.quick(c.world, c.x, c.y, c.z, form, chunks[i][0], chunks[i][1]);
                    if (bad == null) {
                        load(c, i + 1, held);
                    } else {
                        giveUp(c, held, bad); // the other chunks need not be loaded
                    }
                });
                return;
            }
            // Folia: the last chunk may have come on the thread of another region
            plugin.sched().regionLater(new Location(c.world, c.x, 64, c.z), () -> {
                Integer y = c.y != null ? c.y : terrain.ground(c.world, c.x, c.z);
                Site site = y == null ? null : new Site(c.world, c.x, y, c.z, c.fixed, form);
                if (site == null || site.minY() < minHeight(site.world) + 1 || site.maxY() >= site.world.getMaxHeight()) {
                    giveUp(c, held, site == null ? "no ground" : "height");
                    return;
                }
                terrain.check(site, plugin.sched(), bad -> {
                    if (bad == null) {
                        site.attempts = attempt + 1;
                        site.held.addAll(held);
                        around(site, 0);
                    } else {
                        giveUp(c, held, bad);
                    }
                });
            }, 1L);
        }

        /** The place is good; now the chunks where only pieces may land. One that does not load just gets none. */
        private void around(Site site, int i) {
            int[][] chunks = Site.chunks(site.x, site.z, site.reach());
            for (; i < chunks.length; i++) {
                int[] c = chunks[i];
                if (site.held.stream().noneMatch(h -> h[0] == c[0] && h[1] == c[1])) {
                    int next = i + 1;
                    plugin.chunks().load(site.world, c[0], c[1], generate(), ok -> {
                        if (ok) {
                            site.held.add(c);
                        }
                        around(site, next);
                    });
                    return;
                }
            }
            done.accept(site);
        }

        private void giveUp(Candidate c, List<int[]> held, String reason) {
            for (int[] k : held) {
                plugin.chunks().release(c.world, k[0], k[1]);
            }
            refuse(reason);
            plugin.sched().globalLater(this::next, 3L);
        }

        private Candidate candidate() {
            Random random = ThreadLocalRandom.current();
            if (forced != null) {
                Integer y = Double.isNaN(forced.getY()) ? null : (Integer) forced.getBlockY();
                return new Candidate(forced.getWorld(), forced.getBlockX(), y, forced.getBlockZ(), true);
            }
            String mode = plugin.getConfig().getString("landing.mode", "random");
            List<Location> points = plugin.points().usable();
            if (!points.isEmpty() && (mode.equalsIgnoreCase("points") || mode.equalsIgnoreCase("mixed") && random.nextBoolean())) {
                Location p = points.get(random.nextInt(points.size()));
                return new Candidate(p.getWorld(), p.getBlockX(), p.getBlockY(), p.getBlockZ(), true);
            }
            if (mode.equalsIgnoreCase("points")) {
                return null;
            }
            List<World> loaded = worlds();
            if (loaded.isEmpty()) {
                return null;
            }
            World w = loaded.get(random.nextInt(loaded.size()));
            double[] area = area(w);
            double distance = Math.sqrt(area[2] * area[2] + random.nextDouble() * (area[3] * area[3] - area[2] * area[2]));
            double angle = random.nextDouble() * Math.PI * 2;
            return new Candidate(w, (int) Math.floor(area[0] + Math.cos(angle) * distance), null, (int) Math.floor(area[1] + Math.sin(angle) * distance), false);
        }

        /** {centre x, centre z, inner radius, outer radius} */
        private double[] area(World w) {
            ConfigurationSection s = plugin.getConfig().getConfigurationSection("landing.worlds." + w.getName());
            Location spawn = w.getSpawnLocation();
            boolean own = s != null && (s.isSet("x") || s.isSet("z"));
            double max = Math.max(1, s == null ? 1000 : s.getDouble("radius", 1000));
            double min = Math.max(0, Math.min(max, s == null ? 100 : s.getDouble("min-radius", 100)));
            return new double[] {own ? s.getDouble("x") : spawn.getX(), own ? s.getDouble("z") : spawn.getZ(), min, max};
        }

        private boolean inside(Candidate c) {
            double[] area = area(c.world);
            double d = Math.hypot(c.x - area[0], c.z - area[1]);
            return d >= area[2] && d <= area[3];
        }

        /** What can be told without loading a chunk. */
        private String refused(Candidate c) {
            WorldBorder border = c.world.getWorldBorder();
            double half = border.getSize() / 2 - form.bowl - Form.MARGIN - 2;
            Location center = border.getCenter();
            if (Math.abs(c.x - center.getX()) > half || Math.abs(c.z - center.getZ()) > half) {
                return "world border";
            }
            int r = form.bowl + Form.MARGIN + Pieces.reach(form.size);
            return !c.fixed && plugin.getConfig().getBoolean("landing.avoid-worldguard-regions", true)
                    && plugin.worldGuard().touchesRegion(c.world, c.x - r, minHeight(c.world), c.z - r, c.x + r, c.world.getMaxHeight() - 1, c.z + r)
                    ? "region" : null;
        }
    }

    private static int minHeight(World world) {
        try {
            return (Integer) World.class.getMethod("getMinHeight").invoke(world);
        } catch (ReflectiveOperationException e) {
            return 0; // before 1.17
        }
    }
}
