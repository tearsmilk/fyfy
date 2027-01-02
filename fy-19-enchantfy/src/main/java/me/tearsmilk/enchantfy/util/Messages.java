package me.tearsmilk.enchantfy.util;

import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern PLURAL = Pattern.compile("\\{([a-z-]+)\\|([^|{}]*)\\|([^|{}]*)\\|([^|{}]*)}");

    /** The word for a number: 1 (21, 31...), 2-4 (22-24...), all others. When the last two are the same it is English: 1, all others. */
    static String plural(long n, String one, String few, String many) {
        if (few.equals(many)) {
            return n == 1 ? one : many;
        }
        long a = Math.abs(n) % 100;
        long b = a % 10;
        return a >= 11 && a <= 14 ? many : b == 1 ? one : b >= 2 && b <= 4 ? few : many;
    }

    /** {count|секунду|секунды|секунд}: the word for the number in the value of count. */
    public static String plurals(String text, String... values) {
        return text.indexOf('|') < 0 ? text : PLURAL.matcher(text).replaceAll(m -> {
            for (int i = 0; i + 1 < values.length; i += 2) {
                if (values[i].equals(m.group(1)) && values[i + 1].matches("\\d[\\d ]{0,20}")) { // 12 892 is a number too
                    return Matcher.quoteReplacement(plural(Long.parseLong(values[i + 1].replace(" ", "")), m.group(2), m.group(3), m.group(4)));
                }
            }
            return Matcher.quoteReplacement(m.group(4));
        });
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
            String own = raw(path.substring(0, Math.max(0, path.indexOf('.'))) + ".prefix", null); // a part may have one of its own
            to.sendMessage(format(player, own == null ? raw("prefix", "") : own) + format(player, text, values));
        }
    }

    /** Several lines without a prefix; none = silent. */
    public void sendList(CommandSender to, String path, String... values) {
        OfflinePlayer player = to instanceof Player ? (Player) to : null;
        for (String line : yaml.getStringList(path)) {
            to.sendMessage(format(player, line, values));
        }
    }
}
