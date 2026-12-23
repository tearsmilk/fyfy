package me.tearsmilk.startyfy.axe;

import java.io.File;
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

    private Stacks stacks(UUID id) {
        return all.computeIfAbsent(id, k -> {
            Stacks s = new Stacks();
            File[] files = new File(folder, id.toString()).listFiles();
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
    synchronized File fresh(UUID id, String kind) {
        Stacks s = stacks(id);
        return new File(new File(folder, id.toString()), ++s.last + "." + kind);
    }

    /** The newest file to take back, or null. It stays in the list until {@link #used}. */
    synchronized File top(UUID id, boolean redo) {
        Stacks s = stacks(id);
        return redo ? s.redo.peek() : s.undo.peek();
    }

    synchronized int count(UUID id, boolean redo) {
        Stacks s = stacks(id);
        return redo ? s.redo.size() : s.undo.size();
    }

    /** An action was done: what was undone before cannot be repeated any more. */
    synchronized void done(UUID id, File undo) {
        Stacks s = stacks(id);
        s.redo.forEach(File::delete);
        s.redo.clear();
        push(s, undo);
    }

    private void push(Stacks s, File undo) {
        s.undo.push(undo);
        while (s.undo.size() > keep) {
            s.undo.removeLast().delete();
        }
    }

    /** The file was put back completely. @param opposite takes that back again, or null when nothing changed */
    synchronized void used(UUID id, File file, boolean redo, File opposite) {
        Stacks s = stacks(id);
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
    synchronized void half(UUID id, boolean redo, File opposite) {
        if (opposite != null) {
            if (redo) {
                push(stacks(id), opposite);
            } else {
                opposite.delete();
            }
        }
    }

    void forget(UUID id) {
        all.remove(id);
    }
}
