package me.tearsmilk.startyfy.npc;

import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.EntityEquipment;

import java.lang.reflect.Method;
import java.util.UUID;

/** A real entity as an npc. It is never saved with the world. On the thread that owns the place. */
final class Body {

    private static final EntityType MANNEQUIN = Compat.entity("MANNEQUIN");

    private Body() {}

    /** Whether the game has an entity that looks like a player. */
    static boolean mannequins() {
        return MANNEQUIN != null;
    }

    static Entity spawn(Npc n, Location at) {
        EntityType type = n.isPlayer() ? mannequins() ? MANNEQUIN : EntityType.ARMOR_STAND : Compat.entity(n.type);
        Entity e = at.getWorld().spawnEntity(at, type == null ? EntityType.ARMOR_STAND : type);
        e.setPersistent(false);
        e.setInvulnerable(false); // else a left click makes no event; NpcModule.onHurt cancels all damage
        e.setSilent(true);
        e.setGravity(false);
        e.setCustomNameVisible(false);
        for (Entity on : e.getPassengers()) { // a jockey
            on.remove();
        }
        if (e.getVehicle() != null) {
            e.getVehicle().remove();
        }
        if (e instanceof LivingEntity) {
            LivingEntity l = (LivingEntity) e;
            l.setRemoveWhenFarAway(false);
            l.setCollidable(false);
            l.setCanPickupItems(false);
            if (type == MANNEQUIN) {
                call(e, "setImmovable", boolean.class, true);
                skin(e, n.skin);
            } else {
                l.setAI(false);
            }
            if (e instanceof org.bukkit.entity.Ageable) {
                ((org.bukkit.entity.Ageable) e).setAdult();
            }
            if (e instanceof org.bukkit.entity.ArmorStand) {
                ((org.bukkit.entity.ArmorStand) e).setArms(true);
                ((org.bukkit.entity.ArmorStand) e).setBasePlate(false);
            }
            EntityEquipment q = l.getEquipment();
            if (q != null) {
                q.clear();
                n.gear.forEach((slot, item) -> q.setItem(slot, item.clone()));
            }
            if (e instanceof Mob) {
                ((Mob) e).setTarget(null);
            }
        }
        e.setRotation(at.getYaw(), at.getPitch());
        return e;
    }

    private static void call(Entity e, String name, Class<?> type, Object value) {
        try {
            Method m = e.getClass().getMethod(name, type);
            m.setAccessible(true);
            m.invoke(e, value);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // this server has no such thing
        }
    }

    /** The profile of a mannequin; Paper only, on Spigot it keeps the usual face. */
    private static void skin(Entity e, Skin skin) {
        try {
            Class<?> component = Class.forName("net.kyori.adventure.text.Component");
            call(e, "setDescription", component, null);
            if (skin == null) {
                return;
            }
            Class<?> profile = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            Class<?> property = Class.forName("com.destroystokyo.paper.profile.ProfileProperty");
            Class<?> resolvable = Class.forName("io.papermc.paper.datacomponent.item.ResolvableProfile");
            Object p = Bukkit.class.getMethod("createProfile", UUID.class, String.class).invoke(null, UUID.randomUUID(), "npc");
            profile.getMethod("setProperty", property).invoke(p, property.getConstructor(String.class, String.class, String.class).newInstance("textures", skin.value, skin.signature));
            call(e, "setProfile", resolvable, resolvable.getMethod("resolvableProfile", profile).invoke(null, p));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // another way to say it does not exist there
        }
    }
}
