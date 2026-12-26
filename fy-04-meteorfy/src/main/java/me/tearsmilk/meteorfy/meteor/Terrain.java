package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.util.Sched;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.LeashHitch;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Decides whether a meteorite may change the blocks of a place. Runs on the thread that owns them. */
public final class Terrain {

    /** The reason of a refusal that the command explains. */
    static final String MOUNTAIN = "volcano mountain";

    private final NamespacedKey[] mountains = {foreign("eventyfy"), foreign("volcanofy")};
    private final List<String> surfaces = new ArrayList<>();
    private final List<String> forbidden = new ArrayList<>();
    private final int slope;
    private final Map<Material, Boolean> surfaceCache = new ConcurrentHashMap<>();
    private final Map<Material, Boolean> forbiddenCache = new ConcurrentHashMap<>();

    public Terrain(ConfigurationSection landing) {
        landing.getStringList("surfaces").forEach(s -> surfaces.add(s.toUpperCase(Locale.ROOT)));
        landing.getStringList("never-touch").forEach(s -> forbidden.add(s.toUpperCase(Locale.ROOT)));
        slope = Math.max(0, Math.min(5, landing.getInt("max-slope", 3)));
    }

    @SuppressWarnings("deprecation") // the other plugin need not be there
    private static NamespacedKey foreign(String plugin) {
        return new NamespacedKey(plugin, "mountain");
    }

    /**
     * Whether a volcano of our event plugin stands in this chunk. It puts back the land it found, as we do,
     * so of two events in one place blocks of the first would stay for ever.
     */
    boolean mountain(World world, int cx, int cz) {
        for (NamespacedKey key : mountains) {
            if (world.getChunkAt(cx, cz).getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                return true;
            }
        }
        return false;
    }

