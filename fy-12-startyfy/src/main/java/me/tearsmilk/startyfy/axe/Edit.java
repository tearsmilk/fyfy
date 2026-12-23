package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/**
 * One action of a player: one or more {@link Work}s after each other, one undo file. Spreads the work over ticks,
 * chunk by chunk, each chunk on the thread that owns it.
 */
public final class Edit {

    /** Chunks that are loaded or worked on at the same time. */
    private static final int AT_ONCE = 6;
    /** While a thread of ours puts blocks, what falls out of old chests is no real thing. */
    static final ThreadLocal<Boolean> QUIET = ThreadLocal.withInitial(() -> false);

    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    public final String name;
    public final World world;
    private final StartyFyPlugin plugin;
    private final AxeModule axe;
    private final File file;
    private final UndoLog.Head head = new UndoLog.Head();
    /** Whether this player may change the block; null = everywhere. */
    private final Predicate<Location> allowed;
    private final long limit;
    private final boolean everyBlock;

    final AtomicLong changed = new AtomicLong();
    final AtomicLong refused = new AtomicLong();
    final AtomicLong done = new AtomicLong();
    volatile long total = 1;
    volatile boolean stop;
    volatile boolean overLimit;
    volatile boolean failed;
    /** Say nothing when nothing was changed (brushes, copies). */
    volatile boolean quiet;
    final long started = System.currentTimeMillis();
    private UndoLog.Writer writer; // writer thread only

    /** @param file for the undo log; made with the first changed block */
    Edit(AxeModule axe, StartyFyPlugin plugin, String name, World world, File file, Predicate<Location> allowed, long limit, boolean everyBlock) {
        this.axe = axe;
        this.plugin = plugin;
        this.name = name;
        this.world = world;
        this.file = file;
        this.allowed = allowed;
        this.limit = limit;
        this.everyBlock = everyBlock;
        head.world = world.getUID();
        head.worldName = world.getName();
        head.name = name;
        head.time = started;
    }

    /** @param then after the last chunk, on an unknown thread; also after a stop */
    void run(Work work, Runnable then) {
        List<int[]> chunks = work.chunks();
        total = Math.max(1, work.steps());
        done.set(0);
        if (chunks.isEmpty()) {
            then.run();
            return;
        }
        AtomicInteger next = new AtomicInteger();
        AtomicInteger left = new AtomicInteger(chunks.size());
        for (int i = 0; i < Math.min(AT_ONCE, chunks.size()); i++) {
            chunk(work, chunks, next, left, then);
        }
    }

    private void chunk(Work work, List<int[]> chunks, AtomicInteger next, AtomicInteger left, Runnable then) {
        int i = next.getAndIncrement();
        if (i >= chunks.size()) {
            return;
        }
        int cx = chunks.get(i)[0];
        int cz = chunks.get(i)[1];
        Runnable over = () -> {
            boolean last = left.decrementAndGet() == 0;
            int deep = DEPTH.get();
            if (deep < 20) { // loaded chunks answer at once, a long row of them would fill the stack
                DEPTH.set(deep + 1);
                try {
                    chunk(work, chunks, next, left, then);
                } finally {
                    DEPTH.set(deep);
                }
            } else {
                plugin.sched().global(() -> chunk(work, chunks, next, left, then));
            }
            if (last) {
                then.run();
            }
        };
        if (stop) { // go through the rest quickly, without deep calls
            int rest = 1;
            while (next.getAndIncrement() < chunks.size()) {
                rest++;
            }
            if (left.addAndGet(-rest) == 0) {
                then.run();
            }
            return;
        }
        axe.chunks().load(world, cx, cz, true, loaded -> {
            if (!loaded) {
                failed = true;
                over.run();
                return;
            }
            Hand hand = new Hand(cx, cz);
            Work.Part part;
            try {
                part = work.part(cx, cz);
            } catch (RuntimeException | LinkageError e) {
                trouble(e);
                part = c -> false;
            }
            slice(part, hand, () -> {
                axe.chunks().release(world, cx, cz);
                over.run();
            });
        });
    }

