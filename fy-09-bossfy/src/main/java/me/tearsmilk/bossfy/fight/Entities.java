package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.BossFyPlugin;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.persistence.PersistentDataType;

/**
 * Spawns and marks everything that belongs to a fight. Marked entities are not saved with the
 * world; if one is found without its fight (after a crash) it is removed.
 */
public final class Entities {

    public enum Role { BOSS, GUARD, OBJECT, PART }

    private final NamespacedKey fight;
    private final NamespacedKey role;
    private final ThreadLocal<Boolean> spawning = ThreadLocal.withInitial(() -> false);

    public Entities(BossFyPlugin plugin) {
        fight = new NamespacedKey(plugin, "fight");
        role = new NamespacedKey(plugin, "role");
    }

    /** On the thread that owns the place. Another plugin may have refused the entity: check isValid(). */
    public Entity spawn(Location at, EntityType type, String fightId, Role r) {
        spawning.set(true);
        Entity e;
        try {
            e = at.getWorld().spawnEntity(at, type);
        } finally {
            spawning.set(false);
        }
        alone(e);
        mark(e, fightId, r);
        return e;
    }

    /** Some spiders come with a rider and some small zombies on a chicken: that second mob would stay after the fight. */
    private static void alone(Entity e) {
        Entity mount = e.getVehicle();
        if (mount != null) {
            e.leaveVehicle();
            if (mount.getTicksLived() <= 1) { // a zombie may also take a chicken that was there before
                mount.remove();
            }
        }
        e.getPassengers().forEach(Entity::remove);
    }

    public void mark(Entity e, String fightId, Role r) {
        e.setPersistent(false);
        e.getPersistentDataContainer().set(fight, PersistentDataType.STRING, fightId);
        e.getPersistentDataContainer().set(role, PersistentDataType.STRING, r.name());
        if (e instanceof LivingEntity) {
            ((LivingEntity) e).setRemoveWhenFarAway(false);
            ((LivingEntity) e).setCanPickupItems(false);
        }
    }

    /** The entity being added right now is ours. */
    public boolean spawning() {
        return spawning.get();
    }

    /** Id of the fight, or null for entities that are not ours. */
    public String fight(Entity e) {
        return e.getPersistentDataContainer().get(fight, PersistentDataType.STRING);
    }

    public Role role(Entity e) {
        String r = e.getPersistentDataContainer().get(role, PersistentDataType.STRING);
        return r == null ? null : Role.valueOf(r);
    }
}
