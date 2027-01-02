package me.tearsmilk.startyfy.util;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * One file with data of the plugin (not settings): data/NAME.yml. Written by the writer thread, never half.
 * A file with an error is copied to NAME-broken.yml before anything is written over it.
 */
public final class DataFile {

    private final StartyFyPlugin plugin;
    private final File file;
    private final Supplier<YamlConfiguration> content;
    private final AtomicBoolean queued = new AtomicBoolean();

    /** @param content makes the text of the file; called on the writer thread, so it must read thread-safe maps */
    public DataFile(StartyFyPlugin plugin, String name, Supplier<YamlConfiguration> content) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/" + name + ".yml");
        this.content = content;
    }

    /** What the disk has; empty when there is no file. */
    public YamlConfiguration read() {
        YamlConfiguration yaml = new YamlConfiguration();
        if (file.exists()) {
            try {
                yaml.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                File copy = new File(file.getParentFile(), file.getName().replace(".yml", "-broken.yml"));
                try {
                    java.nio.file.Files.copy(file.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    plugin.trouble("Copy of " + file.getName(), e2);
                }
                plugin.getLogger().severe("data/" + file.getName() + " cannot be read, a copy is in " + copy.getName() + ": " + e.getMessage());
            }
        }
        return yaml;
    }

    /** Write soon. Many calls in a row make one write. Any thread. */
    public void save() {
        if (queued.compareAndSet(false, true)) {
            plugin.io(() -> {
                queued.set(false);
                write();
            });
        }
    }

    /** Write before returning. */
    public void write() {
        try {
            writeNow();
        } catch (IOException e) {
            plugin.trouble("data/" + file.getName() + " was not written", e);
        }
    }

    /** The same for those who must know. One after another, so an older text never lands over a newer one. */
    public synchronized void writeNow() throws IOException {
        SafeFile.write(file, content.get().saveToString());
    }
}
