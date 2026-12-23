package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.util.SafeFile;
import me.tearsmilk.meteorfy.util.YamlFiles;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/** Fixed landing points, points.yml: a list of "world x y z". */
public final class Points {

    private final File file;
    private final Logger logger;
    private final List<String> lines = new ArrayList<>();

    public Points(File folder, Logger logger) {
        this.file = new File(folder, "points.yml");
        this.logger = logger;
    }

    public synchronized void load() {
        lines.clear();
        for (String line : YamlFiles.load(file, logger).getStringList("points")) {
            if (line.trim().split("\\s+").length == 4) {
                lines.add(line.trim());
            } else {
                logger.warning("points.yml: '" + line + "' is not 'world x y z'");
            }
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("points", lines);
        try {
            SafeFile.write(file, yaml.saveToString());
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
        for (String line : lines) {
            String[] p = line.split("\\s+");
            World w = Bukkit.getWorld(p[0]);
            try {
                if (w != null) {
                    out.add(new Location(w, Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])));
                }
            } catch (NumberFormatException e) {
                logger.warning("points.yml: '" + line + "' has a bad number");
            }
        }
        return out;
    }
}
