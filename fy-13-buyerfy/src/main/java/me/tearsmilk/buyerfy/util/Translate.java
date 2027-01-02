package me.tearsmilk.buyerfy.util;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names of vanilla items in the language of every player's game: a text carries a token for the name, and where it is
 * shown (item names, lore, chat) the token becomes a translatable component of Adventure (Paper), by reflection. Where that
 * is not possible the token becomes the English name. Names that the files give stay plain text.
 */
public final class Translate {

    private static final char START = '\u0001';
    private static final char END = '\u0002';
    private static final Pattern TOKEN = Pattern.compile(START + "([a-z0-9_.]+)" + END);
    private static final Pattern COLOR = Pattern.compile("\u00a7x(\u00a7[0-9a-fA-F]){6}|\u00a7[0-9a-fA-F]");

    private static boolean tried;
    private static Class<?> component;
    private static Method text;
    private static Method translatable;
    private static Method append;
    private static Method color;
    private static Method decoration;
    private static Object italic;
    private static Method rgb;
    private static Object legacy;
    private static Method deserialize;

    private Translate() {}

    /** The token for the name of this item: "COAL", "TIPPED_ARROW-WEAKNESS". */
    public static String token(String key) {
        return START + key(key) + END;
    }

    /** The translation key of the game. */
    static String key(String key) {
        String k = key.toUpperCase(Locale.ROOT);
        int at = k.indexOf('-');
        String material = at < 0 ? k : k.substring(0, at);
        if (at >= 0) { // a potion, tipped arrow or splash potion with its effect
            return "item.minecraft." + material.toLowerCase(Locale.ROOT) + ".effect." + k.substring(at + 1).toLowerCase(Locale.ROOT);
        }
        Material m = Material.getMaterial(material);
        if (m != null) {
            for (String name : new String[] {"translationKey", "getItemTranslationKey", "getTranslationKey"}) {
                try {
                    Object v = Material.class.getMethod(name).invoke(m);
                    if (v instanceof String && !((String) v).isEmpty()) {
                        return (String) v;
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // another version
                }
            }
            return (m.isBlock() ? "block.minecraft." : "item.minecraft.") + material.toLowerCase(Locale.ROOT);
        }
        return "item.minecraft." + material.toLowerCase(Locale.ROOT);
    }

    public static boolean has(String text) {
        return text != null && text.indexOf(START) >= 0;
    }

    /** Tokens as English names: for the console, logs and placeholders. */
    public static String plain(String text) {
        if (!has(text)) {
            return text;
        }
        Matcher m = TOKEN.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String k = m.group(1);
            String last = k.substring(k.lastIndexOf('.') + 1).replace('_', ' ');
            if (k.contains(".effect.")) {
                String item = k.substring("item.minecraft.".length(), k.indexOf(".effect.")).replace('_', ' ');
                last = item + ": " + last;
            }
            m.appendReplacement(out, Matcher.quoteReplacement(Character.toUpperCase(last.charAt(0)) + last.substring(1)));
        }
        return m.appendTail(out).toString();
    }

    private static synchronized boolean init() {
        if (tried) {
            return component != null;
        }
        tried = true;
        try {
            ClassLoader l = org.bukkit.Bukkit.class.getClassLoader();
            Class<?> c = Class.forName("net.kyori.adventure.text.Component", true, l);
            Class<?> like = Class.forName("net.kyori.adventure.text.ComponentLike", true, l);
            Class<?> textColor = Class.forName("net.kyori.adventure.text.format.TextColor", true, l);
            Class<?> deco = Class.forName("net.kyori.adventure.text.format.TextDecoration", true, l);
            Class<?> ser = Class.forName("net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer", true, l);
            text = c.getMethod("text", String.class);
            translatable = c.getMethod("translatable", String.class);
            append = c.getMethod("append", like);
            color = c.getMethod("color", Class.forName("net.kyori.adventure.text.format.TextColor", true, l));
            decoration = c.getMethod("decoration", deco, boolean.class);
            italic = deco.getField("ITALIC").get(null);
            rgb = textColor.getMethod("color", int.class);
            Object b = ser.getMethod("builder").invoke(null);
            Class<?> bc = Class.forName("net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer$Builder", true, l);
            b = bc.getMethod("character", char.class).invoke(b, '\u00a7');
            b = bc.getMethod("hexColors").invoke(b);
            b = bc.getMethod("useUnusualXRepeatedCharacterHexFormat").invoke(b);
            legacy = bc.getMethod("build").invoke(b);
            deserialize = ser.getMethod("deserialize", String.class);
            component = c;
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            component = null;
            return false;
        }
    }

