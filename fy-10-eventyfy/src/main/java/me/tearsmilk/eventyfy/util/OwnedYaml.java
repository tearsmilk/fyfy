package me.tearsmilk.eventyfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * A YAML file that both the owner (by hand) and the plugin (by command) change.
 * <p>
 * A change is made in memory at once and written later by the thread for files. When the file on the disk is not
 * the one the plugin knows, the owner has edited it: his version is taken and the changes that are not written yet are made in it again.
 * <p>
 * Locks: the disk first, then this object. Nobody who holds this object may wait for the disk.
 */
public final class OwnedYaml {

    /** One change by the plugin. It may run a second time, in the version of the owner. */
    public interface Change {
        /** @return false when it does not fit; then nothing may be changed */
        boolean in(YamlConfiguration yaml);
    }

    private final File file;
    private final Logger logger;
    private final Executor writer;
    private final Supplier<YamlConfiguration> defaults;

    /** Held while the file is read or written, so that a reload never reads between a change and its writing. */
    private final Object disk = new Object();
    /** The file as the plugin has read or written it last, null when there was none or it could not be read. */
    private byte[] known;
    private boolean loaded;

    private YamlConfiguration yaml = new YamlConfiguration();
    /** Made in {@link #yaml}, not in the file yet. */
    private final List<Change> waiting = new ArrayList<>();
    private volatile Runnable taken = () -> { };

    /** @param defaults used while the file has a mistake, null when there are none */
    public OwnedYaml(File file, Logger logger, Executor writer, Supplier<YamlConfiguration> defaults) {
        this.file = file;
        this.logger = logger;
        this.writer = writer;
        this.defaults = defaults;
    }

    /** Called on the thread for files after an edit by hand was taken without a reload. */
    public void onTaken(Runnable code) {
        taken = code;
    }

    /** What to tell the owner about a file with a mistake in it. */
    public static String problem(String name, boolean hasDefaults, Exception e) {
        return name + " has an error, " + (hasDefaults ? "the default settings are used" : "nothing from it is used")
                + " until it is fixed: " + e.getMessage();
    }

    /** Read the file again. When the disk does not let us, everything stays as it is. */
    public void load() {
        synchronized (disk) {
            YamlConfiguration fresh;
            try {
                known = SafeFile.read(file);
                fresh = known == null ? defaults() : SafeFile.parse(known);
            } catch (InvalidConfigurationException e) {
                logger.severe(problem(file.getName(), defaults != null, e));
                fresh = defaults();
            } catch (IOException e) {
                logger.severe("Could not read " + file.getName() + (loaded ? ", what was read before stays in use: " : ": ") + e);
                if (loaded) {
                    return;
                }
                fresh = defaults();
            }
            loaded = true;
            replace(fresh);
        }
        flush();
    }

    private YamlConfiguration defaults() {
        return defaults == null ? new YamlConfiguration() : defaults.get();
    }

    /** Another version of the file, with the changes in it that are not written yet. */
    private void replace(YamlConfiguration fresh) {
        int before;
        int after;
        synchronized (this) {
            before = waiting.size();
            waiting.removeIf(c -> !c.in(fresh));
            after = waiting.size();
            yaml = fresh;
        }
        if (after < before) {
            logger.warning(file.getName() + ": " + (before - after) + " change(s) made in the game do not fit the version edited by hand and are not saved, please repeat them.");
        }
    }

    /** Write what could not be written before. */
    public void flush() {
        boolean some;
        synchronized (this) {
            some = !waiting.isEmpty();
        }
        if (some) {
            writer.execute(this::write);
        }
    }

    public synchronized <T> T get(Function<YamlConfiguration, T> what) {
        return what.apply(yaml);
    }

    /** Never waits for the disk. @return false when the change does not fit; then nothing happens */
    public boolean change(Change change) {
        synchronized (this) {
            if (!change.in(yaml)) {
                return false;
            }
            waiting.add(change);
        }
        writer.execute(this::write);
        return true;
    }

    private void write() {
        boolean byHand = false;
        synchronized (disk) {
            synchronized (this) {
                if (waiting.isEmpty()) {
                    return; // written together with an earlier change
                }
            }
            try {
                byte[] now = SafeFile.read(file);
                if (now != null && !Arrays.equals(now, known)) {
                    replace(SafeFile.parse(now));
                    known = now;
                    byHand = true;
                    logger.info(file.getName() + " was edited by hand: the edit is taken and stays in the file.");
                }
            } catch (InvalidConfigurationException e) {
                logger.warning(file.getName() + " was edited by hand and has an error: " + e.getMessage());
            } catch (IOException e) {
                later("read", e);
                return;
            }
            String text;
            int made;
            synchronized (this) {
                text = yaml.saveToString();
                made = waiting.size();
            }
            try {
                File copy = SafeFile.writeYaml(file, text);
                known = text.getBytes(StandardCharsets.UTF_8);
                synchronized (this) {
                    waiting.subList(0, made).clear(); // newer ones come at the end and are not in the file
                }
                if (copy != null) {
                    logger.warning(file.getName() + " had an error and was replaced. The old content is in " + copy.getName());
                }
            } catch (IOException e) {
                later("write", e);
            }
        }
        if (byHand) {
            taken.run();
        }
    }

    private void later(String what, IOException e) {
        logger.severe("Could not " + what + " " + file.getName() + ". The changes work but are not saved yet, they are written with the next change or /volcano reload: " + e);
    }
}
