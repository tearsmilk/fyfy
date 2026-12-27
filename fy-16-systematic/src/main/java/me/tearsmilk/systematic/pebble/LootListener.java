package me.tearsmilk.systematic.pebble;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.PebbleLootEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataHolder;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Pebbles in the chests of all structures of the game, and in the vaults of the trial chambers. */
public final class LootListener implements Listener {

    private static final NamespacedKey ROLLED = new NamespacedKey("systematic", "pebbles-rolled");
    private final SystematicPlugin plugin;
    private final Pebble pebble;
    private volatile LootRules rules;

    public LootListener(SystematicPlugin plugin, Pebble pebble) {
        this.plugin = plugin;
        this.pebble = pebble;
    }

    public void rules(LootRules rules) {
        this.rules = rules;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLoot(LootGenerateEvent e) {
        NamespacedKey table = e.getLootTable().getKey();
        InventoryHolder holder = e.getInventoryHolder();
        if (e.isPlugin() || holder == null || !LootRules.chest(table.getNamespace(), table.getKey()) || !first(holder)) {
            return;
        }
        ItemStack found = roll(table, e.getEntity());
        if (found != null) {
            List<ItemStack> loot = new ArrayList<>(e.getLoot());
            loot.add(found);
            e.setLoot(loot);
        }
    }

    /** Paper can be told to fill chests again and again; pebbles come only the first time. */
    private boolean first(InventoryHolder holder) {
        if (!plugin.pebbles().settings().getBoolean("loot-once", true)) {
            return true;
        }
        if (holder instanceof PersistentDataHolder data && data.getPersistentDataContainer().has(ROLLED, PersistentDataType.BYTE)) {
            return false;
        }
        if (holder instanceof Entity minecart) {
            minecart.getPersistentDataContainer().set(ROLLED, PersistentDataType.BYTE, (byte) 1);
        } else if (holder instanceof TileState block) {
            plugin.sched().globalLater(() -> { // now it is just being filled
                if (block.getBlock().getState(false) instanceof TileState now && now.getType() == block.getType()) {
                    now.getPersistentDataContainer().set(ROLLED, PersistentDataType.BYTE, (byte) 1);
                }
            }, 1);
        }
        return true;
    }

    /** Vaults, also the ominous ones: they throw their loot out. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVault(BlockDispenseLootEvent e) {
        NamespacedKey table = e.getLootTable() == null ? null : e.getLootTable().getKey();
        if (table != null && LootRules.chest(table.getNamespace(), table.getKey())) {
            ItemStack found = roll(table, e.getPlayer());
            if (found != null) {
                List<ItemStack> loot = new ArrayList<>(e.getDispensedLoot());
                loot.add(found);
                e.setDispensedLoot(loot);
            }
        }
    }

    private ItemStack roll(NamespacedKey table, Entity finder) {
        int n = plugin.pebbles().isReady() ? rules.roll(table.getKey(), ThreadLocalRandom.current()) : 0;
        if (n == 0) {
            return null;
        }
        PebbleLootEvent event = new PebbleLootEvent(table, finder, n);
        if (!event.callEvent()) {
            return null;
        }
        if (finder instanceof Player p) {
            plugin.pebbles().exchange().found(p, event.getAmount(), table.getKey());
        }
        return pebble.create(event.getAmount());
    }
}
