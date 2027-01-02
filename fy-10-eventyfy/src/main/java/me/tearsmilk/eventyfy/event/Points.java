package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.util.OwnedYaml;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed places, points.yml: a list of "world x y z". */
public final class Points {

    /** The name of a world may have spaces. */
    private static final Pattern LINE = Pattern.compile("(.+?)\\s+(-?\\d+)\\s+(-?\\d+)\\s+(-?\\d+)");

    private final OwnedYaml file;
    private final Logger logger;

    public Points(File folder, Logger logger) {
        this.file = new OwnedYaml(new File(folder, "points.yml"), logger, Runnable::run, null);
        this.logger = logger;
        file.onTaken(this::warn);
    }

    public void load() {
        file.load();
        warn();
    }

    /** Everything the owner has written, in his order. What is not a point stays in the file, so that he can correct it. */
    private static List<Object> all(YamlConfiguration yaml) {
        Object points = yaml.get("points");
        return new ArrayList<>(points instanceof List ? (List<?>) points
                : points instanceof String ? Arrays.asList(((String) points).split("\\R")) // one point does not need a list
                : points instanceof ConfigurationSection ? Collections.singletonList(((ConfigurationSection) points).getValues(false))
                : points == null ? Collections.emptyList() : Collections.singletonList(points));
    }

    private static String point(Object line) {
        String s = String.valueOf(line).trim();
        return LINE.matcher(s).matches() ? s : null;
    }

    private void warn() {
        for (Object line : file.get(Points::all)) {
            if (point(line) == null) {
                logger.warning("points.yml: '" + line + "' is not 'world x y z'");
            }
        }
    }

    public List<String> list() {
        List<String> out = new ArrayList<>();
        for (Object line : file.get(Points::all)) {
            if (point(line) != null) {
                out.add(point(line));
            }
        }
        return out;
    }

    public void add(Location ground) {
        String line = ground.getWorld().getName() + " " + ground.getBlockX() + " " + ground.getBlockY() + " " + ground.getBlockZ();
        file.change(yaml -> {
            List<Object> all = all(yaml);
            all.add(line);
            yaml.set("points", all);
            return true;
        });
    }

    /** @param index the place in {@link #list} as the admin has seen it */
    public boolean remove(int index) {
        List<String> seen = list();
        if (index < 0 || index >= seen.size()) {
            return false;
        }
        String line = seen.get(index);
        return file.change(yaml -> {
            List<Object> all = all(yaml);
            int at = -1;
            int number = 0;
            for (int i = 0; i < all.size(); i++) {
                String p = point(all.get(i));
                if (line.equals(p) && (at < 0 || number == index)) { // the owner may have moved it
                    at = i;
                }
                number += p == null ? 0 : 1;
            }
            if (at >= 0) { // else he has taken it out himself
                all.remove(at);
                yaml.set("points", all);
            }
            return true;
        });
    }

    /** Points whose world is loaded. */
    public List<Location> usable() {
        List<Location> out = new ArrayList<>();
        for (String line : list()) {
            Location l = at(line);
            if (l != null) {
                out.add(l);
            }
        }
        return out;
    }

    /** The point with this place in {@link #list}, or null when there is none or its world is not loaded. */
    public Location at(int index) {
        List<String> lines = list();
        return index < 0 || index >= lines.size() ? null : at(lines.get(index));
    }

    private Location at(String line) {
        Matcher p = LINE.matcher(line);
        World w = p.matches() ? Bukkit.getWorld(p.group(1)) : null;
        try {
            return w == null ? null : new Location(w, Integer.parseInt(p.group(2)), Integer.parseInt(p.group(3)), Integer.parseInt(p.group(4)));
        } catch (NumberFormatException e) {
            logger.warning("points.yml: '" + line + "' has a bad number");
            return null;
        }
    }
}
