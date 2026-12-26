package me.tearsmilk.rainfy.zone;

import me.tearsmilk.rainfy.hook.WorldGuardHook;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A place where a rain works. Immutable; contains() is safe from any thread. */
public abstract class Zone {

    /** As written in configs and commands. */
    public final String id;
    /** For people, may hold colour codes. */
    public final String name;
    /** Where zones overlap the higher one wins: global 0, world 1, region 2, cuboid and radius 3. */
    public final int priority;

    protected Zone(String id, String name, int priority) {
        this.id = id;
        this.name = name;
        this.priority = priority;
    }

    public abstract boolean contains(Location at);

    /** Whether the world or region behind it exists now. */
    public boolean exists() {
        return true;
    }

    /** Every world except the disabled ones. */
    static final class Global extends Zone {
        private final Set<String> disabled;

        /** @param disabled names of worlds in lower case */
        Global(String name, Set<String> disabled) {
            super("global", name, 0);
            this.disabled = disabled;
        }

        @Override
        public boolean contains(Location at) {
            return at.getWorld() != null && !disabled.contains(at.getWorld().getName().toLowerCase(Locale.ROOT));
        }
    }

    static final class WholeWorld extends Zone {
        private final String world;

        WholeWorld(String id, String name, String world) {
            super(id, name, 1);
            this.world = world;
        }

        @Override
        public boolean contains(Location at) {
            return at.getWorld() != null && at.getWorld().getName().equalsIgnoreCase(world);
        }

        @Override
        public boolean exists() {
            return Bukkit.getWorld(world) != null;
        }
    }

    /** One or several WorldGuard regions; world is null for "any world that has them". */
    static final class Region extends Zone {
        private final String world;
        private final List<String> regions;

        Region(String id, String name, String world, List<String> regions) {
            super(id, name, 2);
            this.world = world;
            this.regions = regions;
        }

        @Override
        public boolean contains(Location at) {
            if (at.getWorld() == null || world != null && !at.getWorld().getName().equalsIgnoreCase(world)) {
                return false;
            }
            for (String region : regions) {
                if (WorldGuardHook.contains(region, at)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean exists() {
            for (World w : Bukkit.getWorlds()) {
                if (world == null || w.getName().equalsIgnoreCase(world)) {
                    for (String region : regions) {
                        if (WorldGuardHook.exists(region, w)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    /** Block bounds, both ends inside. */
    static final class Cuboid extends Zone {
        private final String world;
        private final int[] min;
        private final int[] max;

        Cuboid(String id, String name, String world, int[] a, int[] b) {
            super(id, name, 3);
            this.world = world;
            this.min = new int[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])};
            this.max = new int[] {Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])};
        }

        @Override
        public boolean contains(Location at) {
            int x = at.getBlockX();
            int y = at.getBlockY();
            int z = at.getBlockZ();
            return at.getWorld() != null && at.getWorld().getName().equalsIgnoreCase(world)
                    && x >= min[0] && x <= max[0] && y >= min[1] && y <= max[1] && z >= min[2] && z <= max[2];
        }

        @Override
        public boolean exists() {
            return Bukkit.getWorld(world) != null;
        }
    }

    /** A circle of any height. */
    static final class Radius extends Zone {
        private final String world;
        private final double x;
        private final double z;
        private final double radius;

        Radius(String id, String name, String world, double x, double z, double radius) {
            super(id, name, 3);
            this.world = world;
            this.x = x;
            this.z = z;
            this.radius = radius;
        }

        @Override
        public boolean contains(Location at) {
            double dx = at.getX() - x;
            double dz = at.getZ() - z;
            return at.getWorld() != null && at.getWorld().getName().equalsIgnoreCase(world) && dx * dx + dz * dz <= radius * radius;
        }

        @Override
        public boolean exists() {
            return Bukkit.getWorld(world) != null;
        }
    }
}
