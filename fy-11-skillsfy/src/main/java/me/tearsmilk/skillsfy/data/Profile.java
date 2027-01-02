package me.tearsmilk.skillsfy.data;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.function.Predicate;

import me.tearsmilk.skillsfy.util.SafeFile;

/** The data of one player in memory. Every method on any thread. */
public final class Profile {

    public final UUID id;
    private final File file;
    private volatile Data data;
    /** Why the file could not be read. Then nothing is ever written over it. */
    final String broken;

    /** Held while writing the file, so that a newer version is never overwritten by an older one. */
    private final Object disk = new Object();
    private long saved;
    volatile long lastUsed = System.currentTimeMillis();

    /** Told after each change, so that one that was already forgotten is saved all the same. */
    java.util.function.Consumer<Profile> keep = p -> { };

    Profile(UUID id, File file, Data data, String broken) {
        this.id = id;
        this.file = file;
        this.data = data.freeze();
        this.broken = broken;
        this.saved = data.rev;
    }

    /** What is known now. It never changes; ask again for newer values. No lock, cheap enough for every hit. */
    public Data view() {
        return data;
    }

    /** The file has an error: everything is empty and cannot be changed until somebody repairs it. */
    public boolean isBroken() {
        return broken != null;
    }

    /**
     * Changes the data all at once. Saved within data.save-seconds; use {@link DataService#saved} when it must be on the disk first.
     * @param editor gets a copy; false = forget the changes. It must not call edit itself.
     * @return whether it was changed
     */
    public synchronized boolean edit(Predicate<Data> editor) {
        if (broken != null) {
            return false;
        }
        Data next = data.copy();
        if (!editor.test(next)) {
            return false;
        }
        next.rev = data.rev + 1;
        data = next.freeze();
        lastUsed = System.currentTimeMillis();
        keep.accept(this);
        return true;
    }

    /** An edit that is on the disk when this returns true, together with what is needed to take it back. */
    synchronized boolean exchange(Predicate<Data> editor) throws IOException {
        Data before = data;
        boolean done = edit(d -> {
            if (!editor.test(d)) {
                return false;
            }
            d.seq = before.seq + 1;
            d.bound.add(new Bound(d.seq, before, d));
            return true;
        });
        if (done) {
            try {
                save();
            } catch (IOException e) {
                Data back = before.copy();
                back.rev = data.rev + 1;
                data = back.freeze();
                throw e;
            }
        }
        return done;
    }

    /** @param seq the last exchange the inventory of the player knows. @return how many exchanges were taken back */
    synchronized int settle(long seq) {
        Data now = data;
        if (now.bound.isEmpty()) {
            if (seq > now.seq) { // the data is older than the inventory: numbers must go on from there
                edit(d -> {
                    d.seq = seq;
                    return true;
                });
            }
            return 0;
        }
        int[] undone = {0};
        edit(d -> {
            for (int i = d.bound.size() - 1; i >= 0; i--) {
                if (d.bound.get(i).seq > seq) {
                    d.bound.get(i).undo(d);
                    undone[0]++;
                }
            }
            d.bound.clear();
            d.seq = Math.max(d.seq, seq);
            return true;
        });
        return undone[0];
    }

    public boolean dirty() {
        synchronized (disk) {
            return broken == null && data.rev != saved;
        }
    }

    /** Writes the newest version now, on this thread. */
    void save() throws IOException {
        synchronized (disk) {
            Data d = data;
            if (broken == null && d.rev != saved) {
                SafeFile.write(file, d.write());
                saved = d.rev;
            }
        }
    }
}
