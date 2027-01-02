package me.tearsmilk.meteorfy.meteor;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

/** The pieces that break off at the impact, fly away and lie around the crater. */
public final class Pieces {

    /** The share of core blocks. */
    static final double CORE = 0.25;

    /** One piece where it will lie. */
    public static final class Piece {
        public final Location at;
        public final List<Cell> cells = new ArrayList<>();

        Piece(Location at) {
            this.at = at;
        }
    }

    private Pieces() {}

    /** Average blocks of one piece, for the money estimate. */
    static double average(int size) {
        double big = 1.1 + spread(size) / 2;
        return 6 * big * big * big;
    }

    public static int count(int size) {
        return size <= 1 ? 0 : Math.min(12, 2 + size);
    }

    /** By how much the radius of a piece varies. */
    private static double spread(int size) {
        return Math.min(1.3, size * 0.18) + Math.max(0, size - 7) * 0.07;
    }

    /** How far from the protected zone a piece can fly. */
    public static int reach(int size) {
        return size <= 1 ? 0 : Math.min(14, 4 + size);
    }

    /**
     * Find a place on natural ground around the crater for one of the pieces; a piece without one is
     * left out. Runs on the thread that owns the crater.
     *
     * @param usable  whether a column may be touched now: loaded, and on Folia owned by this thread
     * @param guarded the places of the pieces before, this one is added
     */
    static void plan(Site s, MeteorType t, Terrain terrain, Predicate<Location> usable, int i, double turn, List<Piece> out, Set<Long> guarded, Random r) {
        int count = count(s.form.size);
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = turn + Math.PI * 2 * (i + (r.nextDouble() - 0.5) * 0.8) / count;
            double away = s.radius() + 2 + r.nextDouble() * Math.max(0, reach(s.form.size) - 4);
            int x = s.x + (int) Math.round(Math.cos(angle) * away);
            int z = s.z + (int) Math.round(Math.sin(angle) * away);
            double big = 1.1 + r.nextDouble() * spread(s.form.size);
            Piece p = piece(s, t, terrain, usable, x, z, big, guarded, r);
            if (p != null) {
                out.add(p);
                break;
            }
        }
    }

    private static Piece piece(Site s, MeteorType t, Terrain terrain, Predicate<Location> usable, int x, int z, double big, Set<Long> guarded, Random r) {
        World w = s.world;
        int reach = (int) Math.ceil(big);
        int around = reach + 1;
        for (int cx = x - around >> 4; cx <= x + around >> 4; cx++) {
            for (int cz = z - around >> 4; cz <= z + around >> 4; cz++) {
                if (!usable.test(new Location(w, (cx << 4) + 8, s.y, (cz << 4) + 8))) {
                    return null;
                }
            }
        }
        if (!w.getWorldBorder().isInside(new Location(w, x + around, s.y, z + around)) || !w.getWorldBorder().isInside(new Location(w, x - around, s.y, z - around))) {
            return null;
        }
        Integer ground = ground(w, terrain, x, s.y, z);
        if (ground == null) {
            return null;
        }
        Set<Long> zone = new HashSet<>();
        for (int bx = x - around; bx <= x + around; bx++) {
            for (int bz = z - around; bz <= z + around; bz++) {
                Integer y = ground(w, terrain, bx, ground, bz);
                if (y == null || Math.abs(y - ground) > 1) {
                    return null;
                }
                for (int by = ground - reach - 1; by <= ground + reach + 3; by++) {
                    long key = Cell.key(bx, by, bz);
                    Block b = w.getBlockAt(bx, by, bz);
                    if (guarded.contains(key) || s.contains(b) || !terrain.free(b, by > y)) {
                        return null;
                    }
                    zone.add(key);
                }
            }
        }
        for (Entity e : w.getNearbyEntities(new Location(w, x + 0.5, ground + 1, z + 0.5), around + 1, reach + 3, around + 1)) {
            if (e instanceof Hanging) {
                return null;
            }
        }
        Piece p = new Piece(new Location(w, x + 0.5, ground + 1, z + 0.5));
        String air = Material.AIR.createBlockData().getAsString();
        long seed = r.nextLong();
        double middle = ground + big * 0.45;
        for (int bx = x - reach; bx <= x + reach; bx++) {
            for (int bz = z - reach; bz <= z + reach; bz++) {
                boolean covered = false;
                for (int by = ground - reach; by <= ground + reach + 3; by++) {
                    double d = Math.sqrt((bx - x) * (bx - x) + (by - middle) * (by - middle) + (bz - z) * (bz - z));
                    boolean rock = d <= big * (0.8 + 0.45 * Form.noise(seed, bx / 1.5, by / 1.5, bz / 1.5)) || bx == x && bz == z && by == ground + 1;
                    Block b = w.getBlockAt(bx, by, bz);
                    if (rock) {
                        covered = true;
                        boolean core = r.nextDouble() < CORE;
                        p.cells.add(late(bx, by, bz, (core ? t.core : t.shell).pick(r).createBlockData().getAsString(), core ? Cell.Kind.CORE : Cell.Kind.SHELL));
                    } else if (covered && !b.isEmpty() && !Terrain.solid(b.getType())) {
                        p.cells.add(late(bx, by, bz, air, Cell.Kind.AIR)); // the plant that stood here, both halves
                    }
                }
            }
        }
        guarded.addAll(zone);
        return p;
    }

    private static Cell late(int x, int y, int z, String placed, Cell.Kind kind) {
        Cell c = new Cell(x, y, z, placed, kind);
        c.late = true;
        return c;
    }

    /** The natural surface near this height with free space over it, or null. */
    private static Integer ground(World w, Terrain terrain, int x, int near, int z) {
        for (int y = near + 4; y >= near - 5; y--) {
            Block b = w.getBlockAt(x, y, z);
            if (Terrain.solid(b.getType())) {
                return terrain.surface(w, x, y, z) == null && !Terrain.solid(b.getRelative(BlockFace.UP).getType()) ? y : null;
            }
            if (b.isLiquid()) {
                return null;
            }
        }
        return null;
    }
}
