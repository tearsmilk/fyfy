package me.tearsmilk.startyfy.holo;

import me.tearsmilk.startyfy.util.Compat;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.lang.reflect.Method;

/**
 * Floating texts and items: display entities from 1.19.4 on, armour stands before. None of them is ever saved with the
 * world, so nothing is left after a crash. On the thread that owns the place.
 */
public final class Displays {

    /** Display entities exist. */
    public static final boolean MODERN = Compat.entity("TEXT_DISPLAY") != null;
    /** An entity can be shown to some players only. */
    public static final boolean PERSONAL = MODERN && has(Entity.class, "setVisibleByDefault", boolean.class) && has(Player.class, "showEntity", Plugin.class, Entity.class);

    /** How a text looks; display entities only. */
    public static final class Look {
        public double scale = 1;
        /** null = the grey box of the game, alpha 0 = none */
        public Color background = clear();
        public boolean shadow = true;
        public boolean seeThrough;
        /** The text always turns to the player; else it stands like a sign. */
        public boolean turns = true;
    }

    private Displays() {}

    /**
     * No background at all. Color.fromRGB(0) is opaque black since colours have an alpha (1.19.4+), which made "none" a
     * black box; the transparent one is made by reflection where it exists.
     */
    public static Color clear() {
        try {
            return (Color) Color.class.getMethod("fromARGB", int.class).invoke(null, 0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Color.fromRGB(0);
        }
    }

        private static boolean has(Class<?> type, String name, Class<?>... args) {
        try {
            type.getMethod(name, args);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** Calls a setter this API does not know yet; false when the server has none. */
    public static boolean set(Object on, String name, Object value) {
        for (Method m : on.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1 && fits(m.getParameterTypes()[0], value)) {
                try {
                    Class<?> t = m.getParameterTypes()[0];
                    m.setAccessible(true);
                    m.invoke(on, t.isEnum() && value instanceof String ? constant(t, (String) value) : value);
                    return true;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return false;
                }
            }
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object constant(Class<?> type, String name) {
        return Enum.valueOf((Class<? extends Enum>) type.asSubclass(Enum.class), name);
    }

    private static boolean fits(Class<?> t, Object v) {
        return v == null ? !t.isPrimitive() : t.isInstance(v) || t.isEnum() && v instanceof String || t == boolean.class && v instanceof Boolean || t == int.class && v instanceof Integer
                || t == float.class && v instanceof Float || t == double.class && v instanceof Double;
    }

    private static Entity plain(Location at, String type, boolean everybody) {
        Entity e = at.getWorld().spawnEntity(at, EntityType.valueOf(type));
        if (!everybody) {
            set(e, "setVisibleByDefault", false);
        }
        e.setPersistent(false);
        e.setGravity(false);
        e.setSilent(true);
        e.setInvulnerable(true);
        return e;
    }

    /** @param at the lower edge of the text. @param everybody false = nobody sees it until {@link #show} */
    public static Entity text(Location at, String text, Look look, boolean everybody) {
        Entity e = plain(at, "TEXT_DISPLAY", everybody);
        set(e, "setBillboard", look.turns ? "CENTER" : "FIXED");
        set(e, "setLineWidth", 4000);
        set(e, "setShadowed", look.shadow);
        set(e, "setSeeThrough", look.seeThrough);
        if (look.background == null) {
            set(e, "setDefaultBackground", true);
        } else {
            set(e, "setBackgroundColor", look.background);
        }
        scale(e, look.scale);
        set(e, "setText", text);
        return e;
    }

    static void scale(Entity e, double scale) {
        if (scale == 1) {
            return;
        }
        try {
            Object t = e.getClass().getMethod("getTransformation").invoke(e);
            Object v = t.getClass().getMethod("getScale").invoke(t);
            v.getClass().getMethod("set", float.class).invoke(v, (float) scale);
            set(e, "setTransformation", t);
        } catch (ReflectiveOperationException ex) {
            // stays at its usual size
        }
    }

    static Entity item(Location at, ItemStack item, Look look, boolean everybody) {
        if (MODERN) {
            Entity e = plain(at, "ITEM_DISPLAY", everybody);
            set(e, "setItemStack", item);
            set(e, "setBillboard", look.turns ? "VERTICAL" : "FIXED");
            set(e, "setItemDisplayTransform", "GROUND");
            scale(e, look.scale);
            return e;
        }
        ArmorStand seat = stand(at.clone().subtract(0, .2, 0), null);
        Item i = at.getWorld().dropItem(at, item);
        i.setPickupDelay(Integer.MAX_VALUE);
        i.setPersistent(false);
        i.setInvulnerable(true);
        i.setGravity(false);
        i.setVelocity(new Vector());
        seat.addPassenger(i);
        return seat;
    }

    /** A line of a server without display entities. @param name null = invisible */
    public static ArmorStand stand(Location at, String name) {
        ArmorStand s = (ArmorStand) at.getWorld().spawnEntity(at, EntityType.ARMOR_STAND);
        s.setVisible(false);
        s.setMarker(true);
        s.setPersistent(false);
        s.setGravity(false);
        s.setSmall(true);
        s.setInvulnerable(true);
        s.setSilent(true);
        name(s, name);
        return s;
    }

    static void name(ArmorStand s, String name) {
        boolean shown = name != null && !name.isEmpty();
        s.setCustomName(shown ? name : null);
        s.setCustomNameVisible(shown);
    }

    /** Something invisible that notices clicks. */
    public static Entity button(Location at, double width, double height) {
        if (Compat.entity("INTERACTION") != null) {
            Entity e = plain(at, "INTERACTION", true);
            set(e, "setInteractionWidth", (float) width);
            set(e, "setInteractionHeight", (float) height);
            return e;
        }
        ArmorStand s = stand(at, null);
        s.setMarker(false);
        s.setSmall(false);
        s.setInvulnerable(false); // else a left click makes no event; the modules cancel all damage
        return s;
    }

    public static boolean show(Plugin plugin, Player p, Entity e, boolean visible) {
        try {
            Player.class.getMethod(visible ? "showEntity" : "hideEntity", Plugin.class, Entity.class).invoke(p, plugin, e);
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    public static void remove(Entity e) {
        for (Entity on : e.getPassengers()) {
            on.remove();
        }
        e.remove();
    }
}
