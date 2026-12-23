package me.tearsmilk.chestfy.storage;

import me.tearsmilk.chestfy.util.Disk;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.CRC32;

/**
 * Loads, shares and saves storages. All file work happens on one thread in the order it was
 * asked for. A storage stays in memory while somebody holds it or while it is not on the disk
 * yet, so a quick quit and rejoin or a second viewer always gets the same live object.
 *
 * <p>Futures complete on the file thread or on the calling one: hop to the player's thread
 * before touching a player, and never wait for them on a server thread.
 */
public final class StorageManager {

    /** Copies of files from older game versions, per player. */
    private static final int OLD_VERSIONS = 3;

    private static final class Entry {
        /** Who asked while the file was being read. Not one shared future: that would serve the last one first. */
        final Queue<CompletableFuture<Storage>> waiting = new ArrayDeque<>();
        boolean served;
        Storage storage;
        int users;
    }

    private final Path data;
    private final Path old;
    private final Path broken;
    private final Path imports;
    private final Logger logger;
    private final Map<UUID, Entry> entries = new HashMap<>(); // guarded by this
    private final Object writing = new Object();
    private volatile Consumer<Storage> afterSnapshot = storage -> { };
    private volatile Consumer<Storage> afterLoad = storage -> { };
    private volatile Runnable beforeWrite = () -> { };
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> new Thread(task, "ChestFy storage"));

    public StorageManager(File folder, Logger logger) {
        this.data = folder.toPath().resolve("data");
        this.old = data.resolve("old");
        this.broken = folder.toPath().resolve("broken");
        this.imports = folder.toPath().resolve("imports");
        this.logger = logger;
    }

    /**
     * Called with every save, on the thread that asks for it and possibly under the storage lock,
     * when the state to write has been taken: a move that got into it has marked its session by then.
     */
    public void onSave(Consumer<Storage> hook) {
        this.afterSnapshot = hook;
    }

    /**
     * Both run on the file thread. Set once, before the first storage is asked for.
     *
     * @param afterLoad   for each storage from the disk, before anybody gets it
     * @param beforeWrite before each file is written: what the storage relies on goes to the disk first
     */
    public void onDisk(Consumer<Storage> afterLoad, Runnable beforeWrite) {
        this.afterLoad = afterLoad;
        this.beforeWrite = beforeWrite;
    }

    /**
     * Get the storage and keep it in memory until {@link #release}. Every successful acquire
     * needs exactly one release. When the file cannot be read, the future fails with
     * {@link BrokenStorageException}, nothing is held and the file stays untouched.
     * Who asks first is served first: "set 10" and "give 5" must not change places.
     */
    public synchronized CompletableFuture<Storage> acquire(UUID owner) {
        Entry entry = entries.get(owner);
        if (entry == null) {
            if (io.isShutdown()) {
                CompletableFuture<Storage> closed = new CompletableFuture<>();
                closed.completeExceptionally(new IllegalStateException("the plugin is stopping"));
                return closed;
            }
            Entry fresh = entry = new Entry();
            entries.put(owner, fresh);
            io.execute(() -> load(owner, fresh));
        }
        entry.users++;
        if (entry.served) {
            return CompletableFuture.completedFuture(entry.storage);
        }
        CompletableFuture<Storage> mine = new CompletableFuture<>();
        entry.waiting.add(mine);
        return mine;
    }

    /** Give back one acquire. Unsaved changes are written, the storage leaves memory afterwards. */
    public void release(Storage storage) {
        synchronized (this) {
            Entry entry = entries.get(storage.owner());
            if (entry == null || entry.storage != storage || entry.users <= 0) {
                logger.warning("Storage of " + storage.owner() + " was released twice");
                return;
            }
            entry.users--;
        }
        if (storage.dirty()) {
            save(storage);
        } else {
            evict(storage);
        }
    }

    /** The storage if it is in memory right now (always so for online players soon after joining), or null. */
    public synchronized Storage loaded(UUID owner) {
        Entry entry = entries.get(owner);
        return entry == null ? null : entry.storage;
    }

    /** Whether this player has a storage in memory or on the disk. Reads the disk: not for server threads. */
    public boolean exists(UUID owner) {
        return loaded(owner) != null || Files.exists(file(owner));
    }

    /**
     * Do something with a storage, online or offline, and complete after the change is on the
     * disk. The action runs under the storage lock on an unknown thread: no Bukkit calls in it.
     */
    public <T> CompletableFuture<T> with(UUID owner, Function<Storage, T> action) {
        CompletableFuture<T> done = new CompletableFuture<>();
        acquire(owner).whenComplete((storage, error) -> {
            if (error != null) {
                done.completeExceptionally(error);
                return;
            }
            T result = null;
            Throwable failed = null;
            try {
                synchronized (storage) {
                    result = action.apply(storage);
                }
            } catch (RuntimeException | Error e) {
                failed = e;
            }
            T value = result;
            Throwable problem = failed;
            CompletableFuture<Boolean> written = storage.dirty() ? save(storage) : CompletableFuture.completedFuture(true);
            written.whenComplete((ok, ignored) -> {
                release(storage);
                if (problem != null) {
                    done.completeExceptionally(problem);
                } else {
                    done.complete(value);
                }
            });
        });
        return done;
    }

    /**
     * Freeze the current state and write it. Snapshots are queued under the storage lock, so an
     * older one can never overwrite a newer one.
     *
     * @return true once the state (or a newer one) is on the disk; false when writing failed,
     *         then it stays in memory and is tried again
     */
    public CompletableFuture<Boolean> save(Storage storage) {
        CompletableFuture<Boolean> done = saveAlone(storage);
        afterSnapshot.accept(storage);
        return done;
    }

    /** {@link #save} without the hook, for the hook itself. */
    public CompletableFuture<Boolean> saveAlone(Storage storage) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        Runnable late = null;
        synchronized (storage) {
            Storage.Snapshot snapshot = storage.snapshot();
            Runnable task = () -> {
                boolean ok = write(storage, snapshot);
                if (ok) {
                    evict(storage);
                }
                done.complete(ok);
            };
            try {
                io.execute(task);
            } catch (RejectedExecutionException e) {
                late = task; // the plugin is stopping
            }
        }
        if (late != null) { // outside of the storage lock, because writing takes the locks the other way round
            late.run();
        }
        return done;
    }

    /** Try again what could not be written before; called by a timer. */
    public void retry() {
        for (Storage storage : live()) {
            if (storage.failed) {
                save(storage);
            }
        }
    }

    /** Write everything and stop. Blocks until the disk has it. */
    public void shutdown() {
        for (Storage storage : live()) {
            if (storage.dirty()) {
                save(storage);
            }
        }
        synchronized (this) { // acquire looks at it under the same lock
            io.shutdown();
        }
        try {
            if (!io.awaitTermination(60, TimeUnit.SECONDS)) {
                logger.severe("Storages are still being written after 60 seconds, the disk is too slow or stuck");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (Storage storage : live()) {
            if (storage.dirty()) {
                logger.severe("Storage of " + storage.name() + " (" + storage.owner() + ") could not be saved");
            }
        }
    }

    private synchronized List<Storage> live() {
        List<Storage> all = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (entry.storage != null) {
                all.add(entry.storage);
            }
        }
        return all;
    }

    private synchronized void evict(Storage storage) {
        Entry entry = entries.get(storage.owner());
        if (entry != null && entry.storage == storage && entry.users == 0 && !storage.dirty()) {
            entries.remove(storage.owner());
        }
    }

    // ---- file thread ---------------------------------------------------------------

    private Path file(UUID owner) {
        return data.resolve(owner + ".cfy");
    }

    private void load(UUID owner, Entry entry) {
        Path file = file(owner);
        Storage storage;
        byte[] bytes = null;
        try {
            try {
                bytes = Files.readAllBytes(file);
                storage = Storage.of(StorageCodec.read(bytes, owner));
            } catch (NoSuchFileException e) {
                storage = new Storage(owner);
            }
        } catch (IOException | RuntimeException | Error e) {
            synchronized (this) {
                entries.remove(owner);
            }
            logger.log(Level.SEVERE, "Storage " + file + " cannot be read and stays closed: " + e.getMessage()
                    + ". The file is not touched" + backup(owner, bytes));
            BrokenStorageException refusal = new BrokenStorageException(owner, e);
            for (CompletableFuture<Storage> one : entry.waiting) { // nobody can join any more, the entry is gone
                one.completeExceptionally(refusal);
            }
            return;
        }
        afterLoad.accept(storage);
        synchronized (this) {
            entry.storage = storage;
        }
        while (true) {
            CompletableFuture<Storage> next;
            synchronized (this) {
                next = entry.waiting.poll();
                if (next == null) {
                    entry.served = true;
                    return;
                }
            }
            next.complete(storage);
        }
    }

    private String backup(UUID owner, byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        CRC32 crc = new CRC32();
        crc.update(bytes);
        Path copy = broken.resolve(owner + "-" + Long.toHexString(crc.getValue()) + ".cfy");
        try {
            Disk.folder(broken);
            if (!Files.exists(copy)) {
                Files.write(copy, bytes);
            }
            return ", a copy is in " + copy;
        } catch (IOException e) {
            return ", but a copy could not be made: " + e.getMessage();
        }
    }

    private boolean write(Storage storage, Storage.Snapshot snapshot) {
        try {
            synchronized (writing) { // only a save while stopping comes from another thread
                if (storage.isSaved(snapshot.revision)) {
                    return true;
                }
                beforeWrite.run();
                keepOld(storage);
                StorageCodec.write(file(snapshot.owner), snapshot);
                storage.game = StorageCodec.game();
                storage.saved(snapshot.revision);
            }
            storage.failed = false;
            return true;
        } catch (IOException | RuntimeException | Error e) {
            storage.failed = true;
            logger.log(Level.SEVERE, "Storage of " + snapshot.name + " (" + snapshot.owner
                    + ") was not written, it stays in memory and will be tried again", e);
            return false;
        }
    }

    /**
     * The first save after an update of the game replaces the file by one the old version cannot read.
     * Keep the old one as data/old/&lt;data version&gt;/&lt;uuid&gt;.cfy, for the last three versions.
     */
    private void keepOld(Storage storage) {
        if (storage.game == Storage.NEW || storage.game >= StorageCodec.game()) {
            return;
        }
        Path file = file(storage.owner());
        Path copy = old.resolve(String.valueOf(storage.game)).resolve(file.getFileName());
        try {
            if (!Files.exists(copy)) {
                Disk.replace(copy, Files.readAllBytes(file));
            }
            List<Integer> versions = new ArrayList<>();
            try (DirectoryStream<Path> folders = Files.newDirectoryStream(old)) {
                for (Path folder : folders) {
                    if (folder.getFileName().toString().matches("\\d{1,9}") && Files.exists(folder.resolve(file.getFileName()))) {
                        versions.add(Integer.parseInt(folder.getFileName().toString()));
                    }
                }
            }
            Collections.sort(versions);
            for (int i = 0; i < versions.size() - OLD_VERSIONS; i++) {
                Files.deleteIfExists(old.resolve(String.valueOf(versions.get(i))).resolve(file.getFileName()));
            }
        } catch (IOException | RuntimeException e) { // no reason to keep the items of today off the disk
            logger.log(Level.WARNING, "No copy of the old " + file + " could be made", e);
        }
    }

    // ---- copies of vanilla ender chests ------------------------------------------------

    /** Keep a copy of the vanilla chest before anything is moved. False: it is not on the disk, do not move. */
    CompletableFuture<Boolean> writeImport(Storage.Snapshot copy) {
        return CompletableFuture.supplyAsync(() -> {
            Path file = imports.resolve(copy.owner + ".cfy");
            try {
                if (Files.exists(file)) {
                    Files.move(file, imports.resolve(copy.owner + "-" + Files.getLastModifiedTime(file).toMillis() + ".cfy"));
                }
                StorageCodec.write(file, copy);
                return true;
            } catch (IOException | RuntimeException | Error e) {
                logger.log(Level.SEVERE, "The vanilla ender chest of " + copy.name + " was not imported: no copy could be written", e);
                return false;
            }
        }, io);
    }

    /** The copy made by {@link #writeImport}, or null. */
    CompletableFuture<Storage.Snapshot> readImport(UUID owner) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return StorageCodec.read(Files.readAllBytes(imports.resolve(owner + ".cfy")), owner);
            } catch (IOException | RuntimeException | Error e) {
                logger.warning("The copy of the vanilla ender chest of " + owner + " cannot be read: " + e.getMessage());
                return null;
            }
        }, io);
    }
}
