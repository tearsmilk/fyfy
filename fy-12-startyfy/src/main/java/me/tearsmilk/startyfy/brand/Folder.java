package me.tearsmilk.startyfy.brand;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Takes the folder of the plugin over when it comes back under another name. The new folder appears whole or not at all,
 * and the old one is only renamed, never deleted.
 */
public final class Folder {

    /** Nothing was there to be moved. */
    public static final int NOTHING = -1;
    /** In the new folder: its data came from the old one, whatever is left of that. */
    static final String DONE = "data/taken-over.txt";

    private Folder() {}

    /**
     * @param old  plugins/StartyFy
     * @param now  plugins/OTHER
     * @param time for the new name of the old folder
     * @return how many files were taken over, or {@link #NOTHING}
     * @throws IOException then the old folder is untouched and there is no new one: the plugin must not start with empty data
     */
    public static int take(File old, File now, long time, Consumer<String> log) throws IOException {
        Path from = old.toPath();
        Path to = now.toPath();
        if (from.equals(to) || !Files.isDirectory(from) || Files.exists(to.resolve(DONE))) {
            return NOTHING;
        }
        if (!empty(to)) {
            if (empty(from.resolve("data"))) { // only settings there, nothing of a player
                return NOTHING;
            }
            if (!empty(to.resolve("data"))) {
                throw new IOException("both folders, " + old.getName() + " and " + now.getName() + ", have data of players. Decide which one is right and rename the other one");
            }
        }
        Path copy = to.resolveSibling(now.getName() + ".copying");
        delete(copy); // the server died the last time
        long[] sum = new long[2];
        walk(from, (p, a) -> {
            sum[0]++;
            sum[1] += a.size();
        });
        if (!empty(to)) { // somebody has put settings there before the first start: they must not cost him the data
            Path aside = to.resolveSibling(now.getName() + "-before-move-" + time);
            Files.move(to, aside);
            log.accept("The folder " + now.getName() + " had only settings and no data of players. It is kept as " + aside.getFileName() + ", the settings of " + old.getName() + " are used");
        }
        Files.deleteIfExists(to);
        if (from.toFile().getUsableSpace() < sum[1] + (64L << 20)) { // no room for two: a rename is safe as well, only without the old one beside it
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
            done(to, old.getName());
            log.accept("There is no room for a copy on the disk, the folder " + old.getName() + " is renamed to " + now.getName());
            return (int) sum[0];
        }
        try {
            copy(from, copy);
            check(from, copy);
            done(copy, old.getName());
        } catch (IOException e) {
            delete(copy);
            throw e;
        }
        Files.move(copy, to, StandardCopyOption.ATOMIC_MOVE);
        Path kept = from.resolveSibling(old.getName() + "-moved-" + time);
        try {
            Files.move(from, kept);
            log.accept("All " + sum[0] + " files of the folder " + old.getName() + " are in " + now.getName() + " now. The old folder is kept as " + kept.getFileName());
        } catch (IOException e) { // it is not looked at again, the new one is there
            log.accept("All " + sum[0] + " files of the folder " + old.getName() + " are in " + now.getName() + " now. The old folder could not be renamed (" + e.getMessage() + "), it is not used any more");
        }
        return (int) sum[0];
    }

    private static void done(Path folder, String from) throws IOException {
        Files.createDirectories(folder.resolve(DONE).getParent());
        Files.write(folder.resolve(DONE), ("The data of this folder came from the folder " + from + ". Do not delete this file.\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Other jars with this very plugin in it under another name: the server starts only one of them, and nobody knows
     * which one it will be the next time.
     */
    public static java.util.List<String> twins(File plugins, String main, String name) {
        java.util.List<String> out = new java.util.ArrayList<>();
        File[] jars = plugins.listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".jar"));
        for (File jar : jars == null ? new File[0] : jars) {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar)) {
                java.util.zip.ZipEntry about = zip.getEntry("plugin.yml");
                if (about == null) {
                    continue;
                }
                byte[] text = new byte[1 << 16];
                int n;
                try (InputStream in = zip.getInputStream(about)) {
                    n = fill(in, text);
                }
                String yml = new String(text, 0, n, java.nio.charset.StandardCharsets.UTF_8);
                if (yml.matches("(?s)(.*\\n)?main:\\s*" + java.util.regex.Pattern.quote(main) + "\\s.*") && !yml.matches("(?s)(.*\\n)?name:\\s*" + java.util.regex.Pattern.quote(name) + "\\s.*")) {
                    out.add(jar.getName());
                }
            } catch (IOException e) {
                // not a jar the server could load either
            }
        }
        return out;
    }

    private static boolean empty(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return true;
        }
        try (java.util.stream.Stream<Path> all = Files.list(dir)) {
            return !all.findAny().isPresent();
        }
    }

    private interface Each {
        void on(Path file, BasicFileAttributes attributes) throws IOException;
    }

    private static void walk(Path root, Each file) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) throws IOException {
                file.on(p, a);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) throws IOException {
                Files.copy(p, to.resolve(from.relativize(p).toString()), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Byte by byte. */
    private static void check(Path from, Path to) throws IOException {
        walk(from, (p, a) -> {
            Path other = to.resolve(from.relativize(p).toString());
            if (a.isSymbolicLink()) {
                return;
            }
            if (Files.size(other) != Files.size(p) || !same(p, other)) {
                throw new IOException("the copy of " + p + " is not the same");
            }
        });
    }

    private static boolean same(Path a, Path b) throws IOException {
        byte[] x = new byte[1 << 16];
        byte[] y = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(a); InputStream other = Files.newInputStream(b)) {
            while (true) {
                int n = fill(in, x);
                if (n != fill(other, y)) {
                    return false;
                }
                if (n < x.length) {
                    Arrays.fill(x, n, x.length, (byte) 0);
                    Arrays.fill(y, n, y.length, (byte) 0);
                }
                if (!Arrays.equals(x, y)) {
                    return false;
                }
                if (n < x.length) {
                    return true;
                }
            }
        }
    }

    private static int fill(InputStream in, byte[] to) throws IOException {
        int n = 0;
        while (n < to.length) {
            int more = in.read(to, n, to.length - n);
            if (more < 0) {
                break;
            }
            n += more;
        }
        return n;
    }

    private static void delete(Path dir) throws IOException {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) throws IOException {
                Files.delete(p);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path p, IOException e) throws IOException {
                Files.delete(p);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
