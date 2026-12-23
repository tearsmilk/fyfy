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
