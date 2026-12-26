package me.tearsmilk.chestfy.storage;

import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The storage of one player: the only truth about its items and slot numbers. Open menus are
 * just pictures of it. There is at most one live object per owner, handed out by
 * {@link StorageManager}; change it only while holding an acquire.
 *
 * <p>Every method locks this object. Several steps that belong together (look, then move)
 * must be wrapped into {@code synchronized (storage)}; never send messages, resolve placeholders
 * or lock a second storage inside. Items are sparse and copied both ways.
 */
public final class Storage {

    /** The one-time move of the vanilla ender chest. PENDING: stored here, not yet cleared there. */
    public enum Import { NONE, PENDING, DONE }

    /** Highest slot number, so that sums never overflow. */
    public static final int MAX = 1_000_000_000;

    private final UUID owner;
    private final TreeMap<Integer, Held> items = new TreeMap<>();
    private final Map<Integer, Long> stamps = new HashMap<>();
    private String name = "";
    private int extra;
    private int purchased;
    private int permission;
    private Import imported = Import.NONE;
    private long payment;
    private volatile long revision; // written under the lock
    private volatile long saved;
    /** The last write failed. */
    volatile boolean failed;
    /** The game version the file on the disk is from, as a data version; {@link #NEW} without a file. File thread only. */
    int game = NEW;
    static final int NEW = -1;
    /** The running move of the vanilla chest, guarded by this. */
    CompletableFuture<Integer> importing;

    Storage(UUID owner) {
        this.owner = owner;
    }

    public UUID owner() {
        return owner;
    }

    // ---- items ---------------------------------------------------------------

    /** A copy of the item in this slot (numbered from 0), or null. */
    public synchronized ItemStack get(int slot) {
        Held held = items.get(slot);
        return held == null ? null : held.item.clone();
    }

    /** Put a copy into the slot, whatever was there. Null and air empty it. Limits are checked by the caller. */
    public synchronized void set(int slot, ItemStack item) {
        if (slot < 0 || slot >= MAX) {
            throw new IllegalArgumentException("slot " + slot);
        }
        if (isEmpty(item)) {
            if (items.remove(slot) == null) {
                return;
            }
        } else {
            items.put(slot, new Held(item.clone(), null));
        }
        stamps.put(slot, ++revision);
    }

    /** Changes whenever the slot changes: tells whether a menu still shows what is stored. */
    public synchronized long stamp(int slot) {
        return stamps.getOrDefault(slot, 0L);
    }

    /** Occupied slot numbers in ascending order. */
    public synchronized List<Integer> occupied() {
        return new ArrayList<>(items.keySet());
    }

    public synchronized int used() {
        return items.size();
    }

    /** The highest occupied slot number, -1 when empty. */
    public synchronized int last() {
        return items.isEmpty() ? -1 : items.lastKey();
    }

    /** The first empty slot in [from, to), or -1. */
    public synchronized int firstFree(int from, int to) {
        int slot = Math.max(0, from);
        for (int taken : items.tailMap(slot).keySet()) {
            if (taken != slot) {
                break;
            }
            slot++;
        }
        return slot < to ? slot : -1;
    }

    /** Take everything out at once (sorting, dropping on death). The caller owns the returned items. */
    public synchronized TreeMap<Integer, ItemStack> drain() {
        TreeMap<Integer, ItemStack> all = new TreeMap<>();
        for (int slot : occupied()) {
            all.put(slot, items.get(slot).item);
            set(slot, null);
        }
        return all;
    }

    public static boolean isEmpty(ItemStack item) {
        return item == null || item.getAmount() <= 0 || item.getType().isAir();
    }

    // ---- slot numbers ----------------------------------------------------------

    /** Slots bought or given on top of the start amount; negative after take-slots or set-slots. */
    public synchronized int extra() {
        return extra;
    }

    public synchronized void extra(int value) {
        if (extra != value) {
            extra = clamp(value);
            revision++;
        }
    }

    /** How many slots were paid for; a price may grow with it. */
    public synchronized int purchased() {
        return purchased;
    }

    public synchronized void purchased(int value) {
        if (purchased != value) {
            purchased = Math.max(0, clamp(value));
            revision++;
        }
    }

    /** Slots by permission as last seen online, so that an offline owner keeps them. */
    public synchronized int permission() {
        return permission;
    }

    public synchronized void permission(int value) {
        if (permission != value) {
            permission = Math.max(0, clamp(value));
            revision++;
        }
    }

    private static int clamp(int value) {
        return Math.max(-MAX, Math.min(MAX, value));
    }

    // ---- the rest ----------------------------------------------------------------

    /** The last known name of the owner. */
    public synchronized String name() {
        return name;
    }

    public synchronized void name(String value) {
        if (!name.equals(value)) {
            name = value;
            revision++;
        }
    }

    public synchronized Import imported() {
        return imported;
    }

    public synchronized void imported(Import value) {
        if (imported != value) {
            imported = value;
            revision++;
        }
    }

