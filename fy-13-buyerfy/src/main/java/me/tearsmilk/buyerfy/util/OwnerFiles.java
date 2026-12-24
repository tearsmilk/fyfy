package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Files that the menus write and the owner edits too. What he has changed since the plugin read the file
 * is copied to NAME.yml.edited-TIME (with a mistake in it: NAME.yml.broken-TIME) before anything is written over it.
 */
public final class OwnerFiles {

    private final Logger logger;
    /** What was read or written last. A file that is not here is copied before it is replaced. */
    private final Map<File, byte[]> known = new HashMap<>();

    public OwnerFiles(Logger logger) {
        this.logger = logger;
    }

    private static String name(File file) {
        return file.getParentFile().getName() + "/" + file.getName();
    }

    /** Null when it cannot be read; the console says why. */
    public synchronized YamlConfiguration load(File file) {
        try {
            byte[] now = Files.readAllBytes(file.toPath());
            YamlConfiguration yaml = SafeFile.parse(now);
            known.put(file, now);
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            logger.severe(name(file) + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    /** What the file holds now; when it has a mistake, what it held before. For changing single keys of it. */
    public synchronized YamlConfiguration current(File file) {
        try {
            return SafeFile.parse(SafeFile.read(file));
        } catch (IOException | InvalidConfigurationException e) {
            try {
                return SafeFile.parse(known.get(file));
            } catch (InvalidConfigurationException impossible) {
                return new YamlConfiguration(); // only readable content is remembered
            }
        }
    }

    /** Something in the file was not understood: the next save keeps a copy although nobody has edited it since. */
    public synchronized void keepCopy(File file) {
        known.remove(file);
    }

    /** Nothing is written when the copy cannot be made. */
    public synchronized void save(File file, YamlConfiguration yaml) {
        String text = yaml.saveToString();
        byte[] next = text.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] now = SafeFile.read(file);
            if (now != null && !Arrays.equals(now, known.get(file)) && !Arrays.equals(now, next)) {
                logger.warning(name(file) + " was changed by hand or has a mistake, and is now saved from the game. The old content is in " + copy(file, now)
                        + ". After an edit use /buyerfy reload.");
            }
            SafeFile.write(file, text);
            known.put(file, next);
        } catch (IOException e) {
            logger.severe("Could not save " + name(file) + ", the change is lost at the next restart: " + e);
        }
    }

    public synchronized void delete(File file) {
        known.remove(file);
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            logger.warning("Could not delete " + name(file) + ": " + e.getMessage());
        }
    }

    /** Its name does not end in .yml: every .yml in these folders is a mine or a type. */
    private static String copy(File file, byte[] content) throws IOException {
        String word = ".edited-";
        try {
            SafeFile.parse(content);
        } catch (InvalidConfigurationException e) {
            word = ".broken-";
        }
        long time = System.currentTimeMillis();
        File copy = new File(file.getPath() + word + time);
        while (copy.exists()) {
            copy = new File(file.getPath() + word + ++time);
        }
        Files.write(copy.toPath(), content);
        return copy.getName();
    }
}
