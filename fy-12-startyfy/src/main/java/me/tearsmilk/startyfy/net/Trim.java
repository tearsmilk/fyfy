package me.tearsmilk.startyfy.net;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Optional;

/** Takes the place of the last death out of the packets that build the world for a client (1.19 and newer tell it there). */
public final class Trim {

    private Trim() {}

    /** @return the same object, or a copy of a record. Throws when the packet looks unknown: the caller decides. */
    public static Object death(Object packet) throws ReflectiveOperationException {
        Class<?> type = packet.getClass();
        boolean record = type.getSuperclass() != null && type.getSuperclass().getName().equals("java.lang.Record");
        int n = 0;
        for (Field f : type.getDeclaredFields()) {
            n += Modifier.isStatic(f.getModifiers()) ? 0 : 1;
        }
        Class<?>[] types = new Class<?>[n];
        Object[] values = new Object[n];
        boolean changed = false;
        int i = 0;
        for (Field f : type.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            f.setAccessible(true);
            Object was = f.get(packet);
            Object now = was;
            if (was instanceof Optional && f.getGenericType().getTypeName().contains("GlobalPos")) {
                now = Optional.empty();
            } else if (was != null && was.getClass().getSimpleName().equals("CommonPlayerSpawnInfo")) {
                now = death(was);
            }
            if (now != was) {
                changed = true;
                if (!record) {
                    f.set(packet, now);
                }
            }
            types[i] = f.getType();
            values[i++] = now;
        }
        if (!changed || !record) {
            return packet;
        }
        Constructor<?> c = type.getDeclaredConstructor(types);
        c.setAccessible(true);
        return c.newInstance(values);
    }
}