    /** A text with § codes and tokens as one component; null when Adventure is not there. */
    static Object component(String legacyText, boolean noItalic) {
        if (!init()) {
            return null;
        }
        try {
            Object out = text.invoke(null, "");
            Matcher m = TOKEN.matcher(legacyText);
            int from = 0;
            String lastColor = "";
            while (m.find()) {
                String before = legacyText.substring(from, m.start());
                out = append.invoke(out, deserialize.invoke(legacy, before));
                Matcher c = COLOR.matcher(lastColor + before);
                while (c.find()) {
                    lastColor = c.group();
                }
                Object name = translatable.invoke(null, m.group(1));
                int value = rgbOf(lastColor);
                if (value >= 0) {
                    name = color.invoke(name, rgb.invoke(null, value));
                }
                out = append.invoke(out, name);
                from = m.end();
            }
            out = append.invoke(out, deserialize.invoke(legacy, legacyText.substring(from)));
            return noItalic ? decoration.invoke(out, italic, false) : out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static final String VANILLA = "000000 0000AA 00AA00 00AAAA AA0000 AA00AA FFAA00 AAAAAA 555555 5555FF 55FF55 55FFFF FF5555 FF55FF FFFF55 FFFFFF";

    static int rgbOf(String code) {
        if (code.isEmpty()) {
            return -1;
        }
        if (code.length() == 2) {
            int i = "0123456789abcdef".indexOf(Character.toLowerCase(code.charAt(1)));
            return i < 0 ? -1 : Integer.parseInt(VANILLA.split(" ")[i], 16);
        }
        StringBuilder hex = new StringBuilder();
        for (int i = 3; i < code.length(); i += 2) {
            hex.append(code.charAt(i));
        }
        return Integer.parseInt(hex.toString(), 16);
    }

    /** The name of an item; with tokens it is a component, translated by the game of the player. */
    public static void name(ItemMeta meta, String legacyText) {
        if (has(legacyText)) {
            Object c = component(legacyText, true);
            if (c != null) {
                try {
                    meta.getClass().getMethod("displayName", component).invoke(meta, c);
                    return;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // the plain way
                }
            }
        }
        meta.setDisplayName(plain(legacyText));
    }

    public static void lore(ItemMeta meta, List<String> lines) {
        boolean any = false;
        for (String l : lines) {
            any |= has(l);
        }
        if (any && init()) {
            List<Object> out = new ArrayList<>();
            for (String l : lines) {
                Object c = component(l, true);
                if (c == null) {
                    out = null;
                    break;
                }
                out.add(c);
            }
            if (out != null) {
                try {
                    meta.getClass().getMethod("lore", List.class).invoke(meta, out);
                    return;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // the plain way
                }
            }
        }
        List<String> plain = new ArrayList<>();
        lines.forEach(l -> plain.add(plain(l)));
        meta.setLore(plain);
    }

    /** A chat line; a player sees the names in his language. */
    public static void send(CommandSender to, String legacyText) {
        if (has(legacyText) && to instanceof Player) {
            Object c = component(legacyText, false);
            if (c != null) {
                try {
                    to.getClass().getMethod("sendMessage", component).invoke(to, c);
                    return;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // the plain way
                }
            }
        }
        to.sendMessage(plain(legacyText));
    }
}
