package me.tearsmilk.rainfy.util;

import me.tearsmilk.rainfy.hook.Hooks;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Texts of the selected language. Keys missing in the user's file come from the bundled one.
 * messages_*.yml holds the interface, rains_*.yml the names and texts of the bundled rains.
 */
public final class Messages {

    private static final Pattern LANG = Pattern.compile("\\{lang:([^}]+)}");

    private final YamlConfiguration yaml;
    private final YamlConfiguration rains;

    public Messages(YamlConfiguration yaml, YamlConfiguration rains) {
        this.yaml = yaml;
        this.rains = rains;
    }

    /** Replace every {lang:key} with the text from rains_*.yml. Used for the whole rain file while it loads. */
    public String rainText(String text) {
        if (text.indexOf("{lang:") < 0) {
            return text;
        }
        Matcher m = LANG.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(text(rains, m.group(1).trim(), m.group(1))));
        }
        return m.appendTail(out).toString();
    }

    /** With an explicit default Bukkit would skip the bundled texts, so it is applied last. */
    private static String text(YamlConfiguration from, String path, String def) {
        String text = from.getString(path);
        return text == null ? def : text;
    }

    public String raw(String path, String def) {
        return text(yaml, path, def);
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

    public static String format(OfflinePlayer player, String text, String... values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return Colors.parse(Hooks.glyphs(player == null ? text : Hooks.placeholders(player, text)));
    }

    /** Send a prefixed line; an empty text in the file switches the message off. */
    public void send(CommandSender to, String path, String... values) {
        sendRaw(to, raw(path, path), values);
    }

    /** Send a prefixed line that does not come from the messages file. */
    public void sendRaw(CommandSender to, String text, String... values) {
        if (!text.isEmpty()) {
            OfflinePlayer player = to instanceof Player ? (Player) to : null;
            to.sendMessage(format(player, raw("prefix", "")) + format(player, text, values));
        }
    }

    public void sendList(CommandSender to, String path) {
        for (String line : rawList(path)) {
            to.sendMessage(format(null, line));
        }
    }
}
