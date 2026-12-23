package me.tearsmilk.volcanofy.terrain;

import me.tearsmilk.volcanofy.event.Ground;
import me.tearsmilk.volcanofy.event.Place;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.LeashHitch;
import org.bukkit.util.BoundingBox;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Copies of the chunks of a place. Filled chunk by chunk on the thread that owns them, then read on any thread. */
final class LandScan implements Land {

    private static final int UP = 90;
    private static final int DOWN = 40;

    private final Place place;
    private final Ground rules;
    private final int floor;
    private final int ceiling;
    private final Map<Long, ChunkSnapshot> chunks = new HashMap<>();
    /** Containers, signs, spawners, pictures and what they hang on. */
    private final Set<Long> kept = new HashSet<>();
    private final Map<Material, Kind> kinds = new HashMap<>();

    LandScan(Place place, Ground rules) {
        this.place = place;
        this.rules = rules;
        this.floor = Math.max(Ground.minHeight(place.world), place.y - DOWN);
        this.ceiling = Math.min(place.world.getMaxHeight() - 1, place.y + UP);
    }

    static long key(int x, int y, int z) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFF;
    }

    void take(Chunk chunk) {
        for (BlockState tile : chunk.getTileEntities()) {
            kept.add(key(tile.getX(), tile.getY(), tile.getZ()));
        }
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Hanging || e instanceof LeashHitch) {
                BoundingBox b = e.getBoundingBox();
                for (int x = (int) Math.floor(b.getMinX()); x <= Math.floor(b.getMaxX()); x++) {
                    for (int y = (int) Math.floor(b.getMinY()); y <= Math.floor(b.getMaxY()); y++) {
                        for (int z = (int) Math.floor(b.getMinZ()); z <= Math.floor(b.getMaxZ()); z++) {
                            kept.add(key(x, y, z));
                            if (e instanceof Hanging) {
                                BlockFace wall = ((Hanging) e).getAttachedFace();
                                kept.add(key(x + wall.getModX(), y + wall.getModY(), z + wall.getModZ()));
                            }
                        }
                    }
                }
            }
        }
        chunks.put(LandJournal.chunk(chunk.getX(), chunk.getZ()), chunk.getChunkSnapshot(true, false, false));
    }

    /** The complete state of a block as text. */
    String state(int x, int y, int z) {
        return chunks.get(LandJournal.chunk(x >> 4, z >> 4)).getBlockData(x & 15, y, z & 15).getAsString();
    }

    private Material type(int x, int y, int z) {
        ChunkSnapshot c = chunks.get(LandJournal.chunk(x >> 4, z >> 4));
        return c == null || y > ceiling || y < floor ? Material.AIR : c.getBlockType(x & 15, y, z & 15);
    }

    private Kind world(int x, int y, int z) {
        if (kept.contains(key(x, y, z))) {
            return Kind.KEEP;
        }
        return kinds.computeIfAbsent(type(x, y, z), this::kind);
    }

    private Kind kind(Material m) {
        String n = m.name();
        if (m.isAir()) {
            return Kind.AIR;
        }
        if (m == Material.WATER || m == Material.LAVA || n.equals("BUBBLE_COLUMN") || n.contains("SEAGRASS") || n.contains("KELP")) {
            return Kind.LIQUID;
        }
        if (n.equals("BEDROCK") || n.contains("PORTAL") || n.equals("BARRIER") || n.equals("LIGHT") || rules.forbidden(m)) {
            return Kind.KEEP;
        }
        if (Ground.overGround(m)) {
            return Kind.PLANT;
        }
        if (m.isOccluding() || n.endsWith("ICE") || n.endsWith("_PATH") || n.equals("FARMLAND") || n.equals("SOUL_SAND") || n.equals("MUD")
                || n.equals("MAGMA_BLOCK") || n.equals("GLOWSTONE") || n.startsWith("SCULK") && m.isSolid()) {
            return Kind.SOLID;
        }
        return Kind.KEEP; // slabs, fences, glass, rails: somebody has built this
    }

    @Override
    public Kind at(int dx, int dy, int dz) {
        return world(place.x + dx, place.y + dy, place.z + dz);
    }

    @Override
    public int ground(int dx, int dz) {
        int x = place.x + dx;
        int z = place.z + dz;
        if (!chunks.containsKey(LandJournal.chunk(x >> 4, z >> 4))) {
            return NO_GROUND;
        }
        int y = place.groundAt(x, z);
        if (y == Place.NO_GROUND) {
            y = place.y;
            while (y < ceiling && world(x, y, z) == Kind.SOLID) {
                y++;
            }
        } else {
            while (y < ceiling && y < place.groundAt(x, z) + 3 && world(x, y + 1, z) == Kind.SOLID) {
                y++; // a little higher than at the time of the search
            }
        }
        while (y > floor && world(x, y, z) != Kind.SOLID) {
            y--;
        }
        return y <= floor ? NO_GROUND : y - place.y;
    }

    @Override
    public int top(int dx, int dz) {
        int x = place.x + dx;
        int z = place.z + dz;
        int g = ground(dx, dz) + place.y;
        int top = g;
        for (int y = g + 1; y <= Math.min(ceiling, g + 60); y++) {
            Kind k = world(x, y, z);
            if (k == Kind.SOLID) {
                break; // the roof of a cave
            }
            if (k != Kind.AIR) {
                top = y;
            }
        }
        return top - place.y;
    }
}
