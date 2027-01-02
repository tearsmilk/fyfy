package me.tearsmilk.kitfy.kit;

import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.configuration.InvalidConfigurationException;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** contents/HASH.items: every version of a kit that can have been given to somebody. Files are only added. */
public final class Contents {

    private final File folder;
    private final Map<String, Version> known = new ConcurrentHashMap<>();

    public Contents(File folder) {
        this.folder = folder;
    }

    /** On the disk when this returns: before anybody can get something out of it. */
    public void keep(Version v) throws IOException {
        File file = new File(folder, v.hash + ".items");
        if (!file.exists()) {
            SafeFile.write(file, v.text());
        }
        known.put(v.hash, v);
    }

    /** Null when the file is missing or damaged. */
    public Version get(String hash) {
        Version v = known.get(hash);
        if (v == null) {
            try {
                byte[] text = SafeFile.read(new File(folder, hash + ".items"));
                v = text == null ? null : Version.read(hash, SafeFile.text(text));
            } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                v = null;
            }
            if (v != null) {
                known.put(hash, v);
            }
        }
        return v;
    }
}
