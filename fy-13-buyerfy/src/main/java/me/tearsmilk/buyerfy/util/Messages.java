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

    public static String format(OfflinePlayer player, String text, String... values) {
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
            to.sendMessage(format(player, raw("prefix", "")) + format(player, text, values));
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
