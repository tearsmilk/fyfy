package me.tearsmilk.volcanofy.event;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Which blocks are natural ground and which belong to somebody. Any thread. */
public final class Ground {

    private final List<String> surfaces = new ArrayList<>();
    private final List<String> forbidden = new ArrayList<>();
    private final Map<Material, Boolean> surfaceCache = new ConcurrentHashMap<>();
    private final Map<Material, Boolean> forbiddenCache = new ConcurrentHashMap<>();
    public final int slope;
    public final boolean water;

    public Ground(ConfigurationSection place) {
        place.getStringList("surfaces").forEach(s -> surfaces.add(s.toUpperCase(Locale.ROOT)));
        place.getStringList("never-touch").forEach(s -> forbidden.add(s.toUpperCase(Locale.ROOT)));
        slope = Math.max(1, Math.min(20, place.getInt("max-slope")));
        water = place.getBoolean("allow-water");
    }

    /** "*TERRACOTTA" and "PETRIFIED*" match by a part, a plain name matches exactly. */
    static boolean matches(List<String> patterns, String name) {
        for (String p : patterns) {
            boolean start = p.startsWith("*");
            boolean end = p.endsWith("*") && p.length() > 1;
            String core = p.substring(start ? 1 : 0, p.length() - (end ? 1 : 0));
            if (start && end ? name.contains(core) : start ? name.endsWith(core) : end ? name.startsWith(core) : name.equals(core)) {
                return true;
            }
        }
        return false;
    }

    /** Natural ground a volcano may stand on. */
    public boolean surface(Material m) {
        return surfaceCache.computeIfAbsent(m, k -> matches(surfaces, k.name())) || water && m == Material.WATER;
    }

    /** A sign of a building: nothing near it may be changed. */
    public boolean forbidden(Material m) {
        return forbiddenCache.computeIfAbsent(m, k -> matches(forbidden, k.name()));
    }

    /** Air, plants, trees, thin snow: things that stand on the ground and are looked through. */
    public static boolean overGround(Material m) {
        if (m == Material.WATER || m == Material.LAVA) {
            return false;
        }
        String n = m.name();
        return m.isAir() || !m.isSolid() || m == Material.SNOW || n.endsWith("_LEAVES") || n.endsWith("_LOG") || n.endsWith("_WOOD")
                || n.endsWith("_STEM") || n.endsWith("MUSHROOM_BLOCK") || n.startsWith("BAMBOO") || n.equals("CACTUS") || n.endsWith("WART_BLOCK")
                || n.equals("SHROOMLIGHT") || n.equals("BEE_NEST") || n.equals("PUMPKIN") || n.equals("MELON") || n.contains("DRIPLEAF")
                || n.contains("MANGROVE_ROOTS") || n.startsWith("CHORUS");
    }

    /** Lowest block of the world; 0 before 1.17. */
    public static int minHeight(World world) {
        try {
            return (Integer) World.class.getMethod("getMinHeight").invoke(world);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }
}
