package me.tearsmilk.startyfy.identity;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * The files of the server about one player: things, statistics, advancements. First both sides are copied to a backup, then
 * the new place is written from the backup and the old files go. Every step can be done again after a crash, the backup is
 * not touched any more once it is complete.
 */
final class PlayerFiles {

    private static final String[] KINDS = {"data", "stats", "advancements"};
    private static final String[][] ENDINGS = {{".dat", ".dat_old"}, {".json"}, {".json"}};

    private final File world;
    private final File backups;
    /** For tests: called between the steps. */
    Runnable step = () -> { };

    /** @param world the folder with level.dat */
    PlayerFiles(File world, File backups) {
        this.world = world;
        this.backups = backups;
    }

    /** The folder with level.dat for the folder of the first world: new versions give one deeper inside. */
    static File root(File world) {
        File f = world.getAbsoluteFile();
        for (int i = 0; i < 5 && f != null; i++, f = f.getParentFile()) {
            if (new File(f, "level.dat").isFile()) {
                return f;
            }
        }
        return world;
    }

    /** Since 26.1 the three folders are together in "players". */
    File folder(String kind) {
        File together = new File(world, "players");
        return together.isDirectory() ? new File(together, kind) : new File(world, kind.equals("data") ? "playerdata" : kind);
    }

    File data(UUID id) {
        return new File(folder("data"), id + ".dat");
    }

    /** For the log: what is there now. */
    String found(UUID id) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < KINDS.length; k++) {
            for (String end : ENDINGS[k]) {
                File f = new File(folder(KINDS[k]), id + end);
                if (f.isFile()) {
                    b.append(b.length() == 0 ? "" : ", ").append(KINDS[k]).append(end).append(' ').append(f.length()).append(" bytes");
                }
            }
        }
        return b.length() == 0 ? "nothing" : b.toString();
    }

    /** Whether he had anything under the old UUID, as the backup says. */
    boolean played(Move m) {
        return any(m.from, new File(backup(m), "from"));
    }

    File backup(Move m) {
        return new File(backups, m.number + "-" + m.name.replaceAll("[^A-Za-z0-9_]", "_"));
    }

    /** @return whether the new UUID had things of its own, which are only in the backup now */
    boolean move(Move m) throws IOException {
        File backup = backup(m);
        File complete = new File(backup, "complete");
        if (!complete.isFile()) {
            save(m.from, new File(backup, "from"));
            step.run();
            save(m.to, new File(backup, "to"));
            step.run();
            Files.write(complete.toPath(), (m.name + " " + m.from + " -> " + m.to + "\n").getBytes("UTF-8"), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE, StandardOpenOption.SYNC);
            step.run();
        }
        if (!any(m.from, new File(backup, "from"))) {
            return false; // he has never played: what the other side has stays
        }
        for (int k = 0; k < KINDS.length; k++) {
            for (String end : ENDINGS[k]) {
                File from = new File(new File(new File(backup, "from"), KINDS[k]), m.from + end);
                File to = new File(folder(KINDS[k]), m.to + end);
                if (from.isFile()) {
                    copy(from, to);
                } else {
                    Files.deleteIfExists(to.toPath());
                }
                step.run();
            }
        }
        for (int k = 0; k < KINDS.length; k++) {
            for (String end : ENDINGS[k]) {
                Files.deleteIfExists(new File(folder(KINDS[k]), m.from + end).toPath());
                step.run();
            }
        }
        return any(m.to, new File(backup, "to"));
    }

    private void save(UUID id, File into) throws IOException {
        for (int k = 0; k < KINDS.length; k++) {
            for (String end : ENDINGS[k]) {
                File from = new File(folder(KINDS[k]), id + end);
                File to = new File(new File(into, KINDS[k]), id + end);
                if (from.isFile()) {
                    copy(from, to);
                } else {
                    Files.deleteIfExists(to.toPath()); // from a try that a crash has cut
                }
            }
        }
    }

    private static boolean any(UUID id, File saved) {
        for (int k = 0; k < KINDS.length; k++) {
            for (String end : ENDINGS[k]) {
                if (new File(new File(saved, KINDS[k]), id + end).isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Complete or not at all, on the disk when it returns. */
    private static void copy(File from, File to) throws IOException {
        Files.createDirectories(to.getParentFile().toPath());
        File part = new File(to.getPath() + ".moving");
        Files.copy(from.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING);
        try (FileChannel c = FileChannel.open(part.toPath(), StandardOpenOption.WRITE)) {
            c.force(true);
        }
        try {
            Files.move(part.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
