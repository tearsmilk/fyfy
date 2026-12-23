package me.tearsmilk.bossfy.boss.look;

import org.bukkit.entity.LivingEntity;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Bosses whose particles and parts are not shown for now, so that they look like their copies. */
public final class Veil {

    private static final Set<UUID> ON = ConcurrentHashMap.newKeySet();

    private Veil() {}

    public static void put(LivingEntity boss) {
        ON.add(boss.getUniqueId());
    }

    public static void lift(LivingEntity boss) {
        ON.remove(boss.getUniqueId());
    }

    static boolean hides(LivingEntity boss) {
        return boss.isInvisible() || ON.contains(boss.getUniqueId());
    }
}
