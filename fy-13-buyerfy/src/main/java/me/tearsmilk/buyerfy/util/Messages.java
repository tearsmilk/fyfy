package me.tearsmilk.buyerfy.util;

import me.tearsmilk.buyerfy.hook.Hooks;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;

/** Texts of the selected language. Keys missing in the user's file come from the bundled one. */
public final class Messages {

    /** Open menus say the same again every second, and a colour run is work for every letter. */
    private static final Recent<String, String> PARSED = new Recent<>(4000);

    private final YamlConfiguration yaml;

    public Messages(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public String raw(String path, String def) {
        String text = yaml.getString(path); // with an explicit default Bukkit would skip the bundled texts
        return text == null ? def : text;
    }

    public List<String> rawList(String path) {
        return yaml.getStringList(path);
    }

    public String plain(String path) {
        return raw(path, "");
    }

    /** Formatted text without the prefix. Placeholders are {key}, value pairs. */
    public String get(String path, String... values) {
        return format(null, raw(path, path), values);
    }

    private static final java.util.regex.Pattern PLURAL = java.util.regex.Pattern.compile("\\{([a-z0-9-]+)\\|([^|{}]*)\\|([^|{}]*)\\|([^|{}]*)}");

    /**
     * The form of a word for a number, as in Russian: 1 (21, 31...) - one, 2-4 (22-24...) - few, otherwise - many. English
     * texts give "gizmo|gizmos|gizmos".
     */
    public static String plural(long n, String one, String few, String many) {
        if (few.equals(many)) { // English: one or many
            return Math.abs(n) == 1 ? one : many;
        }
        long a = Math.abs(n) % 100;
        long b = a % 10;
        return a >= 11 && a <= 14 ? many : b == 1 ? one : b >= 2 && b <= 4 ? few : many;
    }

    /** {word|one|few|many}: the form for the number in the value of word (spaces and commas in it do not count). */
    public static String plurals(String text, String... values) {
        if (text == null || text.indexOf('|') < 0) {
            return text;
        }
        java.util.regex.Matcher m = PLURAL.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String value = null;
            for (int i = 0; i + 1 < values.length; i += 2) {
                value = values[i].equals(m.group(1)) ? values[i + 1] : value;
            }
            String digits = value == null ? "" : value.replaceAll("\u00a7.", "").replaceAll("[^0-9.-]", "");
            long n;
            try {
                n = digits.isEmpty() ? 0 : (long) Math.floor(Double.parseDouble(digits));
            } catch (NumberFormatException e) {
                n = 0;
            }
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(value == null ? m.group() : plural(n, m.group(2), m.group(3), m.group(4))));
        }
        return m.appendTail(out).toString();
    }

    public static String format(OfflinePlayer player, String text, String... values) {
        text = plurals(text, values);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        // everything that differs between players and palettes is in the text before it is looked up
        String now = Palette.apply(Hooks.placeholders(player, text));
        if (now.contains("{glyph:")) { // the plugin with the glyphs may come later
            return Colors.parse(Hooks.glyphs(now));
        }
        String done = PARSED.get(now);
        if (done == null) {
            done = Colors.parse(now);
            PARSED.put(now, done);
        }
        return done;
    }

    /** Send a prefixed line; an empty text in the file switches the message off. */
    public void send(CommandSender to, String path, String... values) {
        String text = raw(path, path);
        if (!text.isEmpty()) {
            OfflinePlayer player = to instanceof Player ? (Player) to : null;
            Translate.send(to, format(player, raw("prefix", "")) + format(player, text, values)); // names of items in his language
        }
    }

    /** Several lines without a prefix; none = silent. */
    public void sendList(CommandSender to, String path, String... values) {
        OfflinePlayer player = to instanceof Player ? (Player) to : null;
        for (String line : yaml.getStringList(path)) {
            Translate.send(to, format(player, line, values));
        }
    }
}
