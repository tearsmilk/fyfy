package me.tearsmilk.relogfy.leave;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/** The mannequin of Minecraft 1.21.9+: a body with the skin of the player. */
final class Mannequins {

    private Mannequins() {}

    /** @return false when this entity is not a mannequin */
    static boolean dress(LivingEntity entity, Player player) {
        Class<?> type;
        try {
            type = Class.forName("org.bukkit.entity.Mannequin");
        } catch (ClassNotFoundException e) {
            return false;
        }
        if (!type.isInstance(entity)) {
            return false;
        }
        set(type, entity, "setImmovable", boolean.class, false);
        try {
            Class<?> component = Class.forName("net.kyori.adventure.text.Component");
            type.getMethod("setDescription", component).invoke(entity, new Object[] {null});
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Spigot: the word "NPC" stays under the name
        }
        try { // Paper
            Class<?> resolvable = Class.forName("io.papermc.paper.datacomponent.item.ResolvableProfile");
            Class<?> profile = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            Object own = Player.class.getMethod("getPlayerProfile").invoke(player);
            type.getMethod("setProfile", resolvable).invoke(entity, resolvable.getMethod("resolvableProfile", profile).invoke(null, own));
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Spigot has its own profile class
        }
        try {
            Object own = Player.class.getMethod("getPlayerProfile").invoke(player);
            for (Method m : type.getMethods()) {
                if (m.getName().equals("setPlayerProfile") && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(own)) {
                    m.invoke(entity, own);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // the default skin is fine too
        }
        return true;
    }

    private static void set(Class<?> type, Object target, String name, Class<?> arg, Object value) {
        try {
            type.getMethod(name, arg).invoke(target, value);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not on this version
        }
    }
}
