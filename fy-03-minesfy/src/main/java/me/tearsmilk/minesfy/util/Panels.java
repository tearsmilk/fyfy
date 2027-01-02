package me.tearsmilk.minesfy.util;

import org.bukkit.Color;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;

import java.lang.reflect.Constructor;

/** Text and block displays. They exist since 1.19.4, so everything goes through reflection. */
public final class Panels {

    public static final EntityType TEXT = type("TEXT_DISPLAY");
    public static final EntityType BLOCK = type("BLOCK_DISPLAY");
    /** Since 1.20.2 the client itself moves a display smoothly between two rotations. */
    public static final boolean SMOOTH = TEXT != null && has(TEXT.getEntityClass(), "setTeleportDuration");
    /** Ticks between two steps of a spinning hologram. */
    public static final int STEP = SMOOTH ? 5 : 1;

    private Panels() {
    }

    public static boolean supported() {
        return TEXT != null && BLOCK != null;
    }

    private static EntityType type(String name) {
        try {
            return EntityType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean has(Class<?> type, String method) {
        for (java.lang.reflect.Method m : type.getMethods()) {
            if (m.getName().equals(method)) {
                return true;
            }
        }
        return false;
    }

    private static void set(Entity e, String method, Class<?> type, Object value) throws ReflectiveOperationException {
        // the API interface, not the server's class behind it
        e.getType().getEntityClass().getMethod(method, type).invoke(e, value);
    }

    /** @param follow turn towards every player, otherwise the rotation of the entity counts */
    public static void look(Entity e, boolean follow, Color background) {
        try {
            Class<?> billboard = Class.forName("org.bukkit.entity.Display$Billboard");
            Class<?> brightness = Class.forName("org.bukkit.entity.Display$Brightness");
            for (Object b : billboard.getEnumConstants()) {
                if (((Enum<?>) b).name().equals(follow ? "VERTICAL" : "FIXED")) {
                    set(e, "setBillboard", billboard, b);
                }
            }
            set(e, "setBrightness", brightness, brightness.getConstructor(int.class, int.class).newInstance(15, 15));
            if (SMOOTH) {
                set(e, "setTeleportDuration", int.class, STEP);
            }
            if (e.getType() == TEXT) {
                set(e, "setLineWidth", int.class, 1000);
                set(e, "setBackgroundColor", Color.class, background);
            }
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Unexpected display API", ex);
        }
    }

    public static void text(Entity e, String text) {
        try {
            set(e, "setText", String.class, text);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Unexpected display API", ex);
        }
    }

    /** A cube of this size around the entity, so that it spins around its own middle. */
    public static void block(Entity e, BlockData data, float size) {
        try {
            set(e, "setBlock", BlockData.class, data);
            Class<?> vector = Class.forName("org.joml.Vector3f");
            Class<?> quaternion = Class.forName("org.joml.Quaternionf");
            Class<?> transformation = Class.forName("org.bukkit.util.Transformation");
            Constructor<?> v = vector.getConstructor(float.class, float.class, float.class);
            Object none = quaternion.getConstructor().newInstance();
            set(e, "setTransformation", transformation, transformation.getConstructor(vector, quaternion, vector, quaternion)
                    .newInstance(v.newInstance(-size / 2, 0f, -size / 2), none, v.newInstance(size, size, size), none));
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Unexpected display API", ex);
        }
    }

    /** "#AARRGGBB" or "#RRGGBB". */
    public static Color color(String text) {
        long argb;
        try {
            argb = Long.parseLong(text.replace("#", ""), 16);
        } catch (NumberFormatException e) {
            argb = 0xB0101820L;
        }
        if (text.replace("#", "").length() <= 6) {
            argb |= 0xFF000000L;
        }
        try {
            return (Color) Color.class.getMethod("fromARGB", int.class).invoke(null, (int) argb);
        } catch (ReflectiveOperationException e) {
            return Color.fromRGB((int) (argb & 0xFFFFFF));
        }
    }
}
