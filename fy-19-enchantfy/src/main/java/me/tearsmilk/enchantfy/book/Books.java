package me.tearsmilk.enchantfy.book;

import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Registry;
import me.tearsmilk.enchantfy.item.Gear;
import me.tearsmilk.enchantfy.util.Messages;
import me.tearsmilk.enchantfy.util.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * The cursed books: enchanted books of the game with our hidden marks (book, id, level) and without enchantments of
 * the game in them, so no anvil of the game does anything with them.
 */
public final class Books {

    public static final String NS = "enchantfy";
    public static final NamespacedKey MARK = new NamespacedKey(NS, "book");
    public static final NamespacedKey ID = new NamespacedKey(NS, "id");
    public static final NamespacedKey LEVEL = new NamespacedKey(NS, "level");
    /** What the anvil shows before the fusion: worth nothing, never a book. */
    public static final NamespacedKey PREVIEW = new NamespacedKey(NS, "preview");

    /** A book as it is read. */
    public record Book(EnchantType type, int level) {}

    private final Registry registry;
    private final Names names;

    public Books(Registry registry, Names names) {
        this.registry = registry;
        this.names = names;
    }

    /** @throws IllegalArgumentException when there are no such enchantment or level */
    public ItemStack create(String id, int level) {
        EnchantType t = registry.get(id);
        if (t == null) {
            throw new IllegalArgumentException("no enchantment " + id);
        }
        return create(t, level);
    }

    /** @throws IllegalArgumentException when the level is not one of its steps */
    public ItemStack create(EnchantType type, int level) {
        if (!type.valid(level)) {
            throw new IllegalArgumentException(type.id() + " has no level " + level + ", only " + type.steps());
        }
        ItemStack item = new ItemStack(Material.ENCHANTED_BOOK);
        if (type.whole(level)) {
            // the book of the game; the hidden mark only tells MendingBan that this one may stay
            item.editMeta(EnchantmentStorageMeta.class, meta -> {
                meta.addStoredEnchant(type.vanilla(), 1, true);
                meta.getPersistentDataContainer().set(Gear.MENDING, PersistentDataType.BYTE, (byte) 1);
            });
            return item;
        }
        item.editMeta(meta -> {
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(MARK, PersistentDataType.BYTE, (byte) 1);
            pdc.set(ID, PersistentDataType.STRING, type.id());
            pdc.set(LEVEL, PersistentDataType.INTEGER, level);
            look(meta, type, level, false);
        });
        return item;
    }

    /** The book the anvil shows while two books wait to be fused: the level stays a secret. Nobody can use it as a book. */
    public ItemStack preview(EnchantType type, int level) {
        ItemStack item = new ItemStack(Material.ENCHANTED_BOOK);
        item.editMeta(meta -> {
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(MARK, PersistentDataType.BYTE, (byte) 1);
            pdc.set(PREVIEW, PersistentDataType.BYTE, (byte) 1);
            look(meta, type, level, true);
        });
        return item;
    }

    private void look(ItemMeta meta, EnchantType type, int level, boolean preview) {
        Messages m = names.messages();
        meta.setEnchantmentGlintOverride(true);
        meta.customName(Texts.line(m.get("book.name")));
        String enchant = names.name(type);
        String shown = names.level(type, level);
        List<Component> lore = new ArrayList<>();
        lore.add(Texts.line(preview ? m.get("book.preview-enchant", "enchant", enchant)
                : Messages.format(null, m.raw("book.enchant", "{enchant} {level}"), "enchant", enchant, "level", shown).stripTrailing()));
        int[] p = type.percent(level);
        String block;
        if (preview) {
            block = "book.preview";
        } else if (type.next(level) < 0) {
            block = "book.top";
        } else {
            block = p[0] >= 100 ? "book.sure" : "book.chances";
        }
        for (String line : m.rawList(block)) {
            lore.add(Texts.line(Messages.format(null, line, "raise", String.valueOf(p[0]), "keep", String.valueOf(p[1]), "lower", String.valueOf(p[2]),
                    "enchant", enchant, "level", shown)));
        }
        for (String line : m.rawList("book.footer")) {
            lore.add(Texts.line(Messages.format(null, line)));
        }
        meta.lore(lore);
    }

    /** Any item with our mark, also a preview and a book of an enchantment that is switched off now. */
    public boolean isOurs(ItemStack item) {
        return item != null && item.getType() == Material.ENCHANTED_BOOK && item.hasItemMeta()
                && item.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    /** An enchanted book of the game: these never mix with ours. */
    public boolean isVanillaBook(ItemStack item) {
        return item != null && item.getType() == Material.ENCHANTED_BOOK && !isOurs(item);
    }

    public boolean isPreview(ItemStack item) {
        return isOurs(item) && item.getPersistentDataContainer().has(PREVIEW, PersistentDataType.BYTE);
    }

    /** Null when it is not one of ours, a preview, or of an enchantment or level that is not there (any more). */
    public Book read(ItemStack item) {
        if (!isOurs(item) || isPreview(item)) {
            return null;
        }
        var pdc = item.getPersistentDataContainer();
        EnchantType t = registry.get(pdc.get(ID, PersistentDataType.STRING));
        Integer level = pdc.get(LEVEL, PersistentDataType.INTEGER);
        return t == null || level == null || !t.valid(level) ? null : new Book(t, level);
    }

    /** The name and lore as the texts say now (after a change of them). @return whether it was one of ours that could be read */
    public boolean render(ItemStack item) {
        Book b = read(item);
        if (b == null) {
            return false;
        }
        item.editMeta(meta -> look(meta, b.type(), b.level(), false));
        return true;
    }
}
