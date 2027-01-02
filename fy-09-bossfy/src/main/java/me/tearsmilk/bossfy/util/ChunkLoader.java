package me.tearsmilk.bossfy.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Loads one chunk at a time and keeps it with a plugin ticket. Paper and Folia do
 * it off the main thread; Spigot has no such call, so there it is one ordinary load per tick
 * and, unless the admin asks for it, only of chunks that exist already.
 */
public final class ChunkLoader {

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
        load(world, cx, cz, generate, done, at, 0);
    }

    private void load(World world, int cx, int cz, boolean generate, Consumer<Boolean> done, Location at, int again) {
        try {
            ((CompletableFuture<?>) async.invoke(world, cx, cz, generate)).whenComplete((chunk, error) -> {
                if (!plugin.isEnabled()) {
                    return;
                }
                Runnable finish = () -> {
                    if (chunk != null && world.isChunkLoaded(cx, cz)) {
                        done.accept(again > 0 || hold(world, cx, cz));
                    } else if (chunk != null && again < 5) {
                        // Folia: nobody is near, so it was unloaded again before this tick. Now with the ticket first.
                        if (again == 0) {
                            hold(world, cx, cz);
                        }
                        load(world, cx, cz, generate, done, at, again + 1);
                    } else {
                        if (again > 0) {
                            release(world, cx, cz);
                        }
                        done.accept(false);
                    }
                };
                if (sched.isFolia() ? sched.owns(at) : Bukkit.isPrimaryThread()) {
                    finish.run();
                } else {
                    sched.regionLater(at, finish, 1L);
                }
            });
        } catch (IllegalAccessException | InvocationTargetException e) {
            sched.regionLater(at, () -> done.accept(false), 1L);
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
