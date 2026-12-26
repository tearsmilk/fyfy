package me.tearsmilk.startyfy.brand;

import org.bukkit.NamespacedKey;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The name this jar was built with (pom.xml, brand.*). What lies in worlds, items and players keeps the first name in
 * every build, otherwise nothing of it would be found again.
 */
public final class Brand {

    public static final String FIRST_NAME = "StartyFy";
    public static final String FIRST_ID = "startyfy";
    private static final String FIRST_COMMAND = "starty";

    /** The name of the plugin and of its folder. */
    public static final String NAME;
    /** In front of commands and placeholders: /ID:home, %ID_auth%. */
    public static final String ID;
    /** The command with the menu. */
    public static final String COMMAND;

    private static final Pattern COMMANDS = Pattern.compile("/" + FIRST_COMMAND + "(?![\\p{L}\\p{N}_])");

    static {
        Properties p = new Properties();
        try (InputStream in = Brand.class.getResourceAsStream("/brand.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
        NAME = value(p, "name", FIRST_NAME);
        ID = value(p, "id", FIRST_ID).toLowerCase(Locale.ROOT);
        COMMAND = value(p, "command", FIRST_COMMAND).toLowerCase(Locale.ROOT);
    }

    private Brand() {}

    private static String value(Properties p, String key, String first) {
        String v = p.getProperty(key, "").trim();
        return v.isEmpty() || v.startsWith("$") ? first : v; // not built by Maven
    }

    public static boolean own() {
        return !NAME.equals(FIRST_NAME);
    }

    /** A name inside of items, players and entities; the same in every build. */
    @SuppressWarnings("deprecation")
    public static NamespacedKey key(String name) {
        return new NamespacedKey(FIRST_ID, name);
    }

    /** Our command for sure, also when another plugin has one of this name. Without the slash. */
    public static String command(String word) {
        return ID + ":" + word;
    }

    /** The word without "ID:" in front. */
    public static String bare(String word) {
        for (String id : new String[] {ID, FIRST_ID}) {
            if (word.startsWith(id + ":")) {
                return word.substring(id.length() + 1);
            }
        }
        return word;
    }

    /** A text of the jar or of a file from another build, with the names of this one. */
    public static String text(String text) {
        return own() ? text(text, NAME, ID, COMMAND) : text;
    }

    static String text(String text, String name, String id, String command) {
        String out = text.replace(FIRST_NAME, name).replace(FIRST_ID + ":", id + ":").replace("%" + FIRST_ID + "_", "%" + id + "_");
        return COMMANDS.matcher(out).replaceAll(Matcher.quoteReplacement("/" + command));
    }

    /** The same for what a YAML file holds: texts and lists of them. */
    public static Object value(Object value) {
        if (!own()) {
            return value;
        }
        if (value instanceof String) {
            return text((String) value);
        }
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            ((List<?>) value).forEach(v -> out.add(value(v)));
            return out;
        }
        return value;
    }
}
