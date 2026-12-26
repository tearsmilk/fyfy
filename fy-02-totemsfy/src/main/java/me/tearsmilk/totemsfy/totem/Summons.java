package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.persistence.PersistentDataType;

/** Temporary allies. They are never saved to disk, drop nothing and cannot hurt their owner. */
public final class Summons implements Listener {

    private final TotemsFyPlugin plugin;
    private final NamespacedKey ownerKey;

    public Summons(TotemsFyPlugin plugin) {
        this.plugin = plugin;
        this.ownerKey = new NamespacedKey(plugin, "owner");
    }

    public void summon(Player owner, EntityType type, Location at, LivingEntity target, int ticks) {
        Entity e = at.getWorld().spawnEntity(at, type);
        e.setPersistent(false);
        e.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.getUniqueId().toString());
        if (e instanceof Wolf) {
            ((Wolf) e).setAdult();
            ((Wolf) e).setOwner(owner);
        }
        if (e instanceof Mob && target != null) {
            ((Mob) e).setTarget(target);
        }
        plugin.sched().entityLater(e, e::remove, ticks);
    }

    public boolean isSummon(Entity e) {
        return e.getPersistentDataContainer().has(ownerKey, PersistentDataType.STRING);
    }

    public boolean isOwnedBy(Entity e, Player player) {
        return player.getUniqueId().toString().equals(e.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (isSummon(event.getEntity())) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player && isOwnedBy(event.getDamager(), (Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (event.getTarget() instanceof Player && isOwnedBy(event.getEntity(), (Player) event.getTarget())) {
            event.setCancelled(true);
        }
    }
}
