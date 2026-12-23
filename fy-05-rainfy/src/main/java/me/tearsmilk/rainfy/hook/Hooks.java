package me.tearsmilk.rainfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Custom items and glyphs from Nexo, Oraxen and ItemsAdder; PlaceholderAPI text. */
public final class Hooks {

    private static final Pattern GLYPH = Pattern.compile("\\{glyph:([^}]+)}");

    /** Custom items already reported as unknown. */
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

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
            if (result == null && on(plugin.equals("nexo") ? "Nexo" : plugin.equals("oraxen") ? "Oraxen" : "ItemsAdder") && MISSING.add(ref)) {
                Bukkit.getLogger().warning("[RainFy] " + ref + " was not found in " + plugin + ", an ordinary item is used instead");
            }
            return result == null ? null : ((ItemStack) result).clone();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether the stack is this custom item, by the id its plugin gives. The look alone is not enough: newer
     * versions keep the name and the model outside of the display name and custom model data.
     *
     * @param ref as in {@link #item}
     */
    public static boolean isItem(ItemStack stack, String ref) {
        int split = ref.indexOf(':');
        String plugin = ref.substring(0, split).toLowerCase(Locale.ROOT);
        String id = ref.substring(split + 1);
        try {
            Object found;
            switch (plugin) {
                case "nexo":
                    found = on("Nexo") ? idOf("com.nexomc.nexo.api.NexoItems", "idFromItem", stack) : null;
                    break;
                case "oraxen":
                    found = on("Oraxen") ? idOf("io.th0rgal.oraxen.api.OraxenItems", "getIdByItem", stack) : null;
                    break;
                default:
                    found = on("ItemsAdder") ? build(idOf("dev.lone.itemsadder.api.CustomStack", "byItemStack", stack), "getNamespacedID") : null;
            }
            return id.equals(found);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return sameLook(item(ref), stack); // this build of the plugin names the method differently
        }
    }

    private static Object idOf(String type, String method, ItemStack stack) throws ReflectiveOperationException {
        return Class.forName(type).getMethod(method, ItemStack.class).invoke(null, stack);
    }

    private static boolean sameLook(ItemStack custom, ItemStack stack) {
        return custom != null && custom.getType() == stack.getType() && custom.hasItemMeta() && stack.hasItemMeta()
                && custom.getItemMeta().hasCustomModelData() == stack.getItemMeta().hasCustomModelData()
                && custom.getItemMeta().getDisplayName().equals(stack.getItemMeta().getDisplayName());
    }

    public static boolean isCustomRef(String ref) {
        String r = ref == null ? "" : ref.toLowerCase(Locale.ROOT);
        return r.startsWith("nexo:") || r.startsWith("oraxen:") || r.startsWith("itemsadder:");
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
