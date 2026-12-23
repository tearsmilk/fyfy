package me.tearsmilk.volcanofy.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Loads one chunk at a time and keeps it with a plugin ticket. Paper and Folia do
 * it off the main thread; Spigot has no such call, so there it is one ordinary load per tick
 * and, unless the admin asks for it, only of chunks that exist already.
 */
public final class ChunkLoader {

    /** Ticks to wait for one chunk. */
    private static final long TIMEOUT = 300L;

    private final Plugin plugin;
    private final Sched sched;
    private final Map<String, Integer> holders = new ConcurrentHashMap<>();
    private Method async;

    public ChunkLoader(Plugin plugin, Sched sched) {
        this.plugin = plugin;
        this.sched = sched;
        try {
            async = World.class.getMethod("getChunkAtAsync", int.class, int.class, boolean.class);
        } catch (NoSuchMethodException e) {
            async = null;
        }
    }

    /** Whether chunks load, and are generated, without stopping the server. */
    public boolean background() {
        return async != null;
    }

    /**
     * The callback runs on the thread that owns the chunk. On true the chunk is loaded
     * and has our ticket: the caller has to {@link #release} it.
     */
    public void load(World world, int cx, int cz, boolean generate, Consumer<Boolean> done) {
        Location at = new Location(world, (cx << 4) + 8, 64, (cz << 4) + 8);
        if (async == null) {
            sched.regionLater(at, () -> done.accept((world.isChunkLoaded(cx, cz) || generate || world.isChunkGenerated(cx, cz))
                    && world.loadChunk(cx, cz, generate) && hold(world, cx, cz)), 1L);
            return;
        }
        try {
            AtomicBoolean answered = new AtomicBoolean();
            ((CompletableFuture<?>) async.invoke(world, cx, cz, generate)).whenComplete((chunk, error) -> {
                if (!plugin.isEnabled() || !answered.compareAndSet(false, true)) {
                    return;
                }
                Runnable finish = () -> {
                    if (chunk == null && !generate) {
                        answer(done, false);
                    } else if (world.isChunkLoaded(cx, cz)) {
                        answer(done, hold(world, cx, cz));
                    } else {
                        again(world, cx, cz, at, done);
                    }
                };
                if (sched.isFolia() ? sched.owns(at) : Bukkit.isPrimaryThread()) {
                    finish.run();
                } else {
                    sched.regionLater(at, finish, 1L);
                }
            });
            if (!answered.get()) { // seen on Paper 1.21.11: the server lost a request and never answered
                sched.regionLater(at, () -> {
                    if (!answered.compareAndSet(false, true)) {
                        return;
                    }
                    boolean here = world.isChunkLoaded(cx, cz) && hold(world, cx, cz);
                    if (!here) {
                        plugin.getLogger().info("Chunk " + cx + " " + cz + " in " + world.getName() + " did not load in "
                                + TIMEOUT / 20 + " seconds, going on without it");
                    }
                    answer(done, here);
                }, TIMEOUT);
            }
        } catch (IllegalAccessException | InvocationTargetException e) {
            sched.regionLater(at, () -> done.accept(false), 1L);
        }
    }

    /**
     * The chunk was there, but nobody held it and it is gone before our turn came (Folia 1.20.4 does so with most of
     * them). Our ticket brings it back.
     */
    private void again(World world, int cx, int cz, Location at, Consumer<Boolean> done) {
        hold(world, cx, cz);
        wait(world, cx, cz, at, done, (int) TIMEOUT / 2);
    }

    private void wait(World world, int cx, int cz, Location at, Consumer<Boolean> done, int left) {
        sched.regionLater(at, () -> {
            if (world.isChunkLoaded(cx, cz)) {
                answer(done, true);
            } else if (left > 0) {
                wait(world, cx, cz, at, done, left - 1);
            } else {
                release(world, cx, cz);
                answer(done, false);
            }
        }, 2L);
    }

    /** An error in a callback would vanish inside the future of the server and leave the caller waiting. */
    private void answer(Consumer<Boolean> done, boolean loaded) {
        try {
            done.accept(loaded);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Error after loading a chunk", e);
            if (loaded) {
                done.accept(false);
            }
        }
    }

    /** The server keeps one ticket per plugin and chunk, so users of the same chunk are counted here. */
    private boolean hold(World world, int cx, int cz) {
        if (holders.merge(key(world, cx, cz), 1, Integer::sum) == 1) {
            world.addPluginChunkTicket(cx, cz, plugin);
        }
        return true;
    }

    private static String key(World world, int cx, int cz) {
        return world.getUID() + " " + cx + " " + cz;
    }

    /** Safe from any thread. */
    public void release(World world, int cx, int cz) {
        if (plugin.isEnabled()) {
            sched.regionLater(new Location(world, (cx << 4) + 8, 64, (cz << 4) + 8), () -> {
                if (holders.computeIfPresent(key(world, cx, cz), (k, n) -> n > 1 ? n - 1 : null) == null) {
                    world.removePluginChunkTicket(cx, cz, plugin);
                }
            }, 1L);
        }
    }
}
