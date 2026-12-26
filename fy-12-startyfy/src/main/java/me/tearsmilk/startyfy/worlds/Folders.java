package me.tearsmilk.startyfy.worlds;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Copies, moves and deletes the folders of worlds. No Bukkit here. */
final class Folders {

    /** Belongs to the world itself and must not be there twice, or belongs to the players. */
    private static final Set<String> OWN = new HashSet<>(Arrays.asList("uid.dat", "session.lock", "level.dat", "level.dat_old", "playerdata", "players", "stats", "advancements",
            "datapacks", "DIM-1", "DIM1", "dimensions", "paper-world.yml", "icon.png"));

    private Folders() {}

    /** The folder that has the map ("region") in it: the folder itself, or somewhere below it. null = this is no world. */
    static File map(File folder) {
        return map(folder, 4);
    }

    private static File map(File f, int deep) {
        if (new File(f, "region").isDirectory()) {
            return f;
        }
        File[] in = deep == 0 ? null : f.listFiles(x -> x.isDirectory() && !Files.isSymbolicLink(x.toPath()));
        if (in != null) {
            Arrays.sort(in);
            for (String first : new String[] {"DIM-1", "DIM1", "dimensions", "minecraft", "overworld"}) {
                for (File x : in) {
                    File found = x.getName().equals(first) ? map(x, deep - 1) : null;
                    if (found != null) {
                        return found;
                    }
                }
            }
            for (File x : in) {
                File found = map(x, deep - 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Complete or not at all. @param all false = only the map, without what belongs to a world or to players */
    static void copy(File from, File to, boolean all) throws IOException {
        if (to.exists()) {
            throw new IOException(to + " is there already");
        }
        File part = new File(to.getPath() + ".part");
        delete(part);
        Path a = from.toPath();
        Path b = part.toPath();
        Files.createDirectories(b);
        boolean main = new File(from, "level.dat").exists(); // then "data" holds the maps and the scoreboard of a whole server
        Files.walkFileTree(a, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes at) throws IOException {
                if (!all && dir.getParent() != null && dir.getParent().equals(a) && (OWN.contains(dir.getFileName().toString()) || main && dir.getFileName().toString().equals("data"))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                Files.createDirectories(b.resolve(a.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes at) throws IOException {
                String name = file.getFileName().toString();
                if (at.isRegularFile() && !name.equals("uid.dat") && !name.equals("session.lock") && (all || !file.endsWith("paper/metadata.dat")) && (all || !file.getParent().equals(a) || !OWN.contains(name))) {
                    Files.copy(file, b.resolve(a.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        Files.move(b, to.toPath());
    }

    /** Also to another disk. */
    static void move(File from, File to) throws IOException {
        Files.createDirectories(to.getAbsoluteFile().getParentFile().toPath());
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            copy(from, to, true);
            delete(from);
        }
    }

    /** A link inside is removed, never followed. */
    static void delete(File what) throws IOException {
        if (!Files.exists(what.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(what.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes at) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null) {
                    throw e;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
