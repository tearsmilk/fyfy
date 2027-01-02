package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.BrokenStorageException;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/** Who has which storage open, and what online players hold in memory. */
public final class Sessions {

    private final ChestFyPlugin plugin;
    private final Map<UUID, Session> open = new ConcurrentHashMap<>();
    private final Set<UUID> opening = ConcurrentHashMap.newKeySet();
    /** The storage every online player keeps loaded from join to quit. */
    private final Map<UUID, Storage> resident = new ConcurrentHashMap<>();

    public Sessions(ChestFyPlugin plugin) {
        this.plugin = plugin;
        plugin.storages().onSave(this::saveViewers);
    }

    public Session of(Player viewer) {
        return open.get(viewer.getUniqueId());
    }

    // ---- join and quit --------------------------------------------------------------

    /** Load the storage of an online player, import the vanilla chest when allowed. On the player's thread. */
    public void join(Player player) {
        UUID id = player.getUniqueId();
        plugin.storages().acquire(id).whenComplete((storage, error) -> {
            if (error == null) { // a broken file was reported by the loader; the player is told on opening
                plugin.sched().entity(player, () -> {
                    if (resident.putIfAbsent(id, storage) != null) {
                        plugin.storages().release(storage);
                        return;
                    }
                    storage.name(player.getName());
                    plugin.slots().updatePermission(player, storage);
                    if (plugin.settings().importVanilla && player.hasPermission("chestfy.use")) {
                        importVanilla(player);
                    }
                }, () -> plugin.storages().release(storage));
            }
        });
    }

    public void quit(Player player) {
        Session session = open.get(player.getUniqueId());
        if (session != null) {
            end(session);
        }
        Storage storage = resident.remove(player.getUniqueId());
        if (storage != null) {
            plugin.storages().release(storage);
        }
    }

    /** Move the vanilla chest of an online player if that never happened. On the player's thread; also for the import command. */
    public void importVanilla(Player player) {
        plugin.storages().acquire(player.getUniqueId()).whenComplete((storage, error) -> {
            if (error == null) {
                plugin.sched().entity(player, () -> plugin.vanillaImport().run(player, storage).whenComplete((moved, failed) -> {
                    plugin.storages().release(storage);
                    if (moved != null && moved > 0) {
                        refresh(storage);
                        plugin.sched().entity(player, () -> plugin.messages().send(player, "import.done", "amount", String.valueOf(moved)));
                    }
                }), () -> plugin.storages().release(storage));
            }
        });
    }

    // ---- opening ----------------------------------------------------------------------

    /**
     * Open a storage, own or foreign, online or offline. The caller has checked who may look
     * into foreign ones. On the viewer's thread, outside of an inventory click.
     *
     * @param page from 0; too large values show the last page
     */
    public void open(Player viewer, UUID owner, int page) {
        open(viewer, owner, page, plugin.rules()::denyOpen, null, "");
    }

    /** Back to a storage that was open a moment ago, now with a search or without. No new cooldown. */
    void reopen(Player viewer, UUID owner, Predicate<ItemStack> filter, String text) {
        open(viewer, owner, 0, plugin.rules()::denyWorld, filter, text);
    }

    /** Back to the own storage from a menu that was opened out of it. No new cooldown either. */
    public void back(Player viewer, int page) {
        open(viewer, viewer.getUniqueId(), page, plugin.rules()::denyWorld, null, "");
    }

    private void open(Player viewer, UUID owner, int page, Function<Player, String> rule, Predicate<ItemStack> filter, String text) {
        UUID id = viewer.getUniqueId();
        boolean own = id.equals(owner);
        String refusal = own ? rule.apply(viewer) : null;
        if (refusal != null) {
            plugin.messages().send(viewer, refusal, "seconds", plugin.rules().secondsLeft(viewer));
            return;
        }
        if (!opening.add(id)) {
            return; // still loading after the first click
        }
        plugin.storages().acquire(owner).whenComplete((storage, error) -> {
            if (error != null) {
                opening.remove(id);
                plugin.sched().entity(viewer, () -> plugin.messages().send(viewer,
                        error instanceof BrokenStorageException ? "open.broken" : "open.failed"), () -> { });
                return;
            }
            Runnable gone = () -> {
                opening.remove(id);
                plugin.storages().release(storage);
            };
            plugin.sched().entity(viewer, () -> {
                if (own) {
                    plugin.slots().updatePermission(viewer, storage);
                }
                if (!own || !plugin.settings().importVanilla) {
                    show(viewer, storage, page, filter, text);
                    return;
                }
                plugin.vanillaImport().run(viewer, storage).whenComplete((moved, failed) -> plugin.sched().entity(viewer, () -> {
                    if (moved == null || moved < 0) {
                        gone.run();
                        plugin.messages().send(viewer, "import.failed");
                    } else {
                        show(viewer, storage, page, filter, text);
                    }
                }, gone));
            }, gone);
        });
    }

