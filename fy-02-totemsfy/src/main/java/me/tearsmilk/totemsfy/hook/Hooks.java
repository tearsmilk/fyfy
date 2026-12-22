package me.tearsmilk.totemsfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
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

    /**
     * Title text in a custom font needs a component; that is only possible through
     * Adventure (Paper and forks). Returns false when the caller has to use the
     * plain title instead.
     */
    public static boolean fontTitle(Player player, String title, String subtitle, String font, String color,
                                    int fadeIn, int stay, int fadeOut) {
        try {
            Class<?> component = Class.forName("net.kyori.adventure.text.Component");
            Class<?> gson = Class.forName("net.kyori.adventure.text.serializer.gson.GsonComponentSerializer");
            Class<?> serializer = Class.forName("net.kyori.adventure.text.serializer.ComponentSerializer");
            Object g = gson.getMethod("gson").invoke(null);
            Method read = serializer.getMethod("deserialize", Object.class);
            Class<?> titleType = Class.forName("net.kyori.adventure.title.Title");
            Class<?> times = Class.forName("net.kyori.adventure.title.Title$Times");
            Object t = null;
            for (Method m : times.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 3
                        && (m.getName().equals("times") || m.getName().equals("of"))) {
                    t = m.invoke(null, java.time.Duration.ofMillis(fadeIn * 50L), java.time.Duration.ofMillis(stay * 50L),
                            java.time.Duration.ofMillis(fadeOut * 50L));
                }
            }
            Object value = titleType.getMethod("title", component, component, times).invoke(null,
                    read.invoke(g, json(title, font, color)), read.invoke(g, json(subtitle, font, color)), t);
            Player.class.getMethod("showTitle", titleType).invoke(player, value);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    private static String json(String text, String font, String color) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("text", text);
        o.addProperty("color", color);
        o.addProperty("font", font);
        return o.toString();
    }
}
