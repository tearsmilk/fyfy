package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

/** rules.on-death: drop. The items join the usual drops, so grave plugins collect them too. */
public final class DeathDrop implements Listener {

    private final ChestFyPlugin plugin;

    public DeathDrop(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** ignoreCancelled: on Paper another plugin may cancel a death. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.settings().dropOnDeath || event.getKeepInventory()) {
            return;
        }
        Player player = event.getEntity();
        // An online player keeps the storage loaded, and quitting runs on this same thread.
        Storage storage = plugin.storages().loaded(player.getUniqueId());
        if (storage == null) {
            return; // unreadable or not loaded yet: nothing is known, nothing is dropped
        }
        event.getDrops().addAll(storage.drain().values());
        if (storage.dirty()) {
            plugin.storages().save(storage);
            plugin.sessions().refresh(storage);
        }
    }
}
