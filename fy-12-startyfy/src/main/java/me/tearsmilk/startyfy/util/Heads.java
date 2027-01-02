package me.tearsmilk.startyfy.util;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A head with the face of a skin. */
public final class Heads {

    private static Method create;
    private static Method property;
    private static Method profile;
    private static Class<?> kind;

    static {
        try {
            Class<?> type = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            kind = Class.forName("com.destroystokyo.paper.profile.ProfileProperty");
            create = Bukkit.class.getMethod("createProfile", UUID.class, String.class);
            property = type.getMethod("setProperty", kind);
            profile = SkullMeta.class.getMethod("setPlayerProfile", type);
        } catch (ReflectiveOperationException e) {
            create = null; // Spigot: a plain head
        }
    }

    private Heads() {}

    /** A face from a texture value (base64 of the skin address), on the meta of a player head. False on Spigot. */
    public static boolean texture(SkullMeta meta, String value) {
        if (create == null || value == null || value.isEmpty()) {
            return false;
        }
        try {
            Object p = create.invoke(null, UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)), "head");
            property.invoke(p, kind.getConstructor(String.class, String.class).newInstance("textures", value));
            profile.invoke(meta, p);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public static ItemStack of(Skin skin) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (create != null && skin != null) {
            try {
                Object p = create.invoke(null, UUID.nameUUIDFromBytes(skin.value.getBytes(StandardCharsets.UTF_8)), "skin");
                property.invoke(p, kind.getConstructor(String.class, String.class, String.class).newInstance("textures", skin.value, skin.signature));
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                profile.invoke(meta, p);
                head.setItemMeta(meta);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return new ItemStack(Material.PLAYER_HEAD);
            }
        }
        return head;
    }
}