    private void trouble(Throwable e) {
        failed = true;
        stop = true;
        plugin.trouble("The axe stopped at " + name, e);
    }

    /** As much as fits into this tick; the rest next tick. */
    private void slice(Work.Part part, Hand hand, Runnable over) {
        long from = System.nanoTime();
        long until = from + axe.budget().left();
        boolean more = !stop;
        int n = 0;
        try {
            while (more && (n == 0 || System.nanoTime() < until)) {
                more = part.step(hand) && !stop;
                n++;
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            trouble(e);
            more = false;
        }
        axe.budget().spent(System.nanoTime() - from);
        done.addAndGet(n);
        hand.flush();
        if (more) {
            plugin.sched().regionLater(new Location(world, (hand.cx << 4) + 8, 64, (hand.cz << 4) + 8), () -> slice(part, hand, over), 1L);
        } else {
            over.run();
        }
    }

    /** Writer thread. */
    private void write(UndoLog.Piece p) {
        try {
            if (writer == null) {
                writer = new UndoLog.Writer(file, head);
            }
            writer.write(p);
        } catch (IOException e) {
            trouble(e);
        }
    }

    /** Closes the undo file. @param then on the writer thread, with the file or null when nothing was changed */
    void close(java.util.function.Consumer<File> then) {
        plugin.io(() -> {
            File made = writer == null ? null : file;
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException e) {
                    plugin.trouble("Undo file " + file, e);
                }
            }
            then.accept(made);
        });
    }

    /** The blocks of one chunk. */
    private final class Hand implements Cells {

        final int cx;
        final int cz;
        private final int min = ServerBlocks.minY(world);
        private final int max = world.getMaxHeight() - 1;
        private UndoLog.Piece piece;
        private int x;
        private int z;

        Hand(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        @Override
        public void column(int x, int z) {
            this.x = x;
            this.z = z;
        }

        @Override
        public int minY() {
            return min;
        }

        @Override
        public int maxY() {
            return max;
        }

        @Override
        public State get(int y) {
            return y < min || y > max ? State.AIR : axe.blocks().at(world.getBlockAt(x, y, z));
        }

        @Override
        public Nbt.Tag tile(int y) {
            if (y < min || y > max) {
                return null;
            }
            Block b = world.getBlockAt(x, y, z);
            return axe.blocks().isTile(b, axe.blocks().at(b)) ? axe.tiles().read(b) : null;
        }

        @Override
        public void set(int y, State s, Nbt.Tag tile) {
            if (y < min || y > max || stop) {
                return;
            }
            Block b = world.getBlockAt(x, y, z);
            State now = axe.blocks().at(b);
            boolean full = axe.blocks().isTile(b, now);
            if (now == s && !full && tile == null) {
                return;
            }
            if (!everyBlock && (axe.guarded(s) || axe.guarded(now)) || allowed != null && !allowed.test(b.getLocation())) {
                refused.incrementAndGet();
                return;
            }
            if (changed.get() >= limit) {
                overLimit = true;
                stop = true;
                return;
            }
            Nbt.Tag before = full ? axe.tiles().read(b) : null;
            if (full && now == s && tile != null && tile.equals(before)) {
                return;
            }
            QUIET.set(true);
            try {
                if (full) {
                    b.setBlockData(axe.blocks().data(State.AIR), false); // old contents go away, also when the same kind of block comes
                }
                if (!axe.blocks().put(b, s)) {
                    if (full) { // cannot happen with checked patterns; an undo file of another server version can hold such a block
                        axe.blocks().put(b, now);
                        axe.tiles().write(b, before);
                    }
                    refused.incrementAndGet();
                    return;
                }
                if (tile != null) {
                    axe.tiles().write(b, tile);
                }
            } finally {
                QUIET.set(false);
            }
            if (piece == null) {
                piece = new UndoLog.Piece(cx, cz);
            }
            piece.add(x, y, z, now, before);
            changed.incrementAndGet();
        }

        void flush() {
            if (piece != null) {
                UndoLog.Piece p = piece;
                piece = null;
                plugin.io(() -> write(p));
            }
        }
    }
}
