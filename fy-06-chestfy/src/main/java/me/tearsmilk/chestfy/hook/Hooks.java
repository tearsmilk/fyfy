package me.tearsmilk.chestfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Custom items and glyphs from Nexo, Oraxen and ItemsAdder; PlaceholderAPI text. */
public final class Hooks {

    private static final Pattern GLYPH = Pattern.compile("\\{glyph:([^}]+)}");

    private Hooks() {}

    private static boolean on(String plugin) {
        return Bukkit.getPluginManager().isPluginEnabled(plugin);
    }

    /**
     * @param ref "nexo:id", "oraxen:id" or "itemsadder:namespace:id"
     * @return a fresh copy of the custom item, or null when it does not exist (yet)
     */
    public static ItemStack item(String ref) {
        int split = ref.indexOf(':');
        if (split < 0) {
            return null;
        }
        String plugin = ref.substring(0, split).toLowerCase(Locale.ROOT);
        String id = ref.substring(split + 1);
        try {
            Object result;
            switch (plugin) {
                case "nexo":
                    result = on("Nexo") ? build(call("com.nexomc.nexo.api.NexoItems", "itemFromId", id), "build") : null;
                    break;
                case "oraxen":
                    result = on("Oraxen") ? build(call("io.th0rgal.oraxen.api.OraxenItems", "getItemById", id), "build") : null;
                    break;
                case "itemsadder":
                    result = on("ItemsAdder") ? build(call("dev.lone.itemsadder.api.CustomStack", "getInstance", id), "getItemStack") : null;
                    break;
                default:
                    return null;
            }
            return result == null ? null : ((ItemStack) result).clone();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    public static boolean isCustomRef(String ref) {
        String r = ref == null ? "" : ref.toLowerCase(Locale.ROOT);
        return r.startsWith("nexo:") || r.startsWith("oraxen:") || r.startsWith("itemsadder:");
    }

    /**
     * Whether the item is one of these custom items ("nexo:id" in lower case). Nexo and Oraxen write
     * their id into the item itself, so it is read without calling them.
     */
    public static boolean isOneOf(ItemStack item, ItemMeta meta, List<String> refs) {
        for (String ref : refs) {
            String plugin = ref.substring(0, ref.indexOf(':'));
            String id = ref.substring(plugin.length() + 1);
            if (plugin.equals("itemsadder") ? id.equalsIgnoreCase(itemsAdderId(item))
                    : id.equalsIgnoreCase(storedId(meta, plugin))) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("deprecation") // the owner of the key is the other plugin
    private static String storedId(ItemMeta meta, String plugin) {
        NamespacedKey key = new NamespacedKey(plugin, "id");
        PersistentDataContainer data = meta.getPersistentDataContainer();
        return data.has(key, PersistentDataType.STRING) ? data.get(key, PersistentDataType.STRING) : null;
    }

    private static String itemsAdderId(ItemStack item) {
        if (!on("ItemsAdder")) {
            return null;
        }
        try {
            Object custom = Class.forName("dev.lone.itemsadder.api.CustomStack").getMethod("byItemStack", ItemStack.class).invoke(null, item);
            return custom == null ? null : (String) custom.getClass().getMethod("getNamespacedID").invoke(custom);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    private static Object call(String type, String method, String arg) throws ReflectiveOperationException {
        return Class.forName(type).getMethod(method, String.class).invoke(null, arg);
    }

    private static Object build(Object builder, String method) throws ReflectiveOperationException {
        return builder == null ? null : builder.getClass().getMethod(method).invoke(builder);
    }

    /** Replace {glyph:id} using whichever plugin knows the glyph. */
    public static String glyphs(String text) {
        if (text == null || !text.contains("{glyph:")) {
            return text;
        }
        Matcher m = GLYPH.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(glyph(m.group(1).trim())));
        }
        return m.appendTail(out).toString();
    }

    private static String glyph(String id) {
        // All three plugins publish their glyphs through PlaceholderAPI.
        String[][] sources = {{"Nexo", "%nexo_" + id + "%"}, {"Oraxen", "%oraxen_" + id + "%"}, {"ItemsAdder", "%img_" + id + "%"}};
        for (String[] s : sources) {
            if (on(s[0])) {
                String value = placeholders(null, s[1]);
                if (!value.equals(s[1]) && !value.isEmpty()) {
                    return value;
                }
            }
        }
        if (on("ItemsAdder")) {
            try {
                Class<?> type = Class.forName("dev.lone.itemsadder.api.FontImages.FontImageWrapper");
                Object image = type.getConstructor(String.class).newInstance(id);
                if ((Boolean) type.getMethod("exists").invoke(image)) {
                    return String.valueOf(type.getMethod("getString").invoke(image));
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                // unknown glyph
            }
        }
        // Nexo and Oraxen also resolve this tag themselves when the text is sent.
        return on("Nexo") || on("Oraxen") ? "<glyph:" + id + ">" : "";
    }

    private static Method setPlaceholders;

    public static String placeholders(OfflinePlayer player, String text) {
        if (text == null || text.indexOf('%') < 0 || !on("PlaceholderAPI")) {
            return text;
        }
        try {
            if (setPlaceholders == null) {
                setPlaceholders = Class.forName("me.clip.placeholderapi.PlaceholderAPI")
                        .getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            }
            return (String) setPlaceholders.invoke(null, player, text);
        } catch (ReflectiveOperationException | LinkageError e) {
            return text;
        }
    }
}
