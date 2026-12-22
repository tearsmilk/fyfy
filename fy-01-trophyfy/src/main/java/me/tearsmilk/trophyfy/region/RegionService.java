package me.tearsmilk.trophyfy.region;

import me.tearsmilk.trophyfy.config.TrophyConfig;
import org.bukkit.Bukkit;
import org.bukkit.Location;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.logging.Logger;

/**
 * Binds the event to a region via WorldGuard or ProtectionStones (reflection,
 * optional soft-depends). Fail-open: if the provider is missing or errors, the
 * check returns true so the hunt keeps working rather than silently dying.
 */
public final class RegionService {

    private final Logger logger;
    private volatile TrophyConfig config;

    private boolean resolved;
    private String provider; // "worldguard" | "protectionstones" | null
    private boolean warned;

    // WorldGuard handles
    private Object wgQuery;
    private Method wgGetApplicableRegions;
    private Method wgAdapt;
    // ProtectionStones handle
    private Method psFromLocation;

    public RegionService(Logger logger, TrophyConfig config) {
        this.logger = logger;
        this.config = config;
    }

    public void updateConfig(TrophyConfig config) {
        this.config = config;
        this.resolved = false; // re-detect provider on reload
    }

    public boolean enabled() {
        return config.regionEnabled;
    }

    /** True if the location is inside the configured region (or if gating is off). */
    public boolean isInside(Location location) {
        if (!config.regionEnabled || location == null) {
            return true;
        }
        ensureResolved();
        if (provider == null) {
            return true; // fail-open
        }
        try {
            if ("worldguard".equals(provider)) {
                return insideWorldGuard(location);
            }
            if ("protectionstones".equals(provider)) {
                return insideProtectionStones(location);
            }
        } catch (Throwable t) {
            warnOnce("region check failed: " + t.getMessage());
            return true;
        }
        return true;
    }

    private synchronized void ensureResolved() {
        if (resolved) {
            return;
        }
        resolved = true;
        provider = null;
        boolean wg = Bukkit.getPluginManager().getPlugin("WorldGuard") != null;
        boolean ps = Bukkit.getPluginManager().getPlugin("ProtectionStones") != null;
        String want = config.regionProvider;

        try {
            if (("worldguard".equals(want) || ("auto".equals(want) && wg)) && wg) {
                setupWorldGuard();
                provider = "worldguard";
            } else if (("protectionstones".equals(want) || "auto".equals(want)) && ps) {
                setupProtectionStones();
                provider = "protectionstones";
            }
        } catch (Throwable t) {
            provider = null;
            warnOnce("could not hook region provider: " + t.getMessage());
        }

        if (provider == null) {
            warnOnce("region.enabled is true but no supported region plugin is available; "
                    + "region gating is disabled.");
        } else {
            logger.info("Region provider: " + provider
                    + (config.regionId.isEmpty() ? " (any region)" : " (id=" + config.regionId + ")"));
        }
    }

    private void setupWorldGuard() throws Exception {
        Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard");
        Object wg = wgClass.getMethod("getInstance").invoke(null);
        Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
        Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
        this.wgQuery = container.getClass().getMethod("createQuery").invoke(container);

        Class<?> weLocation = Class.forName("com.sk89q.worldedit.util.Location");
        this.wgGetApplicableRegions = wgQuery.getClass().getMethod("getApplicableRegions", weLocation);
        Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
        this.wgAdapt = adapter.getMethod("adapt", Location.class);
    }

    private void setupProtectionStones() throws Exception {
        Class<?> ps = Class.forName("dev.espi.protectionstones.PSRegion");
        this.psFromLocation = ps.getMethod("fromLocation", Location.class);
    }

    private boolean insideWorldGuard(Location location) throws Exception {
        Object weLoc = wgAdapt.invoke(null, location);
        Object set = wgGetApplicableRegions.invoke(wgQuery, weLoc);
        Object regionsObj = set.getClass().getMethod("getRegions").invoke(set);
        Collection<?> regions = (Collection<?>) regionsObj;
        if (config.regionId.isEmpty()) {
            return !regions.isEmpty();
        }
        for (Object region : regions) {
            Object id = region.getClass().getMethod("getId").invoke(region);
            if (id != null && config.regionId.equalsIgnoreCase(id.toString())) {
                return true;
            }
        }
        return false;
    }

    private boolean insideProtectionStones(Location location) throws Exception {
        Object region = psFromLocation.invoke(null, location);
        if (region == null) {
            return false;
        }
        if (config.regionId.isEmpty()) {
            return true;
        }
        for (String method : new String[] {"getID", "getName"}) {
            try {
                Object id = region.getClass().getMethod(method).invoke(region);
                if (id != null && config.regionId.equalsIgnoreCase(id.toString())) {
                    return true;
                }
            } catch (NoSuchMethodException ignored) {
                // try the next accessor
            }
        }
        return false;
    }

    private void warnOnce(String message) {
        if (!warned) {
            warned = true;
            logger.warning("[TrophyFy region] " + message);
        }
    }
}
