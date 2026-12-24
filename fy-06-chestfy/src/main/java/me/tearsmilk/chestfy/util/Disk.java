package me.tearsmilk.chestfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Files that must survive a crash or a power cut: after {@link #replace} there is the old or the new one, never half of one. */
public final class Disk {

    private Disk() {}

    /** Write next to the old file, flush to the disk, swap in at once. */
    public static void replace(Path file, byte[] bytes) throws IOException {
        folder(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        // The new name is on the disk only when the folder is; Windows neither allows nor needs this.
        try (FileChannel folder = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
            folder.force(true);
        } catch (IOException ignored) {
            // the content itself is safe already
        }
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

    /** Files.createDirectories fails on a link to a folder on older Java, and hosts like to link data folders. */
    public static void folder(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            Files.createDirectories(folder);
        }
    }
}
