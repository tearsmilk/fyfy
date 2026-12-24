package me.tearsmilk.relogfy.leave;

import me.tearsmilk.relogfy.util.YamlFiles;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * What has to be done to offline players when they come back. Written to the disk
 * before anything happens in the world, so a crash can never double the items.
 */
public final class Pending {

    public enum Kind {
        /** The body was killed and its items lie in the world: the player must lose his copy. */
        LOST_ITEMS,
        /** The body was killed under keepInventory: only the death is left. */
        DIED,
        /** Did not come back in time: dies on join, the items drop then. */
        KILL
    }

    private final File file;
    private final Logger log;
    private final Map<UUID, Kind> all = new HashMap<>();

    public Pending(File folder, Logger log) {
        this.file = new File(folder, "pending.yml");
        this.log = log;
        ConfigurationSection saved = YamlFiles.load(file, log).getConfigurationSection("players");
        if (saved == null) {
            return;
        }
        for (String key : saved.getKeys(false)) {
            try {
                all.put(UUID.fromString(key), Kind.valueOf(saved.getString(key)));
            } catch (IllegalArgumentException | NullPointerException e) {
                log.warning("pending.yml: skipped a bad line " + key);
            }
        }
    }

    public synchronized Kind get(UUID player) {
        return all.get(player);
    }

    /** @return false when it could not be written; the caller must not go on then */
    public synchronized boolean put(UUID player, Kind kind) {
        Kind old = all.put(player, kind);
        if (save()) {
            return true;
        }
        if (old == null) {
            all.remove(player);
        } else {
            all.put(player, old);
        }
        return false;
    }

    public synchronized void remove(UUID player) {
        if (all.remove(player) != null) {
            save();
        }
    }

    /** The player has a new id. His inventory comes from the old one, so what is written about that counts. */
    synchronized boolean move(UUID from, UUID to) throws IOException {
        Kind old = all.remove(from);
        if (old == null) {
            return false;
        }
        Kind had = all.put(to, old);
        if (save()) {
            return true;
        }
        all.put(from, old);
        if (had == null) {
            all.remove(to);
        } else {
            all.put(to, had);
        }
        throw new IOException("pending.yml could not be written");
    }

    private boolean save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Kind> e : all.entrySet()) {
            yaml.set("players." + e.getKey(), e.getValue().name());
        }
        return YamlFiles.save(yaml, file, log);
    }
}
