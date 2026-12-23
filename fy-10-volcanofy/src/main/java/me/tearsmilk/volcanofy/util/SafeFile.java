package me.tearsmilk.volcanofy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Writes a file so that after a crash there is either the old or the new version, never half of it. */
public final class SafeFile {

    private SafeFile() {}

    /** The same for a YAML file the owner may edit: one with a mistake in it is kept as NAME-broken-TIME.yml before it is replaced. */
    public static synchronized void writeYaml(File file, String text) throws IOException {
        if (file.exists()) {
            try {
                new YamlConfiguration().load(file);
            } catch (InvalidConfigurationException e) {
                String name = file.getName().replace(".yml", "") + "-broken-" + System.currentTimeMillis() + ".yml";
                Files.copy(file.toPath(), new File(file.getParentFile(), name).toPath());
            }
        }
        write(file, text);
    }

    public static synchronized void write(File file, String text) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
