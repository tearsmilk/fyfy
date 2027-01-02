package me.tearsmilk.trophyfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;

/** Data files the plugin writes itself. */
public final class YamlFiles {

    private YamlFiles() {}

    /** An unreadable file is copied to name.broken first: the next save would wipe what the owner could still repair. */
    public static YamlConfiguration load(File file, Logger logger) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) {
            return yaml;
        }
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            File copy = new File(file.getPath() + ".broken");
            logger.severe(file.getName() + " cannot be read and starts empty, the old one is kept as " + copy.getName() + ": " + e.getMessage());
            try {
                Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failed) {
                logger.severe("Could not keep " + copy.getName() + ": " + failed.getMessage());
            }
        }
        return yaml;
    }
}
