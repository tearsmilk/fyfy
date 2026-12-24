package me.tearsmilk.startyfy.axe;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Undo files: FOLDER/PLAYER/NUMBER.undo and NUMBER.redo. The files are the list, so it survives a restart.
 * While an undo runs, its counterpart is written as NUMBER.part: after a crash that one is thrown away and the
 * undo can be repeated, because putting old blocks twice does no harm.
 */
final class UndoStore {

    private static final class Stacks {
        final Deque<File> undo = new ArrayDeque<>();
        final Deque<File> redo = new ArrayDeque<>();
        long last;
    }

    private final File folder;
    private final Map<UUID, Stacks> all = new ConcurrentHashMap<>();
    /** Who has got another UUID while the plugin runs: an action of his may still be going on. */
    private final Map<UUID, UUID> moved = new ConcurrentHashMap<>();
    volatile int keep = 30;

    UndoStore(File folder) {
        this.folder = folder;
    }

    /** Throws away what is older than this, and halves of undos. Before anything else. */
    void clean(long olderThan) {
        File[] players = folder.listFiles(File::isDirectory);
        for (File dir : players == null ? new File[0] : players) {
            File[] files = dir.listFiles();
            int left = 0;
            for (File f : files == null ? new File[0] : files) {
                if (f.getName().endsWith(".part") || f.lastModified() < olderThan) {
                    f.delete();
                } else {
                    left++;
                }
            }
            if (left == 0) {
                dir.delete();
            }
        }
    }

    private static long number(File f) {
        try {
            return Long.parseLong(f.getName().substring(0, f.getName().indexOf('.')));
        } catch (NumberFormatException | StringIndexOutOfBoundsException e) {
            return -1;
        }
    }

    private File dir(UUID id) {
        return new File(folder, id.toString());
    }

    private UUID now(UUID id) {
        return moved.getOrDefault(id, id);
    }

    /** Where this file of an action is now, that may have begun under another UUID. */
    private File now(UUID id, File file) {
        if (file == null || !moved.containsKey(id)) {
            return file;
        }
        UUID to = now(id);
        File there = new File(dir(to), file.getName());
        if (!file.exists() || file.equals(there)) {
            return there;
        }
        // begun just before the move, written after it
        String kind = file.getName().substring(file.getName().indexOf('.'));
        if (there.exists()) {
            there = new File(dir(to), ++stacks(to).last + kind);
        }
        dir(to).mkdirs();
        return file.renameTo(there) ? there : file;
    }

    /**
     * The undo files of one UUID become those of another and replace his. The folder changes its name in one step, so after a
     * crash it is done or can be done again.
     */
    synchronized void move(UUID from, UUID to) throws IOException {
        if (from.equals(to)) {
            return;
        }
        File a = dir(from);
        File b = dir(to);
        String[] files = a.list();
        if (files != null && files.length > 0) {
            String[] old = b.list();
            for (String f : old == null ? new String[0] : old) {
                Files.deleteIfExists(new File(b, f).toPath());
            }
            Files.deleteIfExists(b.toPath());
            Files.move(a.toPath(), b.toPath());
            try (FileChannel c = FileChannel.open(folder.toPath(), StandardOpenOption.READ)) {
                c.force(true);
            } catch (IOException e) {
                // Windows cannot do this with a folder and does not need it
            }
        }
        all.remove(from);
        all.remove(to);
        moved.remove(to);
        moved.replaceAll((k, v) -> v.equals(from) ? to : v);
        moved.put(from, to);
    }

    private Stacks stacks(UUID id) {
        return all.computeIfAbsent(id, k -> {
            Stacks s = new Stacks();
            File[] files = dir(id).listFiles();
            List<File> list = new ArrayList<>();
            for (File f : files == null ? new File[0] : files) {
                if (number(f) > 0) {
                    list.add(f);
                }
            }
            list.sort(Comparator.comparingLong(UndoStore::number));
            for (File f : list) {
                s.last = Math.max(s.last, number(f));
                if (f.getName().endsWith(".undo")) {
                    s.undo.push(f);
                } else if (f.getName().endsWith(".redo")) {
                    s.redo.push(f);
                }
            }
            return s;
        });
    }

    /** A new file name. @param kind "undo" or "part" */
    synchronized File fresh(UUID who, String kind) {
        UUID id = now(who);
        Stacks s = stacks(id);
        return new File(dir(id), ++s.last + "." + kind);
    }

    /** The newest file to take back, or null. It stays in the list until {@link #used}. */
    synchronized File top(UUID id, boolean redo) {
        Stacks s = stacks(now(id));
        return redo ? s.redo.peek() : s.undo.peek();
    }

    synchronized int count(UUID id, boolean redo) {
        Stacks s = stacks(now(id));
        return redo ? s.redo.size() : s.undo.size();
    }

    /** An action was done: what was undone before cannot be repeated any more. */
    synchronized void done(UUID id, File file) {
        File undo = now(id, file);
        Stacks s = stacks(now(id));
        s.redo.forEach(File::delete);
        s.redo.clear();
        push(s, undo);
    }

    private void push(Stacks s, File undo) {
        s.undo.remove(undo); // after a move the list was read while the action was still writing this file
        s.undo.push(undo);
        while (s.undo.size() > keep) {
            s.undo.removeLast().delete();
        }
    }

    /** The file was put back completely. @param opposite takes that back again, or null when nothing changed */
    synchronized void used(UUID id, File done, boolean redo, File back) {
        File file = now(id, done);
        File opposite = now(id, back);
        Stacks s = stacks(now(id));
        if (redo) {
            s.redo.remove(file);
            if (opposite != null) {
                push(s, opposite);
            }
        } else {
            s.undo.remove(file);
            if (opposite != null) {
                File named = new File(opposite.getParentFile(), number(opposite) + ".redo");
                if (opposite.renameTo(named)) {
                    s.redo.push(named);
                }
            }
        }
        file.delete();
    }

    /** Stopped half way: the old file stays for another try, after which the world is as if it had never stopped. */
    synchronized void half(UUID id, boolean redo, File back) {
        File opposite = now(id, back);
        if (opposite != null) {
            if (redo) {
                push(stacks(now(id)), opposite);
            } else {
                opposite.delete();
            }
        }
    }

    void forget(UUID id) {
        all.remove(id);
    }
}