    /** "*TERRACOTTA" and "PETRIFIED*" match by a part, a plain name matches exactly. */
    static boolean matches(List<String> patterns, String name) {
        for (String p : patterns) {
            boolean start = p.startsWith("*");
            boolean end = p.endsWith("*") && p.length() > 1;
            String core = p.substring(start ? 1 : 0, p.length() - (end ? 1 : 0));
            if (start && end ? name.contains(core) : start ? name.endsWith(core) : end ? name.startsWith(core) : name.equals(core)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSurface(Material m) {
        return surfaceCache.computeIfAbsent(m, k -> matches(surfaces, k.name()));
    }

    private boolean isForbidden(Material m) {
        return forbiddenCache.computeIfAbsent(m, k -> matches(forbidden, k.name()));
    }

    /** Height of the ground, looking through snow and plants, or null when there is none. */
    public Integer ground(World world, int x, int z) {
        Block b;
        if (world.getEnvironment() == World.Environment.NETHER) {
            b = world.getBlockAt(x, 110, z); // below the bedrock roof: the first air pocket and its floor
            while (b.getY() > 5 && !b.getType().isAir()) {
                b = b.getRelative(BlockFace.DOWN);
            }
            while (b.getY() > 5 && b.getType().isAir()) {
                b = b.getRelative(BlockFace.DOWN);
            }
        } else {
            b = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        }
        for (int i = 0; i < 4 && (b.isEmpty() || !b.getType().isSolid() && !b.isLiquid() || b.getType() == Material.SNOW
                || b.getType().name().endsWith("_LEAVES")); i++) {
            b = b.getRelative(BlockFace.DOWN);
        }
        return b.isEmpty() ? null : b.getY();
    }

    /** The block somebody stands on, also under a roof; the surface of the column for one who flies high. */
    public Integer floor(Location at) {
        Block b = at.getBlock();
        for (int i = 0; i < 5; i++) {
            if (!b.isPassable()) {
                return b.getY();
            }
            b = b.getRelative(BlockFace.DOWN);
        }
        return ground(at.getWorld(), at.getBlockX(), at.getBlockZ());
    }

    /** Quick look at the middle column. @return the reason of a refusal, or null */
    public String surface(World world, int x, Integer y, int z) {
        if (y == null) {
            return "no ground";
        }
        Material m = world.getBlockAt(x, y, z).getType();
        return isSurface(m) ? null : m == Material.WATER || m == Material.LAVA ? "liquid" : "surface";
    }

    /** Thin snow counts as solid in some versions, here it lies on the ground like a plant. */
    static boolean solid(Material m) {
        return m.isSolid() && m != Material.SNOW;
    }

    /**
     * Whether a flying piece may lie on or next to this block.
     *
     * @param above the block is over the ground: only air and plants
     */
    boolean free(Block b, boolean above) {
        Material m = b.getType();
        if (m.isAir()) {
            return true;
        }
        if (isForbidden(m) || b.isLiquid()) {
            return false;
        }
        if (solid(m)) {
            return !above && !(b.getState() instanceof TileState) && (!m.hasGravity() || b.getRelative(BlockFace.DOWN).getType().isSolid());
        }
        BlockData data = b.getBlockData();
        return !(data instanceof Waterlogged && ((Waterlogged) data).isWaterlogged());
    }

    /** A deep crater hides a steeper place, so the allowed difference grows with it. */
    public boolean level(Integer a, Integer b, Form form) {
        return a != null && b != null && Math.abs(a - b) <= Math.max(slope, Math.round(slope * form.depth / 3f));
    }

    /** Look at some columns of one chunk, before the others are loaded. @return the reason of a refusal, or null */
    public String quick(World w, int x, int y, int z, Form form, int cx, int cz) {
        for (int bx = (cx << 4) + 1; bx < (cx << 4) + 16; bx += 3) {
            for (int bz = (cz << 4) + 1; bz < (cz << 4) + 16; bz += 3) {
                if (within(bx - x, bz - z, form.bowl)) {
                    Integer ground = ground(w, bx, bz);
                    String bad = surface(w, bx, ground, bz);
                    if (bad != null || !level(ground, y, form)) {
                        return bad != null ? bad : "slope";
                    }
                }
            }
        }
        return null;
    }

    private static boolean within(int dx, int dz, int radius) {
        return dx * dx + dz * dz <= (radius + 0.5) * (radius + 0.5);
    }

    /** Full check of everything the meteorite would touch, over several ticks. The result is the reason of a refusal, or null. */
    public void check(Site s, Sched sched, Consumer<String> done) {
        int bowl = s.form.bowl + 1;
        int[] next = {-bowl - 1};
        sched.steps(s.at(0), () -> {
            String bad;
            try {
                if (next[0] < -bowl) {
                    bad = ground(s);
                    next[0]++;
                } else {
                    bad = null;
                    for (int i = 0; i < 8 && next[0] <= bowl && bad == null; i++) {
                        bad = slice(s, s.x + next[0]++);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                Bukkit.getLogger().log(Level.WARNING, "[MeteorFy] Could not check a place", e);
                bad = "error";
            }
            if (bad != null || next[0] > bowl) {
                done.accept(bad);
                return false;
            }
            return true;
        });
    }

    private String ground(Site s) {
        World w = s.world;
        int bowl = s.form.bowl;
        if (!s.fixed) {
            for (int x = s.x - bowl; x <= s.x + bowl; x++) {
                for (int z = s.z - bowl; z <= s.z + bowl; z++) {
                    if (!within(x - s.x, z - s.z, bowl)) {
                        continue;
                    }
                    Integer y = ground(w, x, z);
                    String bad = surface(w, x, y, z);
                    if (bad != null) {
                        return bad;
                    }
                    if (!level(y, s.y, s.form)) {
                        return "slope";
                    }
                }
            }
        }
        return things(s);
    }

    /** What must never be buried, whatever happened since the full check. */
    public String things(Site s) {
        World w = s.world;
        for (int[] c : s.chunks()) {
            if (mountain(w, c[0], c[1])) {
                return MOUNTAIN;
            }
            for (BlockState tile : w.getChunkAt(c[0], c[1]).getTileEntities()) {
                if (s.contains(tile.getBlock())) {
                    return "container"; // chests, signs, spawners, beds...: never touched
                }
            }
        }
        for (Entity e : w.getNearbyEntities(s.box())) {
            if (e instanceof Hanging || e instanceof LeashHitch) {
                return "painting or frame"; // would fall off with the wall
            }
        }
        return null;
    }

    private String slice(Site s, int x) {
        World w = s.world;
        int bowl = s.form.bowl + 1;
        for (int z = s.z - bowl; z <= s.z + bowl; z++) {
            if (within(x - s.x, z - s.z, bowl)) {
                for (int y = s.minY(); y <= s.maxY(); y++) {
                    Block b = w.getBlockAt(x, y, z);
                    Material m = b.getType();
                    if (m.isAir()) {
                        continue;
                    }
                    if (isForbidden(m)) {
                        return "protected block";
                    }
                    if (b.isLiquid()) {
                        return "liquid";
                    }
                    if (!m.isSolid() || m.name().endsWith("_LEAVES") || m.name().contains("SEAGRASS") || m.name().contains("KELP")) {
                        BlockData data = b.getBlockData();
                        if (data instanceof Waterlogged && ((Waterlogged) data).isWaterlogged()) {
                            return "liquid";
                        }
                    }
                    if (m.hasGravity()) {
                        Material under = b.getRelative(BlockFace.DOWN).getType();
                        if (!under.isSolid()) {
                            return "hanging sand"; // would fall as soon as it is put back
                        }
                    }
                }
            }
        }
        return null;
    }
}
