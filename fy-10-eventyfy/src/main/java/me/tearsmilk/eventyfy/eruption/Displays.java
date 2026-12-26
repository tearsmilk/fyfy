package me.tearsmilk.eventyfy.eruption;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.util.Mark;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

/**
 * Items and blocks that are only pictures: what they stand for is kept in memory and handed over by the plugin.
 * Nothing in the game can pick them up, and a picture that another plugin has put into an inventory vanishes there.
 */
public final class Displays implements Listener {

    private static final int NEVER = 32767; // the game itself reads this delay as "can never be picked up"

    private final Mark key;

    public Displays(EventyFyPlugin plugin) {
        key = new Mark(plugin, "picture");
    }

    /** On the thread that owns the place. */
    Item item(Location at, ItemStack look, Vector speed) {
        ItemStack marked = look.clone();
        marked.setAmount(1);
        ItemMeta meta = marked.getItemMeta();
        if (meta != null) {
            key.set(meta.getPersistentDataContainer(), PersistentDataType.BYTE, (byte) 1);
            marked.setItemMeta(meta);
        }
        Item e = at.getWorld().dropItem(at, marked);
        e.setPersistent(false);
        e.setPickupDelay(NEVER);
        e.setInvulnerable(true);
        e.setSilent(true);
        e.setVelocity(speed);
        return e;
    }

    @SuppressWarnings("deprecation")
    public FallingBlock block(Location at, org.bukkit.block.data.BlockData look, Vector speed) {
        FallingBlock e = at.getWorld().spawnFallingBlock(at, look);
        e.setPersistent(false);
        key.set(e.getPersistentDataContainer(), PersistentDataType.BYTE, (byte) 1);
        e.setDropItem(false);
        e.setHurtEntities(false);
        e.setInvulnerable(true);
        e.setVelocity(speed);
        return e;
    }

    /** One line of text in the air. */
    public ArmorStand label(Location at, String text) {
        ArmorStand e = (ArmorStand) at.getWorld().spawnEntity(at, EntityType.ARMOR_STAND);
        e.setVisible(false);
        e.setMarker(true);
        e.setPersistent(false);
        e.setGravity(false);
        e.setInvulnerable(true);
        key.set(e.getPersistentDataContainer(), PersistentDataType.BYTE, (byte) 1);
        e.setCustomName(text);
        e.setCustomNameVisible(true);
        return e;
    }

    public boolean ours(ItemStack item) {
        ItemMeta meta = item == null || !item.hasItemMeta() ? null : item.getItemMeta();
        return meta != null && key.has(meta.getPersistentDataContainer(), PersistentDataType.BYTE);
    }

    boolean ours(Entity e) {
        return e instanceof Item ? ours(((Item) e).getItemStack()) : key.has(e.getPersistentDataContainer(), PersistentDataType.BYTE);
    }

    // ---------------------------------------------------------------- nobody else touches them

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(ItemSpawnEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(false); // regions that forbid dropping things do not forbid a picture
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (ours(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickupAgain(EntityPickupItemEvent event) {
        onPickup(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHopper(InventoryPickupItemEvent event) {
        if (ours(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMerge(ItemMergeEvent event) {
        if (ours(event.getEntity()) || ours(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDespawn(ItemDespawnEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player) && ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPortal(EntityPortalEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLanding(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock && ours(event.getEntity())) {
            event.setCancelled(true); // a bomb never becomes a block
            event.getEntity().remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRod(PlayerFishEvent event) {
        if (event.getCaught() != null && ours(event.getCaught())) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- pictures that got into an inventory

    void clean(Inventory inventory) {
        if (inventory == null) {
            return;
        }
        ItemStack[] all = inventory.getContents();
        for (int i = 0; i < all.length; i++) {
            if (ours(all[i])) {
                inventory.setItem(i, null);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (ours(event.getItem())) {
            event.setCancelled(true);
            clean(event.getPlayer().getInventory());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        HumanEntity who = event.getWhoClicked();
        if (ours(event.getCurrentItem())) {
            event.setCancelled(true);
            event.setCurrentItem(null);
        }
        if (ours(event.getCursor())) {
            event.setCancelled(true);
            who.setItemOnCursor(null);
        }
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        clean(event.getInventory());
        clean(event.getPlayer().getInventory());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        clean(event.getPlayer().getInventory());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (ours(event.getItemDrop())) {
            event.getItemDrop().remove();
        }
    }
}
