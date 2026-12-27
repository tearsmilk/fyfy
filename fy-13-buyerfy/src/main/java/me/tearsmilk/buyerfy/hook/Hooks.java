package me.tearsmilk.buyerfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Custom items and glyphs from Nexo, Oraxen and ItemsAdder; PlaceholderAPI text. */
public final class Hooks {

    /** "100%" is none. */
    private static final Pattern WORD = Pattern.compile("%[^%\\s]+%");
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
        if (ref.equalsIgnoreCase(Pebbles.REF)) {
            return Pebbles.icon(); // only menus ask for items here: a picture, never a real pebble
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

    /** The id another plugin gave this item, written like in {@link #item}; null when it is none of theirs. */
    public static String id(ItemStack item) {
        if (Pebbles.is(item)) { // a player head with a mark, never a plain one
            return Pebbles.REF;
        }
        String[][] ways = {{"Nexo", "com.nexomc.nexo.api.NexoItems", "idFromItem", "nexo:"}, {"Oraxen", "io.th0rgal.oraxen.api.OraxenItems", "getIdByItem", "oraxen:"},
                {"ItemsAdder", "dev.lone.itemsadder.api.CustomStack", "byItemStack", "itemsadder:"}};
        for (String[] w : ways) {
            if (on(w[0])) {
                try {
                    Object id = Class.forName(w[1]).getMethod(w[2], ItemStack.class).invoke(null, item);
                    if (id != null && !(id instanceof String)) {
                        id = id.getClass().getMethod("getNamespacedID").invoke(id);
                    }
                    if (id != null) {
                        return w[3] + id;
                    }
                } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                    // another version of that plugin: its items are not plain, so nobody buys them by mistake
                }
            }
        }
        return null;
    }

    public static boolean isCustomRef(String ref) {
        String r = ref == null ? "" : ref.toLowerCase(Locale.ROOT);
        return r.startsWith("nexo:") || r.startsWith("oraxen:") || r.startsWith("itemsadder:") || r.equals(Pebbles.REF);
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
        if (text == null || text.indexOf('%') < 0 || !WORD.matcher(text).find() || !on("PlaceholderAPI")) {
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
