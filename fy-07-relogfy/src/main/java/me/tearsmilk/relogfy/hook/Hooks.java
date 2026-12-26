package me.tearsmilk.relogfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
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

    private Hooks() {}

    private static boolean on(String plugin) {
        return Bukkit.getPluginManager().isPluginEnabled(plugin);
    }

    public static boolean isCustomRef(String ref) {
        String r = ref == null ? "" : ref.toLowerCase(Locale.ROOT);
        return r.startsWith("nexo:") || r.startsWith("oraxen:") || r.startsWith("itemsadder:");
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

    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    /** The id of a custom item in the same form as in the config, or null for ordinary ones. */
    public static String customId(ItemStack item) {
        String id = customId("Nexo", item);
        id = id != null ? id : customId("Oraxen", item);
        return id != null ? id : customId("ItemsAdder", item);
    }

    /** One plugin with a changed API must not hide the items of the others. */
    private static String customId(String plugin, ItemStack item) {
        if (!on(plugin)) {
            return null;
        }
        try {
            Object id;
            if (plugin.equals("Nexo")) {
                id = Class.forName("com.nexomc.nexo.api.NexoItems").getMethod("idFromItem", ItemStack.class).invoke(null, item);
            } else if (plugin.equals("Oraxen")) {
                id = Class.forName("io.th0rgal.oraxen.api.OraxenItems").getMethod("getIdByItem", ItemStack.class).invoke(null, item);
            } else {
                Class<?> type = Class.forName("dev.lone.itemsadder.api.CustomStack");
                Object stack = type.getMethod("byItemStack", ItemStack.class).invoke(null, item);
                id = stack == null ? null : type.getMethod("getNamespacedID").invoke(stack);
            }
            return id == null ? null : plugin.toLowerCase(Locale.ROOT) + ":" + id;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (REPORTED.add(plugin)) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                Bukkit.getLogger().warning("[RelogFy] " + plugin + " does not tell the ids of its items, their cooldowns do not work: " + cause);
            }
            return null;
        }
    }

    /** EssentialsX keeps its own god mode, the vanilla flag does not show it. */
    public static void essentialsGodOff(Player player) {
        if (!on("Essentials")) {
            return;
        }
        try {
            Object essentials = Bukkit.getPluginManager().getPlugin("Essentials");
            Object user = essentials.getClass().getMethod("getUser", Player.class).invoke(essentials, player);
            user.getClass().getMethod("setGodModeEnabled", boolean.class).invoke(user, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // another build: "god" can still be switched off with a tag hook
        }
    }
}
