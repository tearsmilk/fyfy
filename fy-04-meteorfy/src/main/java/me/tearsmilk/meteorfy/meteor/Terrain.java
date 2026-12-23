package me.tearsmilk.meteorfy.meteor;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Decides whether a meteorite may change the blocks of a place. Runs on the thread that owns them. */
public final class Terrain {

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

    public boolean level(Integer a, Integer b) {
        return a != null && b != null && Math.abs(a - b) <= slope;
    }

    /** Full check of everything the meteorite would touch. @return the reason of a refusal, or null */
    public String check(Site s) {
        World w = s.world;
        int bowl = s.form.bowl;
        if (!s.fixed) {
            for (int x = s.x - bowl; x <= s.x + bowl; x++) {
                for (int z = s.z - bowl; z <= s.z + bowl; z++) {
                    Integer y = ground(w, x, z);
                    String bad = surface(w, x, y, z);
                    if (bad != null) {
                        return bad;
                    }
                    if (!level(y, s.y)) {
                        return "slope";
                    }
                }
            }
        }
        for (int[] c : s.chunks()) {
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
        for (int x = s.x - bowl - 1; x <= s.x + bowl + 1; x++) {
            for (int z = s.z - bowl - 1; z <= s.z + bowl + 1; z++) {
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