    /** The number of the last purchase that gave slots here, see BuiltInEconomy. Numbers only grow. */
    public synchronized long payment() {
        return payment;
    }

    public synchronized void payment(long number) {
        if (payment != number) {
            payment = number;
            revision++;
        }
    }

    /** Whether memory is ahead of the disk. Takes no lock: the manager asks while holding its own. */
    public boolean dirty() {
        return saved != revision;
    }

    /** Changes with every change of the storage. */
    public long revision() {
        return revision;
    }

    boolean isSaved(long revision) {
        return saved >= revision;
    }

    synchronized void saved(long revision) {
        saved = Math.max(saved, revision);
    }

    synchronized Snapshot snapshot() {
        for (Held held : items.values()) {
            held.freeze();
        }
        return new Snapshot(owner, name, extra, purchased, permission, imported, payment, new TreeMap<>(items), revision, NEW);
    }

    /** Nothing that anybody would miss. */
    synchronized boolean isEmpty() {
        return items.isEmpty() && extra == 0 && purchased == 0 && imported == Import.NONE;
    }

    /** Everything as in this snapshot, for a player with a new id; open menus see that the slots have changed. */
    synchronized void become(Snapshot s) {
        for (int slot : occupied()) {
            if (items.get(slot) != s.items.get(slot)) {
                stamps.put(slot, ++revision);
            }
        }
        for (int slot : s.items.keySet()) {
            stamps.put(slot, ++revision);
        }
        items.clear();
        items.putAll(s.items);
        name = s.name;
        extra = s.extra;
        purchased = s.purchased;
        permission = s.permission;
        imported = s.imported;
        payment = s.payment;
        revision++;
    }

    /**
     * Two storages of one player as one. Nothing is lost: a stack whose slot is taken goes to the first free one, whatever the limit is.
     *
     * @param owner who has it all
     */
    static Snapshot merge(Snapshot old, Snapshot now, UUID owner) {
        TreeMap<Integer, Held> all = new TreeMap<>(now.items);
        int free = 0;
        for (Map.Entry<Integer, Held> e : old.items.entrySet()) {
            int slot = e.getKey();
            if (all.containsKey(slot)) {
                while (all.containsKey(free) || old.items.containsKey(free)) {
                    free++;
                }
                slot = free;
            }
            all.put(slot, e.getValue());
        }
        // The vanilla chest he has from now on is the one of the old id, so the state of its import counts.
        Import imported = old.imported == Import.NONE && now.imported == Import.PENDING ? now.imported : old.imported;
        return new Snapshot(owner, now.name.isEmpty() ? old.name : now.name, clamp((long) old.extra + now.extra), clamp((long) old.purchased + now.purchased),
                Math.max(old.permission, now.permission), imported, Math.max(old.payment, now.payment), all, 0L, NEW);
    }

    private static int clamp(long value) {
        return (int) Math.max(-MAX, Math.min(MAX, value));
    }

    static Storage of(Snapshot s) {
        Storage storage = new Storage(s.owner);
        storage.name = s.name;
        storage.extra = s.extra;
        storage.purchased = s.purchased;
        storage.permission = s.permission;
        storage.imported = s.imported;
        storage.payment = s.payment;
        storage.game = s.game;
        storage.items.putAll(s.items);
        return storage;
    }

    /**
     * One stored stack. It never changes: another amount is another object. So its bytes are made
     * once, on the file thread, and a save of a huge storage costs only what is new in it.
     */
    static final class Held {
        final ItemStack item;
        /** A copy for the file thread, until the bytes exist. */
        private volatile ItemStack frozen;
        private volatile ItemCodec bytes;

        Held(ItemStack item, ItemCodec bytes) {
            this.item = item;
            this.bytes = bytes;
        }

        /** Under the storage lock, before the file thread gets this. */
        void freeze() {
            if (bytes == null && frozen == null) {
                frozen = item.clone();
            }
        }

        /** On the file thread. */
        ItemCodec bytes() throws IOException {
            if (bytes == null) {
                bytes = ItemCodec.encode(frozen == null ? item : frozen);
                frozen = null;
            }
            return bytes;
        }
    }

    /** Everything that goes into the file, frozen at one moment. */
    static final class Snapshot {
        final UUID owner;
        final String name;
        final int extra;
        final int purchased;
        final int permission;
        final Import imported;
        final long payment;
        final TreeMap<Integer, Held> items;
        final long revision;
        /** For a snapshot out of a file: the game version it was written on, 0 when the file does not say. */
        final int game;

        Snapshot(UUID owner, String name, int extra, int purchased, int permission, Import imported,
                 long payment, TreeMap<Integer, Held> items, long revision, int game) {
            this.owner = owner;
            this.name = name;
            this.extra = extra;
            this.purchased = purchased;
            this.permission = permission;
            this.imported = imported;
            this.payment = payment;
            this.items = items;
            this.revision = revision;
            this.game = game;
        }
    }
}
