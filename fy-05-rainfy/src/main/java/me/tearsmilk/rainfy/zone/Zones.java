package me.tearsmilk.rainfy.zone;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;

/** Turns zone texts into zones and keeps the named ones in zones.yml. */
public final class Zones {

    /** Lowest and highest block a full-height cuboid covers. */
    private static final int FLOOR = -2048;
    private static final int CEILING = 4096;

    private final RainFyPlugin plugin;
    private final File file;
    private final Map<String, Zone> saved = new ConcurrentSkipListMap<>();
    private YamlConfiguration yaml = new YamlConfiguration();
    private boolean broken;
    private volatile Set<String> disabled = Collections.emptySet();

    public Zones(RainFyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "zones.yml");
    }

    public synchronized void load() {
        disabled = new HashSet<>(lower(plugin.getConfig().getStringList("disabled-worlds")));
        yaml = new YamlConfiguration();
        broken = false;
        try {
            yaml = SafeFile.parse(SafeFile.read(file));
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            plugin.getLogger().severe("zones.yml has an error, there are no own zones until it is fixed: " + e.getMessage());
        }
        saved.clear();
        ConfigurationSection all = yaml.getConfigurationSection("zones");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                ConfigurationSection s = all.getConfigurationSection(id);
                Zone zone = s == null ? null : read(id.toLowerCase(Locale.ROOT), s);
                if (zone == null) {
                    plugin.getLogger().warning("zones.yml: zone '" + id + "' is not complete, skipped");
                } else {
                    saved.put(zone.id, zone);
                }
            }
        }
    }

    private static Zone read(String id, ConfigurationSection s) {
        String name = s.getString("name", id);
        String world = s.getString("world");
        switch (s.getString("type", "").toLowerCase(Locale.ROOT)) {
            case "cuboid": {
                int[] min = ints(s.getIntegerList("min"));
                int[] max = ints(s.getIntegerList("max"));
                return world == null || min == null || max == null ? null : new Zone.Cuboid(id, name, world, min, max);
            }
            case "radius": {
                List<Double> c = s.getDoubleList("center");
                double radius = s.getDouble("radius");
                return world == null || c.size() < 2 || radius <= 0 ? null
                        : new Zone.Radius(id, name, world, c.get(0), c.get(c.size() - 1), radius);
            }
            case "region":
                return s.getStringList("regions").isEmpty() ? null : new Zone.Region(id, name, world, lower(s.getStringList("regions")));
            default:
                return null;
        }
    }

    private static int[] ints(List<Integer> list) {
        return list.size() != 3 ? null : new int[] {list.get(0), list.get(1), list.get(2)};
    }

    private static List<String> lower(List<String> ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            if (!id.trim().isEmpty()) {
                out.add(id.trim().toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /**
     * @param text global | world:name | region:id[,id...] | region:world/id[,id...] | id from zones.yml
     * @return the zone, or null when the text makes no sense or its world or region does not exist
     */
    public Zone resolve(String text) {
        String t = text == null || text.trim().isEmpty() ? "global" : text.trim();
        String low = t.toLowerCase(Locale.ROOT);
        Zone zone;
        if (low.equals("global")) {
            zone = new Zone.Global(plugin.messages().plain("zone.global"), disabled);
        } else if (low.startsWith("world:")) {
            String world = worldName(t.substring(6).trim());
            zone = new Zone.WholeWorld("world:" + world, plugin.messages().raw("zone.world", "{world}").replace("{world}", world), world);
        } else if (low.startsWith("region:")) {
            String rest = t.substring(7);
            int slash = rest.indexOf('/');
            List<String> ids = lower(Arrays.asList(rest.substring(slash + 1).split(",")));
            String world = slash < 0 ? null : worldName(rest.substring(0, slash).trim());
            // One place, one id, however it was typed: two rains must not fall in the same region.
            zone = ids.isEmpty() ? null : new Zone.Region("region:" + (world == null ? "" : world + "/") + String.join(",", ids),
                    plugin.messages().raw("zone.region", "{region}").replace("{region}", ids.get(0)),
                    world, ids);
        } else {
            zone = saved.get(low);
        }
        return zone != null && zone.exists() ? zone : null;
    }

    /** The server finds worlds in any letter case, so the name is written as the world itself has it. */
    private static String worldName(String text) {
        World world = Bukkit.getWorld(text);
        return world == null ? text : world.getName();
    }

    public Collection<Zone> saved() {
        return saved.values();
    }

    public Zone get(String id) {
        return saved.get(id.toLowerCase(Locale.ROOT));
    }

    /** From the top of the world to the bottom. */
    public boolean saveCuboid(String id, String name, Location a, Location b) {
        ConfigurationSection s = section(id, "cuboid", name);
        s.set("world", a.getWorld().getName());
        s.set("min", Arrays.asList(Math.min(a.getBlockX(), b.getBlockX()), FLOOR, Math.min(a.getBlockZ(), b.getBlockZ())));
        s.set("max", Arrays.asList(Math.max(a.getBlockX(), b.getBlockX()), CEILING, Math.max(a.getBlockZ(), b.getBlockZ())));
        return store(id, s);
    }

    public boolean saveRadius(String id, String name, Location center, double radius) {
        ConfigurationSection s = section(id, "radius", name);
        s.set("world", center.getWorld().getName());
        s.set("center", Arrays.asList(center.getBlockX() + 0.5, center.getBlockZ() + 0.5));
        s.set("radius", radius);
        return store(id, s);
    }

    /** @param world null for any world */
    public boolean saveRegions(String id, String name, String world, List<String> regions) {
        ConfigurationSection s = section(id, "region", name);
        s.set("world", world);
        s.set("regions", regions);
        return store(id, s);
    }

    private synchronized ConfigurationSection section(String id, String type, String name) {
        ConfigurationSection s = yaml.createSection("zones." + id.toLowerCase(Locale.ROOT));
        s.set("type", type);
        s.set("name", name);
        return s;
    }

    private synchronized boolean store(String id, ConfigurationSection s) {
        String key = id.toLowerCase(Locale.ROOT);
        Zone zone = read(key, s);
        if (zone == null) {
            yaml.set("zones." + key, null);
            return false;
        }
        saved.put(key, zone);
        return write();
    }

    public synchronized boolean delete(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        if (saved.remove(key) == null) {
            return false;
        }
        yaml.set("zones." + key, null);
        return write();
    }

    private boolean write() {
        try {
            if (broken) { // the file has a typo: keep it for the owner
                Files.copy(file.toPath(), new File(file.getPath() + ".broken").toPath(), StandardCopyOption.REPLACE_EXISTING);
                broken = false;
            }
            yaml.save(file);
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save zones.yml: " + e.getMessage());
            return false;
        }
    }

    /** An id that cannot be mixed up with the built-in kinds. */
    public static boolean validId(String id) {
        return id.matches("[A-Za-z0-9_-]{1,32}") && !id.equalsIgnoreCase("global") && !id.equalsIgnoreCase("all");
    }
}
