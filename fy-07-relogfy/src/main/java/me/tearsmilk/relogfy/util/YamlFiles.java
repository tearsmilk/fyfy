package me.tearsmilk.relogfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;

/** Safe reading and writing of data files. */
public final class YamlFiles {

    private YamlFiles() {}

    /** An unreadable file is copied to name.broken first: the next save would wipe what the owner could still repair. */
    public static YamlConfiguration load(File file, Logger log) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) {
            return yaml;
        }
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            File copy = new File(file.getPath() + ".broken");
            log.severe(file.getName() + " cannot be read and starts empty, the old one is kept as " + copy.getName() + ": " + e.getMessage());
            try {
                Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failed) {
                log.severe("Could not keep " + copy.getName() + ": " + failed.getMessage());
            }
        }
        return yaml;
    }

    /** Written to a temporary file and flushed to the disk first, so a crash leaves either the old file or the new one. */
    public static boolean save(YamlConfiguration yaml, File file, Logger log) {
        return save(yaml.saveToString(), file, log);
    }

    public static boolean save(String text, File file, Logger log) {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try {
            Files.createDirectories(file.getParentFile().toPath());
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.severe("Could not save " + file.getName() + ": " + e.getMessage());
            return false;
        }
    }
}
