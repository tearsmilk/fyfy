package me.tearsmilk.startyfy.util;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Chunks and safe places. */
public final class Ground {

    private static Method chunkAsync;
    private static Method minHeight;

    static {
        try {
            chunkAsync = World.class.getMethod("getChunkAtAsync", Location.class);
        } catch (NoSuchMethodException ignored) {
            // Spigot: the chunk is loaded on the spot
        }
        try {
            minHeight = World.class.getMethod("getMinHeight");
        } catch (NoSuchMethodException ignored) {
            // 1.16: always 0
        }
    }

    private Ground() {}

    public static int min(World w) {
        try {
            return minHeight == null ? 0 : (Integer) minHeight.invoke(w);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** Loads the chunk without stopping the server and goes on there, on the thread that owns the place. */
    public static void at(Sched sched, Location at, Runnable task) {
        try {
            if (chunkAsync != null) {
                ((CompletableFuture<?>) chunkAsync.invoke(at.getWorld(), at)).thenRun(() -> sched.regionLater(at, task, 1L));
                return;
            }
        } catch (ReflectiveOperationException ignored) {
            // load it the plain way
        }
        sched.regionLater(at, task, 1L);
    }

    /** @param answer on the thread of the place: a place there or a few blocks up or down where one can stand, or null */
    public static void safe(Sched sched, Location at, Consumer<Location> answer) {
        at(sched, at, () -> answer.accept(near(at)));
    }

    private static Location near(Location at) {
        if (stands(at)) {
            return at;
        }
        for (int d = 1; d <= 24; d++) {
            for (int dy : new int[] {d, -d}) {
                Location l = at.clone().add(0, dy, 0);
                l.setY(Math.floor(l.getY()));
                if (l.getY() > min(at.getWorld()) && l.getY() < at.getWorld().getMaxHeight() && stands(l)) {
                    return l;
                }
            }
        }
        return null;
    }

    /** Free for a body, nothing that hurts, and something under the feet not far below. */
    public static boolean stands(Location l) {
        Block feet = l.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        if (bad(feet) || bad(head) || tall(feet) || !head.isPassable()) {
            return false;
        }
        for (int i = feet.isPassable() ? 1 : 0; i <= 3; i++) {
            Block under = feet.getRelative(0, -i, 0);
            if (bad(under)) {
                return false;
            }
            if (!under.isPassable() || under.getType() == Material.WATER) {
                return true;
            }
        }
        return false;
    }

    /** A slab or a carpet is fine to stand in, a whole block is not. */
    private static boolean tall(Block b) {
        return !b.isPassable() && b.getBoundingBox().getHeight() > 0.6;
    }

    private static boolean bad(Block b) {
        String n = b.getType().name();
        return n.equals("LAVA") || n.equals("FIRE") || n.equals("SOUL_FIRE") || n.contains("CAMPFIRE") || n.equals("MAGMA_BLOCK") || n.equals("CACTUS")
                || n.equals("POWDER_SNOW") || n.equals("SWEET_BERRY_BUSH") || n.equals("WITHER_ROSE") || n.equals("NETHER_PORTAL") || n.equals("END_PORTAL");
    }
}