    /** The session takes over the acquire of the storage. */
    private void show(Player viewer, Storage storage, int page, Predicate<ItemStack> filter, String text) {
        opening.remove(viewer.getUniqueId());
        if (viewer.isDead()) {
            plugin.storages().release(storage);
            return;
        }
        Session session = new Session(viewer, storage, plugin.settings().rows);
        session.page = page;
        session.filter = filter;
        session.filterText = text;
        viewer.closeInventory(); // ends a previous session and gives the cursor item back
        Session old = open.put(viewer.getUniqueId(), session);
        if (old != null) {
            finish(old);
        }
        if (plugin.chestMenu().show(session)) {
            plugin.icons().sound(viewer, "open");
        } else {
            end(session);
        }
    }

    // ---- closing ----------------------------------------------------------------------

    /** The server closed an inventory of this viewer; page turns replace the inventory first and do not end up here. */
    void closed(Player viewer, Inventory inventory) {
        Session session = open.get(viewer.getUniqueId());
        if (session != null && inventory.equals(session.inventory)) {
            if (!viewer.isDead()) { // a leaving player would drop the cursor item on the ground; a dead one must
                ClickEngine.returnCursor(viewer);
                plugin.icons().sound(viewer, "close");
                saveViewer(session); // in one step with the storage
            }
            end(session);
        }
    }

    /** Forget the session, save and give the storage back. Does not touch the inventory. */
    void end(Session session) {
        if (open.remove(session.viewerId(), session)) {
            finish(session);
        }
    }

    private void finish(Session session) {
        session.inventory = null;
        if (session.storage.dirty()) {
            plugin.storages().save(session.storage);
        }
        plugin.storages().release(session.storage);
    }

    /**
     * Write the inventory of a viewer who moved items, so that a crash never brings back an old
     * inventory next to a new storage. The server does not save the item on the cursor, so that
     * one lies in a free slot while the file is written. On the viewer's thread.
     *
     * @return false when there is no free slot for the cursor item: then it has to wait
     */
    private boolean saveViewer(Session session) {
        if (!session.touched || !plugin.settings().savePlayer) {
            session.touched = false;
            return true;
        }
        Player viewer = session.viewer;
        ItemStack cursor = viewer.getItemOnCursor();
        if (Storage.isEmpty(cursor)) {
            session.touched = false;
            viewer.saveData();
            return true;
        }
        int free = viewer.getInventory().firstEmpty();
        if (free < 0) {
            return false;
        }
        session.touched = false;
        viewer.getInventory().setItem(free, cursor.clone());
        try {
            viewer.saveData();
        } finally {
            viewer.getInventory().setItem(free, null);
        }
        return true;
    }

    /**
     * Whoever has a storage saved (a second viewer, a command, a purchase), the inventories of
     * everybody who moved items in it must follow. Called by the manager with each save. On the
     * main thread they are written right here; otherwise each on its thread a moment later,
     * together with the storage as it is then.
     */
    private void saveViewers(Storage storage) {
        boolean here = !plugin.sched().isFolia() && Bukkit.isPrimaryThread();
        for (Session session : open.values()) {
            if (session.storage != storage || !session.touched) {
                continue;
            }
            if (here) {
                saveViewer(session);
                continue;
            }
            plugin.sched().entity(session.viewer, () -> {
                if (open.get(session.viewerId()) != session || !session.touched) {
                    return;
                }
                if (!plugin.sched().isFolia()) {
                    plugin.storages().save(storage); // comes back here on the main thread
                } else if (saveViewer(session) && storage.dirty()) {
                    plugin.storages().saveAlone(storage);
                }
            }, () -> { });
        }
    }

    /** Save open storages together with their viewers. While an item hangs on the cursor of a full inventory the pair waits. */
    public void saveOpen() {
        for (Session session : open.values()) {
            plugin.sched().entity(session.viewer, () -> {
                if (open.get(session.viewerId()) == session && session.touched && saveViewer(session)) {
                    plugin.storages().save(session.storage);
                }
            }, () -> { });
        }
    }

    /** Redraw every open menu of this storage on its viewer's thread. From any thread. */
    public void refresh(Storage storage) {
        for (Session session : open.values()) {
            if (session.storage == storage) {
                refresh(session);
            }
        }
    }

    void refreshOthers(Session changed) {
        for (Session session : open.values()) {
            if (session.storage == changed.storage && session != changed) {
                refresh(session);
            }
        }
    }

    private void refresh(Session session) {
        plugin.sched().entity(session.viewer, () -> {
            if (open.get(session.viewerId()) == session) {
                plugin.chestMenu().redraw(session);
            }
        }, () -> { });
    }

    /** Close every menu on its own thread (reload). */
    public void closeAll() {
        for (Session session : open.values()) {
            plugin.sched().entity(session.viewer, () -> {
                if (open.get(session.viewerId()) == session) {
                    session.viewer.closeInventory();
                }
            }, () -> { });
        }
    }

    /** The plugin stops: events and schedulers no longer work, so everything is done here and now. */
    public void shutdown() {
        for (Session session : new ArrayList<>(open.values())) {
            try {
                session.viewer.closeInventory();
            } catch (RuntimeException | Error e) {
                // Folia while stopping: the server closes the inventories itself
            }
            end(session);
            if (session.touched && plugin.settings().savePlayer && !plugin.sched().isFolia()) {
                session.viewer.saveData();
            }
        }
        for (UUID id : new ArrayList<>(resident.keySet())) {
            plugin.storages().release(resident.remove(id));
        }
    }
}
