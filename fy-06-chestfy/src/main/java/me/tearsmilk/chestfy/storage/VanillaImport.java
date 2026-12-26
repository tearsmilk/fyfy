package me.tearsmilk.chestfy.storage;

import me.tearsmilk.chestfy.ChestFyPlugin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Moves the vanilla ender chest into the storage once per player. The order survives a crash
 * at any point: a copy on the disk, then the items move in memory (in one step, so nobody can
 * take them twice), then the storage file is written marked PENDING, then the player is saved
 * without them, then DONE. After a crash in the middle the storage already owns the items, so
 * only the leftovers in the vanilla chest are removed.
 */
public final class VanillaImport {

    private final ChestFyPlugin plugin;

    public VanillaImport(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Call on the player's thread while holding an acquire of the storage; keep it until the
     * future completes. Safe to call every time.
     *
     * @return the number of stacks moved now (0 when there is nothing to do), -1 when the import
     *         failed: the items are still in the vanilla chest and the storage must not be opened
     */
    public CompletableFuture<Integer> run(Player player, Storage storage) {
        synchronized (storage) {
            if (storage.imported() == Storage.Import.DONE) {
                return CompletableFuture.completedFuture(0);
            }
            CompletableFuture<Integer> running = storage.importing;
            if (running != null && !running.isDone()) {
                return running;
            }
            CompletableFuture<Integer> result = storage.importing = new CompletableFuture<>();
            if (storage.imported() == Storage.Import.PENDING) {
                plugin.storages().save(storage)
                        .thenCompose(ok -> ok ? plugin.storages().readImport(storage.owner())
                                : CompletableFuture.<Storage.Snapshot>completedFuture(null))
                        .thenAccept(copy -> clear(player, storage, copy, result));
            } else {
                start(player, storage, result);
            }
            return result;
        }
    }

    private void start(Player player, Storage storage, CompletableFuture<Integer> result) {
        ItemStack[] vanilla = player.getEnderChest().getContents();
        TreeMap<Integer, Storage.Held> found = new TreeMap<>();
        for (int i = 0; i < vanilla.length; i++) {
            if (!Storage.isEmpty(vanilla[i])) {
                found.put(i, new Storage.Held(vanilla[i].clone(), null));
            }
        }
        if (found.isEmpty()) {
            storage.imported(Storage.Import.DONE);
            plugin.storages().save(storage);
            result.complete(0);
            return;
        }
        Storage.Snapshot copy = new Storage.Snapshot(storage.owner(), player.getName(), 0, 0, 0, Storage.Import.DONE, 0L, found, 0L, Storage.NEW);
        plugin.storages().writeImport(copy).thenAccept(ok -> {
            if (!ok) {
                result.complete(-1);
                return;
            }
            plugin.sched().entity(player, () -> take(player, storage, copy, result), () -> result.complete(-1));
        });
    }

    private void take(Player player, Storage storage, Storage.Snapshot copy, CompletableFuture<Integer> result) {
        Inventory vanilla = player.getEnderChest();
        if (!matches(vanilla, copy)) { // somebody changed it meanwhile: start over next time
            result.complete(-1);
            return;
        }
        CompletableFuture<Boolean> written;
        synchronized (storage) {
            for (Map.Entry<Integer, Storage.Held> e : copy.items.entrySet()) {
                int slot = storage.get(e.getKey()) == null ? e.getKey() : storage.firstFree(0, Storage.MAX);
                storage.set(slot, e.getValue().item); // the slot limit does not matter here: nothing may be lost
                vanilla.setItem(e.getKey(), null);
            }
            storage.imported(Storage.Import.PENDING);
            written = plugin.storages().save(storage);
        }
        written.thenAccept(ok -> {
            if (ok) {
                plugin.sched().entity(player, () -> done(player, storage, copy.items.size(), result), () -> result.complete(-1));
            } else {
                // Not on the disk yet: the storage keeps the items in memory, stays PENDING and is written again.
                result.complete(-1);
            }
        });
    }

    /** A move was cut off after the storage had been written: what is still in the vanilla chest is a duplicate. */
    private void clear(Player player, Storage storage, Storage.Snapshot copy, CompletableFuture<Integer> result) {
        if (copy == null) {
            result.complete(-1);
            return;
        }
        plugin.sched().entity(player, () -> {
            Inventory vanilla = player.getEnderChest();
            for (Map.Entry<Integer, Storage.Held> e : copy.items.entrySet()) {
                if (same(vanilla.getItem(e.getKey()), e.getValue().item)) {
                    vanilla.setItem(e.getKey(), null);
                }
            }
            done(player, storage, 0, result);
        }, () -> result.complete(-1));
    }

    private void done(Player player, Storage storage, int moved, CompletableFuture<Integer> result) {
        player.saveData();
        storage.imported(Storage.Import.DONE);
        plugin.storages().save(storage);
        result.complete(moved);
    }

    private static boolean matches(Inventory vanilla, Storage.Snapshot copy) {
        for (int i = 0; i < vanilla.getSize(); i++) {
            ItemStack now = vanilla.getItem(i);
            Storage.Held held = copy.items.get(i);
            ItemStack then = held == null ? null : held.item;
            if (Storage.isEmpty(now) ? then != null : then == null || now.getAmount() != then.getAmount() || !now.isSimilar(then)) {
                return false;
            }
        }
        return true;
    }

    /** Type and amount only: a trip through the file may change harmless details of the data. */
    private static boolean same(ItemStack a, ItemStack b) {
        return !Storage.isEmpty(a) && a.getType() == b.getType() && a.getAmount() == b.getAmount();
    }
}
