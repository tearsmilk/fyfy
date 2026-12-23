package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.util.Sched;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Places the blocks of a mine a few thousand per tick. The box is cut along chunk
 * borders: on Folia every piece runs on the region that owns its chunk, elsewhere
 * the pieces go one after another so big mines do not freeze the server.
 */
public final class Filler {

    private static final int PARALLEL = 4;

    private volatile boolean stopped;
    private final Sched sched;
    private final World world;
    private final Cuboid box;
    private final MineType type;
    private final Set<Material> ours;
    private final int perTick;
    private final long seed = new Random().nextLong();
    private final AtomicInteger placed = new AtomicInteger();
    private final AtomicInteger open = new AtomicInteger();
    private final IntConsumer done;
    private final BooleanSupplier wanted;
    private final Deque<Piece> waiting = new ConcurrentLinkedDeque<>();

    /**
     * @param ours blocks a lumber mine may replace or clear; everything else on its area is scenery
     * @param wanted asked before every step; false stops the work and reports -1
     */
    public Filler(Sched sched, World world, Cuboid box, MineType type, Set<Material> ours, int perTick,
                  BooleanSupplier wanted, IntConsumer done) {
        this.sched = sched;
        this.world = world;
        this.box = box;
        this.type = type;
        this.ours = ours;
        this.perTick = Math.max(200, perTick);
        this.wanted = wanted;
        this.done = done;
    }

    private final class Piece {
        final int x1;
        final int z1;
        final int x2;
        final int z2;
        final Random random = new Random();
        int x;
        int y;
        int z;

        Piece(int cx, int cz) {
            x1 = Math.max(box.minX, cx << 4);
            z1 = Math.max(box.minZ, cz << 4);
            x2 = Math.min(box.maxX, (cx << 4) + 15);
            z2 = Math.min(box.maxZ, (cz << 4) + 15);
            x = x1;
            y = box.minY;
            z = z1;
        }

        Location at() {
            return new Location(world, x1, box.minY, z1);
        }

        /** @return how much of the budget was used; the piece is finished when y is above the box */
        int run(int budget) {
            int used = 0;
            while (y <= box.maxY && used < budget) {
                used++;
                place(x, y, z, random);
                if (++z > z2) {
                    z = z1;
                    if (++x > x2) {
                        x = x1;
                        y++;
                    }
                }
            }
            return used;
        }

        boolean finished() {
            return y > box.maxY;
        }
    }

    public void start() {
        Deque<Piece> all = new ArrayDeque<>();
        for (int cx = box.minX >> 4; cx <= box.maxX >> 4; cx++) {
            for (int cz = box.minZ >> 4; cz <= box.maxZ >> 4; cz++) {
                all.add(new Piece(cx, cz));
            }
        }
        if (sched.isFolia()) {
            // A few chunks at a time: neighbouring chunks usually share one region thread.
            waiting.addAll(all);
            int lanes = Math.min(PARALLEL, all.size());
            open.set(lanes);
            for (int i = 0; i < lanes; i++) {
                next(new ArrayDeque<>(Collections.singleton(waiting.poll())));
            }
        } else {
            open.set(1);
            next(all);
        }
    }

    private void next(Deque<Piece> pieces) {
        sched.regionLater(pieces.peek().at(), () -> {
            if (!wanted.getAsBoolean()) {
                stopped = true;
                pieces.clear();
                waiting.clear();
            }
            int budget = stopped ? 0 : sched.isFolia() ? Math.max(200, perTick / PARALLEL) : perTick;
            while (budget > 0 && !pieces.isEmpty()) {
                try {
                    budget -= pieces.peek().run(budget);
                } catch (RuntimeException e) { // a broken chunk must not leave the mine locked for ever
                    java.util.logging.Logger.getLogger("MinesFy").log(java.util.logging.Level.WARNING, "Could not fill a part of a mine", e);
                    pieces.poll();
                    break;
                }
                if (pieces.peek().finished()) {
                    pieces.poll();
                }
            }
            Piece more = pieces.isEmpty() ? waiting.poll() : null;
            if (more != null) {
                pieces.add(more);
            }
            if (!pieces.isEmpty()) {
                next(pieces);
            } else if (open.decrementAndGet() == 0) {
                done.accept(stopped ? -1 : placed.get());
            }
        }, 1L);
    }

    private void place(int x, int y, int z, Random random) {
        Block block = world.getBlockAt(x, y, z);
        if (!type.lumber) {
            set(block, type.pick(random));
            if (block.getType() != Material.AIR) {
                placed.incrementAndGet();
            }
            return;
        }
        boolean mine = ours.contains(block.getType());
        if (!mine && !block.getType().name().endsWith("AIR")) {
            return;
        }
        if (y - box.minY < trunk(x, z)) {
            set(block, type.pick(random));
            placed.incrementAndGet();
        } else if (mine) {
            block.setType(Material.AIR, false);
        }
    }

    private static void set(Block block, BlockData data) {
        if (!block.getBlockData().equals(data)) {
            block.setBlockData(data, false);
        }
    }

    /**
     * Height of the trunk in this column, 0 when there is none. The area is a grid of
     * spacing x spacing cells with at most one trunk each. It is computed from the
     * seed, so pieces on different threads agree without talking to each other.
     */
    private int trunk(int x, int z) {
        int cx = Math.floorDiv(x, type.spacing);
        int cz = Math.floorDiv(z, type.spacing);
        Random r = new Random(seed ^ cx * 341873128712L ^ cz * 132897987541L);
        r.nextInt();
        if (r.nextDouble() * 100D >= type.density) {
            return 0;
        }
        int tx = cx * type.spacing + r.nextInt(type.spacing);
        int tz = cz * type.spacing + r.nextInt(type.spacing);
        return tx == x && tz == z ? type.minHeight + r.nextInt(type.maxHeight - type.minHeight + 1) : 0;
    }
}
