package me.tearsmilk.systematic.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Writes a file so that after a crash there is either the old or the new version, never half of it. */
public final class SafeFile {

    private SafeFile() {}

    /**
     * The same for a YAML file the owner may edit: one with a mistake in it is kept as NAME-broken-TIME.yml before it is replaced.
     * One that cannot be read at all is not replaced.
     *
     * @return that copy, or null
     */
    public static synchronized File writeYaml(File file, String text) throws IOException {
        File copy = null;
        byte[] now = read(file);
        try {
            parse(now);
        } catch (InvalidConfigurationException e) {
            copy = copy(file, now, "broken");
        }
        write(file, text);
        return copy;
    }

    /** Keep this content of the file beside it as NAME-WORD-TIME.yml. */
    public static File copy(File file, byte[] content, String word) throws IOException {
        String start = file.getName().replace(".yml", "") + "-" + word + "-";
        long time = System.currentTimeMillis();
        File copy = new File(file.getParentFile(), start + time + ".yml");
        while (copy.exists()) {
            copy = new File(file.getParentFile(), start + ++time + ".yml");
        }
        Files.write(copy.toPath(), content);
        return copy;
    }

    /** Null when there is no such file. */
    public static byte[] read(File file) throws IOException {
        return file.exists() ? Files.readAllBytes(file.toPath()) : null;
    }

    /** @throws InvalidConfigurationException when it is not UTF-8: letters would be lost for ever when the file is written again */
    public static String text(byte[] content) throws InvalidConfigurationException {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            throw new InvalidConfigurationException("it is not saved as UTF-8, save it as UTF-8 in your text editor");
        }
    }

    /** Empty when there is no content. */
    public static YamlConfiguration parse(byte[] content) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        if (content != null) {
            yaml.loadFromString(text(content));
        }
        return yaml;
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
