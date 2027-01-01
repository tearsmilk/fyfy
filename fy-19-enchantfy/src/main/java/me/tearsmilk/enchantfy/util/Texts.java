package me.tearsmilk.enchantfy.util;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.UUID;

/** Texts as components, and heads. */
public final class Texts {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    /** The same for ever, otherwise equal heads would not be equal items. */
    private static final UUID PROFILE = UUID.fromString("0b2f3a52-6b1c-4a5e-8f0e-1d7c5a9e4c17");

    private Texts() {}

    /** @param parsed with section signs */
    public static Component component(String parsed) {
        return LEGACY.deserialize(parsed);
    }

    /** A line of a name or lore: not in italics unless it says so. @param parsed with section signs */
    public static Component line(String parsed) {
        return LEGACY.deserialize(parsed).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** The letters only. */
    public static String plain(Component c) {
        return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** @param texture base64 as Mojang gives it, null = the plain head */
    public static ItemStack head(String texture) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        if (texture != null && !texture.isEmpty()) {
            item.editMeta(SkullMeta.class, meta -> {
                PlayerProfile profile = Bukkit.createProfile(PROFILE, "EnchantFy");
                profile.setProperty(new ProfileProperty("textures", texture));
                meta.setPlayerProfile(profile);
            });
        }
        return item;
    }

    /** What he looks like now; null when he has no skin. */
    public static String skin(Player p) {
        return p.getPlayerProfile().getProperties().stream().filter(x -> x.getName().equals("textures")).map(ProfileProperty::getValue).findFirst().orElse(null);
    }
}
