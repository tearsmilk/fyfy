package me.tearsmilk.enchantfy.item;

import me.tearsmilk.enchantfy.book.Books;
import me.tearsmilk.enchantfy.book.Names;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import me.tearsmilk.enchantfy.enchant.Kind;
import me.tearsmilk.enchantfy.enchant.Registry;
import me.tearsmilk.enchantfy.util.Messages;
import me.tearsmilk.enchantfy.util.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Enchantments of the books on items. Those of the game are real enchantments (also above their usual highest level),
 * our own are a mark (enchantfy:enchants, id = level) and a line at the top of the lore that is kept up to date.
 */
public final class Gear {

    /** Our own enchantments of an item: a container of id = level. */
    public static final NamespacedKey ENCHANTS = new NamespacedKey(Books.NS, "enchants");
    /** The lines of the lore that are ours, as plain text, so that they are found again. */
    public static final NamespacedKey LORE = new NamespacedKey(Books.NS, "lore");
    /** Mending that came from our book: never taken away. */
    public static final NamespacedKey MENDING = new NamespacedKey(Books.NS, "mending");

    private final Registry registry;
    private final Names names;

    public Gear(Registry registry, Names names) {
        this.registry = registry;
        this.names = names;
    }

    /** The level on the item, 0 = none. Mending counts as its whole (highest) step. */
    public int level(ItemStack item, String id) {
        EnchantType t = registry.get(id);
        return t == null ? customLevel(item, id) : level(item, t);
    }

    public int level(ItemStack item, EnchantType type) {
        if (item == null || item.getType().isAir()) {
            return 0;
        }
        return switch (type.kind()) {
            case VANILLA -> item.getEnchantmentLevel(type.vanilla());
            case MENDING -> item.getEnchantmentLevel(type.vanilla()) > 0 ? type.max() : 0;
            case CUSTOM -> customLevel(item, type.id());
        };
    }

    private static int customLevel(ItemStack item, String id) {
        if (item == null || !item.hasItemMeta()) {
            return 0;
        }
        PersistentDataContainer all = item.getPersistentDataContainer().get(ENCHANTS, PersistentDataType.TAG_CONTAINER);
        if (all == null) {
            return 0;
        }
        Integer n = all.get(new NamespacedKey(Books.NS, id), PersistentDataType.INTEGER);
        return n == null ? 0 : n;
    }

    /** Our own enchantments on the item, also ones switched off now: id = level. */
    public Map<String, Integer> custom(ItemStack item) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (item == null || !item.hasItemMeta()) {
            return out;
        }
        PersistentDataContainer all = item.getPersistentDataContainer().get(ENCHANTS, PersistentDataType.TAG_CONTAINER);
        if (all != null) {
            for (NamespacedKey k : all.getKeys()) {
                Integer n = all.get(k, PersistentDataType.INTEGER);
                if (n != null && n > 0) {
                    out.put(k.getKey(), n);
                }
            }
        }
        return out;
    }

    /**
     * Sets the level in place (0 takes it off), without any check of rules: the anvil does those.
     * Mending: only its whole step puts Mending of the game on; a lower one takes it off.
     */
    public void set(ItemStack item, EnchantType type, int level) {
        item.editMeta(meta -> {
            switch (type.kind()) {
                case VANILLA -> {
                    if (level > 0) {
                        meta.addEnchant(type.vanilla(), level, true);
                    } else {
                        meta.removeEnchant(type.vanilla());
                    }
                }
                case MENDING -> {
                    if (level >= type.max()) {
                        meta.addEnchant(type.vanilla(), 1, true);
                        meta.getPersistentDataContainer().set(MENDING, PersistentDataType.BYTE, (byte) 1);
                    } else {
                        meta.removeEnchant(type.vanilla());
                        meta.getPersistentDataContainer().remove(MENDING);
                    }
                }
                case CUSTOM -> setCustom(meta, type.id(), level);
            }
        });
        if (type.kind() == Kind.CUSTOM) {
            lore(item);
        }
    }

    /** The same on a copy. */
    public ItemStack with(ItemStack item, EnchantType type, int level) {
        ItemStack copy = item.clone();
        set(copy, type, level);
        return copy;
    }

    private static void setCustom(ItemMeta meta, String id, int level) {
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        PersistentDataContainer all = pdc.get(ENCHANTS, PersistentDataType.TAG_CONTAINER);
        if (all == null) {
            all = pdc.getAdapterContext().newPersistentDataContainer();
        }
        NamespacedKey k = new NamespacedKey(Books.NS, id);
        if (level > 0) {
            all.set(k, PersistentDataType.INTEGER, level);
        } else {
            all.remove(k);
        }
        if (all.isEmpty()) {
            pdc.remove(ENCHANTS);
        } else {
            pdc.set(ENCHANTS, PersistentDataType.TAG_CONTAINER, all);
        }
    }

    /** Whether our Mending is on it (then nothing takes it away). */
    public static boolean ownMending(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getPersistentDataContainer().has(MENDING, PersistentDataType.BYTE);
    }

    /**
     * Our lines at the top of the lore as the texts say now: the old ones (found by their text) go, the new ones come
     * first, the rest of the lore stays as it is. @return whether anything changed
     */
    public boolean lore(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        Map<String, Integer> custom = custom(item);
        List<String> oldPlain = item.getPersistentDataContainer().getOrDefault(LORE, PersistentDataType.LIST.strings(), List.of());
        if (custom.isEmpty() && oldPlain.isEmpty()) {
            return false;
        }
        Messages m = names.messages();
        List<Component> mine = new ArrayList<>();
        List<String> minePlain = new ArrayList<>();
        for (EnchantType t : registry.all()) { // in the order of config.yml; one switched off keeps its mark, shows nothing and does nothing
            Integer level = custom.get(t.id());
            if (level == null || t.kind() != Kind.CUSTOM) {
                continue;
            }
            Component c = Texts.line(Messages.format(null, m.raw("item-line", "{enchant} {level}"), "enchant", names.name(t), "level", names.level(t, level)).stripTrailing());
            mine.add(c);
            minePlain.add(Texts.plain(c));
        }
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        Set<String> remove = new HashSet<>(oldPlain);
        List<Component> rest = new ArrayList<>();
        for (Component c : lore) {
            String p = Texts.plain(c);
            if (!remove.remove(p)) { // each old line only once: the owner's own lines with the same words stay
                rest.add(c);
            }
        }
        List<Component> next = new ArrayList<>(mine);
        next.addAll(rest);
        if (next.equals(lore) && minePlain.equals(oldPlain)) {
            return false;
        }
        meta.lore(next.isEmpty() ? null : next);
        if (minePlain.isEmpty()) {
            meta.getPersistentDataContainer().remove(LORE);
        } else {
            meta.getPersistentDataContainer().set(LORE, PersistentDataType.LIST.strings(), minePlain);
        }
        item.setItemMeta(meta);
        return true;
    }

    /** Whether this enchantment of the game is on it, at any level. */
    public static boolean has(ItemStack item, Enchantment e) {
        return item != null && item.getEnchantmentLevel(e) > 0;
    }
}
