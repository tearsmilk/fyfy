package me.tearsmilk.volcanofy.event;

import me.tearsmilk.volcanofy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed places, points.yml: a list of "world x y z". */
public final class Points {

    /** The name of a world may have spaces. */
    private static final Pattern LINE = Pattern.compile("(.+?)\\s+(-?\\d+)\\s+(-?\\d+)\\s+(-?\\d+)");

    private final File file;
    private final Logger logger;
    private final List<String> lines = new ArrayList<>();
    /** Lines of the file that nobody could read. They go back into it, so that the owner can correct them. */
    private final List<String> unread = new ArrayList<>();

    public Points(File folder, Logger logger) {
        this.file = new File(folder, "points.yml");
        this.logger = logger;
    }

    public synchronized void load() {
        lines.clear();
        unread.clear();
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            if (file.exists()) {
                yaml.load(file);
            }
        } catch (IOException | InvalidConfigurationException e) {
            logger.severe("points.yml has an error, no points are used until it is fixed: " + e.getMessage());
        }
        for (String line : yaml.getStringList("points")) {
            if (LINE.matcher(line.trim()).matches()) {
                lines.add(line.trim());
            } else {
                unread.add(line);
                logger.warning("points.yml: '" + line + "' is not 'world x y z'");
            }
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        List<String> all = new ArrayList<>(lines);
        all.addAll(unread);
        yaml.set("points", all);
        try {
            SafeFile.writeYaml(file, yaml.saveToString());
        } catch (IOException e) {
            logger.warning("Could not save points.yml: " + e.getMessage());
        }
    }

    public synchronized List<String> list() {
        return new ArrayList<>(lines);
    }

    public synchronized void add(Location ground) {
        lines.add(ground.getWorld().getName() + " " + ground.getBlockX() + " " + ground.getBlockY() + " " + ground.getBlockZ());
        save();
    }

    public synchronized boolean remove(int index) {
        if (index < 0 || index >= lines.size()) {
            return false;
        }
        lines.remove(index);
        save();
        return true;
    }

    /** Points whose world is loaded. */
    public synchronized List<Location> usable() {
        List<Location> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Location l = at(i);
            if (l != null) {
                out.add(l);
            }
        }
        return out;
    }

    /** The point with this place in {@link #list}, or null when there is none or its world is not loaded. */
    public synchronized Location at(int index) {
        if (index < 0 || index >= lines.size()) {
            return null;
        }
        Matcher p = LINE.matcher(lines.get(index));
        World w = p.matches() ? Bukkit.getWorld(p.group(1)) : null;
        try {
            return w == null ? null : new Location(w, Integer.parseInt(p.group(2)), Integer.parseInt(p.group(3)), Integer.parseInt(p.group(4)));
        } catch (NumberFormatException e) {
            logger.warning("points.yml: '" + lines.get(index) + "' has a bad number");
            return null;
        }
    }
}
