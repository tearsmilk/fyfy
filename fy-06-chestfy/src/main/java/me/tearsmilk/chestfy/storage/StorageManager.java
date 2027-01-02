package me.tearsmilk.chestfy.storage;

import me.tearsmilk.chestfy.util.Disk;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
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
    private final Path moves;
    /** Moves that are decided but not finished on the disk, null until the folder was read. Guarded by writing. */
    private List<Path> unfinished;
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
        this.moves = folder.toPath().resolve("moves");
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
        synchronized (this) {
            if (entry.storage != null || entries.get(owner) != entry) {
                return; // a move was faster
            }
        }
        Path file = file(owner);
        Storage storage;
        byte[] bytes = null;
        try {
            finishMoves(owner);
            try {
                bytes = Files.readAllBytes(file);
                storage = Storage.of(StorageCodec.read(bytes, owner));
            } catch (NoSuchFileException e) {
                storage = fresh(owner);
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
                finishMoves(snapshot.owner);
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

    // ---- a player with a new id ---------------------------------------------------------

    /**
     * Everything of one id goes to another one, in memory and on the disk. If both have something, both is kept.
     *
     * <p>Two files change, and a crash in between may neither lose nor double an item. So the result is written
     * to moves/OLD_NEW.cfy first. From then on the move is decided, and whoever needs one of the two files
     * finishes it before: the new file is written, the old one goes to data/moved, then the note is deleted.
     *
     * @return false when there was nothing to move; fails when one of the two cannot be read, then nothing has changed
     */
    public CompletableFuture<Boolean> move(UUID from, UUID to) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    done.complete(moveNow(from, to));
                } catch (IOException | RuntimeException | Error e) {
                    done.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            done.completeExceptionally(e);
        }
        return done;
    }

    private boolean moveNow(UUID from, UUID to) throws IOException {
        synchronized (writing) {
            finishMoves(from);
            finishMoves(to);
        }
        boolean known;
        synchronized (this) {
            known = entries.containsKey(from);
        }
        if (!known && !Files.exists(file(from))) {
            afterLoad.accept(fresh(from)); // paid for the first slots right before a crash
            return false;
        }
        Storage old = hold(from);
        try {
            Storage now = hold(to);
            try {
                return merge(old, now);
            } finally {
                release(now);
            }
        } finally {
            release(old);
        }
    }

    private boolean merge(Storage old, Storage now) throws IOException {
        synchronized (writing) {
            Path file = file(old.owner());
            synchronized (old) { // the only place with two storages locked, and only on the file thread
                synchronized (now) {
                    if (old.isEmpty() && !Files.exists(file)) {
                        return false;
                    }
                    beforeWrite.run();
                    Storage.Snapshot was = old.snapshot();
                    Storage.Snapshot all = Storage.merge(was, now.snapshot(), now.owner());
                    if (was.imported == Storage.Import.PENDING) { // the list of what may still lie in the vanilla chest
                        Storage.Snapshot copy = StorageCodec.read(Files.readAllBytes(imports.resolve(was.owner + ".cfy")), was.owner);
                        StorageCodec.write(imports.resolve(all.owner + ".cfy"), new Storage.Snapshot(all.owner, copy.name, 0, 0, 0,
                                Storage.Import.DONE, 0L, copy.items, 0L, Storage.NEW));
                    }
                    if (!was.items.isEmpty() && now.used() > 0) {
                        logger.info("Both " + was.owner + " (" + was.items.size() + " stacks) and " + all.owner + " (" + now.used()
                                + " stacks) have an ender chest. All of it is in the one of " + all.owner + " now, stacks whose slot was taken lie in the first free ones");
                    }
                    keepOld(now);
                    Path note = moves.resolve(was.owner + "_" + all.owner + ".cfy");
                    StorageCodec.write(note, all);
                    unfinished.add(note);
                    now.become(all);
                    old.become(empty(was.owner, was.payment));
                    now.failed = true; // until the note is worked off
                }
            }
            old.saved(old.revision());
            finishMoves(now.owner());
            now.saved(now.revision());
            now.game = StorageCodec.game();
            now.failed = false;
            old.game = Storage.NEW;
            return true;
        }
    }

    private static Storage.Snapshot empty(UUID owner, long payment) {
        return new Storage.Snapshot(owner, "", 0, 0, 0, Storage.Import.NONE, payment, new TreeMap<>(), 0L, Storage.NEW);
    }

    /** No file. When his storage has gone to another id, the purchases it knew are still done and must not be paid back. */
    private Storage fresh(UUID owner) throws IOException {
        long payment = 0L;
        Path moved = data.resolve("moved");
        if (Files.isDirectory(moved)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(moved, owner + "-*.cfy")) {
                for (Path file : files) {
                    try {
                        payment = Math.max(payment, StorageCodec.read(Files.readAllBytes(file), owner).payment);
                    } catch (IOException | RuntimeException e) {
                        logger.warning(file + " cannot be read: " + e.getMessage());
                    }
                }
            }
        }
        return Storage.of(empty(owner, payment));
    }

    /** Like acquire, on the file thread: read now, not after everything that waits. */
    private Storage hold(UUID owner) throws IOException {
        Entry entry;
        synchronized (this) {
            entry = entries.computeIfAbsent(owner, id -> new Entry());
            entry.users++;
        }
        load(owner, entry);
        synchronized (this) {
            if (entry.storage == null) {
                throw new IOException("the storage of " + owner + " cannot be read, see above");
            }
            return entry.storage;
        }
    }

    /** Bring decided moves to their end. Fails when one of this player cannot be finished: his files must not be used then. */
    private void finishMoves(UUID owner) throws IOException {
        synchronized (writing) {
            if (unfinished == null) {
                List<Path> found = new ArrayList<>();
                if (Files.isDirectory(moves)) {
                    try (DirectoryStream<Path> notes = Files.newDirectoryStream(moves, "*.cfy")) {
                        notes.forEach(found::add);
                    }
                }
                unfinished = found;
            }
            for (Path note : new ArrayList<>(unfinished)) {
                try {
                    finish(note);
                    unfinished.remove(note);
                } catch (IOException | RuntimeException e) {
                    if (note.getFileName().toString().contains(owner.toString())) {
                        throw new IOException("the move " + note + " cannot be finished: " + e.getMessage(), e);
                    }
                }
            }
        }
    }

    /** Can be repeated from any point: the new file is not used by anybody before the note is gone. */
    private void finish(Path note) throws IOException {
        String[] ids = note.getFileName().toString().replace(".cfy", "").split("_");
        UUID from = UUID.fromString(ids[0]);
        UUID to = UUID.fromString(ids[1]);
        byte[] all = Files.readAllBytes(note);
        StorageCodec.read(all, to);
        Disk.replace(file(to), all);
        if (Files.exists(file(from))) {
            Path moved = data.resolve("moved");
            Disk.folder(moved);
            Files.move(file(from), moved.resolve(from + "-" + System.currentTimeMillis() + ".cfy"), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.delete(note);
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
