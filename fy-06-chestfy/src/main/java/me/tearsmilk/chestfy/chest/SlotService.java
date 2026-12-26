package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** How many slots a storage has. Items above that number stay where they are and can only be taken. */
public final class SlotService {

    private static final String PERMISSION = "chestfy.slots.";

    private final ChestFyPlugin plugin;
    private int second; // global thread only

    public SlotService(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Usable slots: 0 .. capacity-1. Start amount, extra slots and permission slots, cut by the limit. */
    public int capacity(Storage storage) {
        return capacityWith(storage, 0);
    }

    /** The capacity after giving this many more slots. */
    public int capacityWith(Storage storage, int more) {
        long own;
        long permission;
        synchronized (storage) {
            own = (long) own(storage) + more;
            permission = storage.permission();
        }
        long total = plugin.settings().permissionAsMinimum ? Math.max(own, permission) : own + permission;
        return (int) Math.max(0L, Math.min(total, limit()));
    }

    /** How many more slots may be added before the limit. */
    public int room(Storage storage) {
        return Math.max(0, limit() - capacity(storage));
    }

    private int limit() {
        int limit = plugin.settings().slotLimit;
        return limit > 0 ? limit : Storage.MAX;
    }

    /** Slots without the permission ones: the start amount plus bought and given ones. */
    public int own(Storage storage) {
        return (int) Math.max(0L, Math.min(Storage.MAX, (long) plugin.settings().startSlots + storage.extra()));
    }

    /** How many slots may still be bought or given. In minimum mode the rank does not use up the limit. */
    public int ownRoom(Storage storage) {
        synchronized (storage) {
            long used = (long) own(storage) + (plugin.settings().permissionAsMinimum ? 0 : storage.permission());
            return (int) Math.max(0L, limit() - used);
        }
    }

    /** The smallest number of new slots that makes the storage larger; more than 1 only while a rank gives more (minimum mode). */
    public int neededToGrow(Storage storage) {
        synchronized (storage) {
            return plugin.settings().permissionAsMinimum ? Math.max(0, storage.permission() - own(storage)) + 1 : 1;
        }
    }

    /** Add slots up to the limit. Under the storage lock. @return how many were added */
    public int give(Storage storage, int amount) {
        int given = Math.min(amount, ownRoom(storage));
        change(storage, own(storage) + given);
        return given;
    }

    /**
     * Take bought and given slots, the start amount last; permission slots stay. Items are not
     * touched, see {@link #capacity}. Under the storage lock. @return how many were taken
     */
    public int take(Storage storage, int amount) {
        int taken = Math.min(amount, own(storage));
        change(storage, own(storage) - taken);
        return taken;
    }

    /** Make the total this large if the permission slots allow it. Under the storage lock. */
    public void total(Storage storage, int total) {
        long wanted = Math.min(total, limit());
        change(storage, (int) Math.max(0L, plugin.settings().permissionAsMinimum ? wanted : wanted - storage.permission()));
    }

    /** Given slots go before bought ones; who loses bought ones gets their price step back too. */
    private void change(Storage storage, int own) {
        int extra = own - plugin.settings().startSlots;
        if (extra < storage.extra()) {
            storage.purchased(boughtLeft(storage.extra(), storage.purchased(), extra));
        }
        storage.extra(extra);
    }

    /**
     * Change slot numbers of any player, online or offline, for example
     * {@code edit(id, s -> s.extra(s.extra() + 10))}. Runs under the storage lock on an unknown
     * thread; completes with the new capacity after the change is on the disk and open menus
     * have been told to redraw. Fails with BrokenStorageException when the file is unreadable.
     */
    public CompletableFuture<Integer> edit(UUID owner, Consumer<Storage> change) {
        return plugin.storages().with(owner, storage -> {
            change.accept(storage);
            plugin.sessions().refresh(storage);
            return capacity(storage);
        });
    }

    /** Bought slots left when the extra ones go down from before to after: given ones go first, the start amount last. */
    static int boughtLeft(int before, int bought, int after) {
        int given = Math.max(0, before - bought);
        return Math.max(0, bought - Math.max(0, before - after - given));
    }

    // ---- slots by permission -----------------------------------------------------------------

    /** Remember the permission slots of an online owner. On the player's thread. */
    public void updatePermission(Player owner, Storage storage) {
        storage.permission(permissionSlots(owner));
    }

    /**
     * The largest chestfy.slots.&lt;n&gt; of the player. Only permissions that were really given are
     * listed by the server, so operators and "*" do not get slots out of nowhere.
     */
    private static int permissionSlots(Player player) {
        int best = 0;
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            String name = info.getPermission();
            if (info.getValue() && name.regionMatches(true, 0, PERMISSION, 0, PERMISSION.length())) {
                try {
                    best = Math.max(best, Integer.parseInt(name.substring(PERMISSION.length())));
                } catch (NumberFormatException e) {
                    // chestfy.slots.* or a typo
                }
            }
        }
        return Math.min(best, Storage.MAX);
    }

    /** Call every second: each online player is looked at once per slots.permission-check seconds, not all at once. */
    public void checkPermissions() {
        int period = plugin.settings().permissionCheck;
        if (period <= 0) {
            return;
        }
        second = (second + 1) % period;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (Math.floorMod(id.hashCode(), period) == second && plugin.storages().loaded(id) != null) {
                plugin.storages().acquire(id).whenComplete((storage, error) -> {
                    if (error == null) {
                        plugin.sched().entity(player, () -> {
                            int before = storage.permission();
                            updatePermission(player, storage);
                            if (storage.permission() != before) {
                                plugin.sessions().refresh(storage);
                            }
                            plugin.storages().release(storage);
                        }, () -> plugin.storages().release(storage));
                    }
                });
            }
        }
    }
}
