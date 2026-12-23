package me.tearsmilk.chestfy.chest;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Finding items by a typed text. A server knows only the English item ids, so the language file
 * brings a dictionary (search-words): parts of ids and how a translated word begins.
 */
final class ItemNames {

    private static Method hasItemName;
    private static Method getItemName;

    static {
        try {
            hasItemName = ItemMeta.class.getMethod("hasItemName");
            getItemName = ItemMeta.class.getMethod("getItemName");
        } catch (NoSuchMethodException ignored) {
            // before 1.20.5 there is only the display name
        }
    }

    private ItemNames() {}

    /** The names given to this item, lower case without colours; empty for a plain one. */
    static String custom(ItemMeta meta) {
        String name = meta.hasDisplayName() ? ItemRules.plain(meta.getDisplayName()) : "";
        if (hasItemName != null) {
            try {
                if ((Boolean) hasItemName.invoke(meta)) {
                    name += "\n" + ItemRules.plain((String) getItemName.invoke(meta));
                }
            } catch (ReflectiveOperationException ignored) {
                // the display name is enough
            }
        }
        return name;
    }

    private static String fold(String text) {
        return text.toLowerCase(Locale.ROOT).replace('\u0451', '\u0435'); // people rarely type the Russian yo
    }

    /** Every typed word must be found in the given name, in the id or through the dictionary. */
    static Predicate<ItemStack> search(String text, ConfigurationSection dictionary) {
        String whole = fold(text).trim();
        String[] words = whole.split("[\\s_]+");
        Map<Material, boolean[]> byType = new HashMap<>();
        Map<String, List<String>> translated = new HashMap<>();
        if (dictionary != null) {
            for (String key : dictionary.getKeys(false)) {
                translated.put(key.toUpperCase(Locale.ROOT), Arrays.asList(fold(dictionary.getString(key, "")).trim().split("[\\s,]+")));
            }
        }
        return item -> {
            boolean[] known = byType.computeIfAbsent(item.getType(), type -> byId(type, words, translated));
            String name = null;
            for (int i = 0; i < words.length; i++) {
                if (!known[i]) {
                    if (name == null) {
                        name = item.hasItemMeta() ? fold(custom(item.getItemMeta())) : "";
                    }
                    if (!name.contains(words[i])) {
                        return false;
                    }
                }
            }
            return true;
        };
    }

    private static boolean[] byId(Material type, String[] words, Map<String, List<String>> translated) {
        String id = "_" + type.name() + "_";
        List<String> stems = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : translated.entrySet()) {
            if (id.contains("_" + e.getKey() + "_")) {
                stems.addAll(e.getValue());
            }
        }
        boolean[] found = new boolean[words.length];
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            found[i] = type.name().toLowerCase(Locale.ROOT).contains(word);
            for (String stem : stems) {
                // "алм" and "алмазный" both belong to the stem "алмаз"
                found[i] |= !stem.isEmpty() && (word.startsWith(stem) || stem.startsWith(word));
            }
        }
        return found;
    }
}
