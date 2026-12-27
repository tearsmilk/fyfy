package me.tearsmilk.systematic.pebble;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.UUID;

/** The item. What makes it a pebble is the mark inside, the look follows the texts and changes with them. */
public final class Pebble {

    /** The same for ever, otherwise pebbles of different days would not stack. */
    private static final UUID PROFILE = UUID.fromString("5f1d0c7e-3b52-4c0e-9d0e-7e6b1e5b1e01");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final NamespacedKey MARK = new NamespacedKey("systematic", "pebble");

    private volatile ItemStack real;
    private volatile ItemStack picture;

    public void look(String texture, String name, List<String> lore) {
        ItemStack item = head(texture);
        item.unsetData(DataComponentTypes.EQUIPPABLE); // nobody can wear it, a shift click does not put it on the head
        item.editMeta(meta -> {
            meta.displayName(text(name));
            meta.lore(lore.stream().map(Pebble::text).toList());
        });
        picture = item;
        ItemStack marked = item.clone();
        marked.editPersistentDataContainer(data -> data.set(MARK, PersistentDataType.BYTE, (byte) 1));
        real = marked;
    }

    /** @param texture base64 as Mojang gives it */
    public static ItemStack head(String texture) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        item.editMeta(SkullMeta.class, meta -> {
            PlayerProfile profile = Bukkit.createProfile(PROFILE, "Pebble");
            profile.setProperty(new ProfileProperty("textures", texture));
            meta.setPlayerProfile(profile);
        });
        return item;
    }

    /** For names and lore: not slanted. */
    public static Component text(String raw) {
        return component(raw).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static Component component(String raw) {
        return LEGACY.deserialize(Messages.format(null, raw));
    }

    public static boolean is(ItemStack item) {
        return item != null && item.getType() == Material.PLAYER_HEAD && item.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    private static ItemStack of(ItemStack look, int amount) {
        ItemStack out = look.clone();
        out.setAmount(Math.max(1, Math.min(64, amount)));
        return out;
    }

    public ItemStack create(int amount) {
        return of(real, amount);
    }

    public ItemStack icon(int amount) {
        return of(picture, amount);
    }

    /** One with older texts would not stack with the others. @return the same item when it is as it should be */
    public ItemStack fresh(ItemStack item) {
        return !is(item) || item.isSimilar(real) ? item : of(real, item.getAmount());
    }
}
