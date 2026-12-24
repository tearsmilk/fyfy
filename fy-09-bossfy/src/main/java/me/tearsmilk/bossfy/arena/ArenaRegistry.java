package me.tearsmilk.bossfy.arena;

import me.tearsmilk.bossfy.util.SafeFile;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

/** All arenas, stored in arenas.yml. Every change is written at once. */
public final class ArenaRegistry {

    private final File file;
    private final Logger logger;
    private final Map<String, Arena> arenas = new ConcurrentSkipListMap<>();
    /** The file could not be read: it is never overwritten until it is fixed. */
    private boolean broken;

    public ArenaRegistry(File folder, Logger logger) {
        this.file = new File(folder, "arenas.yml");
        this.logger = logger;
    }

    /** Read once at start; after that the memory is the truth. */
    public synchronized void load() {
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) {
            return;
        }
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            logger.severe("arenas.yml has an error, arenas are off and the file is left as it is: " + e.getMessage());
            return;
        }
        ConfigurationSection all = yaml.getConfigurationSection("arenas");
        for (String id : all == null ? new String[0] : all.getKeys(false).toArray(new String[0])) {
            ConfigurationSection s = all.getConfigurationSection(id);
            try {
                Spot a = Spot.parse(s.getString("min"));
                Spot b = Spot.parse(s.getString("max"));
                Arena arena = new Arena(id, s.getString("world", "world"),
                        new Cuboid((int) a.x, (int) a.y, (int) a.z, (int) b.x, (int) b.y, (int) b.z), s.getBoolean("built"));
                arena.boss = s.contains("boss") ? Spot.parse(s.getString("boss")) : null;
                arena.exit = s.contains("exit") ? Spot.parse(s.getString("exit")) : null;
                arena.exitWorld = s.getString("exit-world");
                List<Spot> entries = new ArrayList<>();
                for (String e : s.getStringList("entries")) {
                    entries.add(Spot.parse(e));
                }
                arena.entries = entries;
                arena.enabled = s.getBoolean("enabled", true);
                arena.pvp = s.contains("pvp") ? (Boolean) s.getBoolean("pvp") : null;
                arena.bosses = s.getStringList("bosses");
                arena.style = Style.of(s.getString("style"));
                arenas.put(id, arena);
            } catch (RuntimeException e) {
                broken = true;
                logger.severe("arenas.yml, " + id + ": " + e.getMessage() + ". This arena is skipped and the file is not rewritten until it is fixed.");
            }
        }
    }

    public boolean broken() {
        return broken;
    }

    public Collection<Arena> all() {
        return arenas.values();
    }

    public Arena get(String id) {
        return id == null ? null : arenas.get(id.toLowerCase(java.util.Locale.ROOT));
    }

    public Arena at(Location at) {
        for (Arena a : arenas.values()) {
            if (a.contains(at)) {
                return a;
            }
        }
        return null;
    }

    public Arena at(Block b) {
        for (Arena a : arenas.values()) {
            if (a.contains(b)) {
                return a;
            }
        }
        return null;
    }

    public Arena overlapping(String world, Cuboid box) {
        for (Arena a : arenas.values()) {
            if (a.world.equals(world) && a.box.overlaps(box)) {
                return a;
            }
        }
        return null;
    }

    public synchronized void add(Arena arena) {
        arenas.put(arena.id, arena);
        save();
    }

    public synchronized void remove(Arena arena) {
        arenas.remove(arena.id);
        save();
    }

    /** The only way to change an arena. */
    public synchronized void change(Arena arena, Consumer<Arena> edit) {
        edit.accept(arena);
        save();
    }

    public static void boss(Arena a, Spot s) {
        a.boss = s;
    }

    public static void exit(Arena a, Location at) {
        a.exitWorld = at.getWorld().getName();
        a.exit = Spot.of(at);
    }

    public static void entries(Arena a, List<Spot> s) {
        a.entries = new ArrayList<>(s);
    }

    public static void enabled(Arena a, boolean v) {
        a.enabled = v;
    }

    public static void pvp(Arena a, Boolean v) {
        a.pvp = v;
    }

    public static void bosses(Arena a, List<String> v) {
        a.bosses = new ArrayList<>(v);
    }

    private void save() {
        if (broken) {
            logger.warning("arenas.yml still has an error, the change is lost on restart. Fix the file and restart the server.");
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("Arenas of BossFy. Written by the plugin: change them with /boss arena");
        for (Arena a : arenas.values()) {
            String p = "arenas." + a.id + ".";
            yaml.set(p + "world", a.world);
            yaml.set(p + "min", a.box.minX + " " + a.box.minY + " " + a.box.minZ);
            yaml.set(p + "max", a.box.maxX + " " + a.box.maxY + " " + a.box.maxZ);
            yaml.set(p + "built", a.built ? true : null);
            yaml.set(p + "style", a.style == null ? null : a.style.id());
            yaml.set(p + "boss", a.boss == null ? null : a.boss.toString());
            yaml.set(p + "exit", a.exit == null ? null : a.exit.toString());
            yaml.set(p + "exit-world", a.exitWorld);
            List<String> entries = new ArrayList<>();
            a.entries.forEach(e -> entries.add(e.toString()));
            yaml.set(p + "entries", entries);
            yaml.set(p + "enabled", a.enabled);
            yaml.set(p + "pvp", a.pvp);
            yaml.set(p + "bosses", a.bosses.isEmpty() ? null : a.bosses);
        }
        try {
            SafeFile.write(file, yaml.saveToString());
        } catch (IOException e) {
            logger.severe("arenas.yml could not be saved: " + e.getMessage());
        }
    }
}
