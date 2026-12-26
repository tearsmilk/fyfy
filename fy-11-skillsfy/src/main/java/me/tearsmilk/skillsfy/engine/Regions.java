package me.tearsmilk.skillsfy.engine;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Asks WorldGuard for the names of the regions at a place. By reflection: WorldGuard may be missing. */
final class Regions {

    private final Logger logger;
    private Set<String> names = new HashSet<>();
    private Object container;
    private Method createQuery;
    private Method applicable;
    private Method adapt;
    private Method id;
    private boolean warned;

    Regions(Logger logger) {
        this.logger = logger;
    }

    /** @param lines "region" or "world:region" */
    void configure(List<String> lines) {
        Set<String> all = new HashSet<>();
        lines.forEach(l -> all.add(l.trim().toLowerCase(Locale.ROOT)));
        names = all;
    }

    private boolean ready() throws ReflectiveOperationException {
        if (container == null) {
            Object wg = Class.forName("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            Object c = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform").getMethod("getRegionContainer").invoke(platform);
            createQuery = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer").getMethod("createQuery");
            applicable = createQuery.getReturnType().getMethod("getApplicableRegions", Class.forName("com.sk89q.worldedit.util.Location"));
            adapt = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", Location.class);
            id = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion").getMethod("getId");
            container = c;
        }
        return true;
    }

    /** Whether the place is in one of the regions of the config. */
    boolean listed(Location at) {
        if (names.isEmpty() || !Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            return false;
        }
        try {
            ready();
            Object set = applicable.invoke(createQuery.invoke(container), adapt.invoke(null, at));
            World world = at.getWorld();
            for (Object region : (Iterable<?>) set) {
                String name = String.valueOf(id.invoke(region)).toLowerCase(Locale.ROOT);
                if (names.contains(name) || names.contains(world.getName().toLowerCase(Locale.ROOT) + ":" + name)) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!warned) {
                warned = true;
                logger.log(Level.WARNING, "WorldGuard could not be asked, worlds.disabled-regions does not work", e);
            }
        }
        return false;
    }

    Collection<String> names() {
        return names;
    }
}
