package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.Vector;

import java.lang.reflect.Method;

/**
 * The entity players see flying. It is only a picture: the flight and the hits are
 * computed by {@link Shot}. Never saved to disk, so nothing is left after a crash.
 */
final class Carrier {

    static final String TAG = "bowfy_projectile";

    private static final EntityType DISPLAY = display();

    private final BowFyPlugin plugin;
    private final Mode.Look look;
    private final String item;
    private final double scale;
    private Entity entity;

    Carrier(BowFyPlugin plugin, Mode.Look look, String item, double scale) {
        this.plugin = plugin;
        this.look = look;
        this.item = item;
        this.scale = scale;
    }

    private static EntityType display() {
        try {
            return EntityType.valueOf("ITEM_DISPLAY"); // 1.19.4 and newer
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Put the picture where the projectile is. Creates it when needed. */
    void move(Location at, Vector velocity) {
        if (look == Mode.Look.PARTICLES) {
            return;
        }
        if (entity == null || !entity.isValid()) {
            remove(); // forget a picture that is gone or that another plugin did not let appear
            entity = spawn(at, velocity);
            return;
        }
        if (!plugin.sched().owns(entity)) {
            remove();
            entity = spawn(at, velocity);
            return;
        }
        if (entity instanceof Arrow) {
            if (entity.getLocation().distanceSquared(at) > 0.04D) {
                Compat.teleport(entity, turned(at, velocity));
            }
            entity.setVelocity(velocity);
        } else {
            Compat.teleport(entity, place(at, velocity));
            if (entity instanceof ArmorStand) {
                ((ArmorStand) entity).setHeadPose(pose(velocity));
            }
        }
    }

    private Entity spawn(Location at, Vector velocity) {
        Entity e;
        if (look == Mode.Look.ARROW) {
            Arrow arrow = at.getWorld().spawn(turned(at, velocity), Arrow.class);
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrow.setDamage(0D);
            // No pierce level: on 1.16.5 a piercing arrow with a cancelled hit never leaves the vanilla tick loop.
            arrow.setGravity(false);
            arrow.setVelocity(velocity);
            e = arrow;
        } else {
            e = at.getWorld().spawnEntity(place(at, velocity), DISPLAY != null ? DISPLAY : EntityType.ARMOR_STAND);
            if (e instanceof ArmorStand) {
                ArmorStand stand = (ArmorStand) e;
                stand.setVisible(false);
                stand.setMarker(true);
                stand.setGravity(false);
                stand.setBasePlate(false);
                stand.getEquipment().setHelmet(look());
                stand.setHeadPose(pose(velocity));
            } else {
                Displays.show(e, look(), scale, look == Mode.Look.BLOCK);
            }
        }
        plugin.shots().carriers().add(e.getUniqueId());
        e.addScoreboardTag(TAG);
        e.setPersistent(false);
        e.setSilent(true);
        e.setInvulnerable(true);
        e.setPortalCooldown(Integer.MAX_VALUE);
        return e;
    }

    private ItemStack look() {
        ItemStack custom = Hooks.isCustomRef(item) ? Hooks.item(item) : null;
        if (custom != null) {
            return custom;
        }
        Material m = Material.matchMaterial(item);
        return new ItemStack(m == null || !m.isItem() || m == Material.AIR ? Material.ARROW : m);
    }

    private static Location turned(Location at, Vector velocity) {
        Location l = at.clone();
        if (velocity.lengthSquared() > 1e-6) {
            l.setDirection(velocity);
        }
        return l;
    }

    private static Location place(Location at, Vector velocity) {
        Location l = turned(at, velocity);
        if (DISPLAY == null) { // the item sits on the head of an armour stand
            l.subtract(0, 1.7D, 0);
            l.setPitch(0f);
        }
        return l;
    }

    private static EulerAngle pose(Vector v) {
        double flat = Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ());
        return new EulerAngle(-Math.atan2(v.getY(), flat), 0, 0);
    }

    void remove() {
        Entity e = entity;
        entity = null;
        if (e == null) {
            return;
        }
        plugin.shots().carriers().remove(e.getUniqueId());
        if (plugin.sched().owns(e)) {
            e.remove();
        } else {
            plugin.sched().entity(e, e::remove);
        }
    }

    /** Server is stopping: no scheduler any more. */
    void removeNow() {
        Entity e = entity;
        entity = null;
        if (e != null) {
            try {
                e.remove();
            } catch (RuntimeException ignored) {
                // Folia: another thread owns it; it is not persistent and disappears with the chunk
            }
        }
    }

    /** Item displays do not exist in the API we compile against. */
    private static final class Displays {

        static void show(Entity e, ItemStack item, double scale, boolean block) {
            try {
                Class<?> itemDisplay = Class.forName("org.bukkit.entity.ItemDisplay");
                Class<?> display = Class.forName("org.bukkit.entity.Display");
                itemDisplay.getMethod("setItemStack", ItemStack.class).invoke(e, item);
                optional(display, e, "setTeleportDuration", 1);
                optional(display, e, "setInterpolationDuration", 1);
                Class<?> v3 = Class.forName("org.joml.Vector3f");
                Class<?> q = Class.forName("org.joml.Quaternionf");
                Class<?> transformation = Class.forName("org.bukkit.util.Transformation");
                Object turn = q.getConstructor().newInstance();
                if (!block) { // flat pictures point to the upper corner: turn that corner forward
                    q.getMethod("rotationTo", float.class, float.class, float.class, float.class, float.class, float.class)
                            .invoke(turn, -1f, 1f, 0f, 0f, 0f, 1f);
                }
                float s = (float) scale;
                Object t = transformation.getConstructor(v3, q, v3, q).newInstance(
                        v3.getConstructor(float.class, float.class, float.class).newInstance(0f, 0f, 0f), turn,
                        v3.getConstructor(float.class, float.class, float.class).newInstance(s, s, s),
                        q.getConstructor().newInstance());
                display.getMethod("setTransformation", transformation).invoke(e, t);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // the item is still shown, only without the turn
            }
        }

        private static void optional(Class<?> type, Entity e, String method, int value) {
            try {
                Method m = type.getMethod(method, int.class);
                m.invoke(e, value);
            } catch (ReflectiveOperationException ignored) {
                // smooth movement exists since 1.20.2
            }
        }
    }
}
