package me.tearsmilk.meteorfy.util;

import me.tearsmilk.meteorfy.hook.Hooks;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;

/** Texts of the selected language. Keys missing in the user's file come from the bundled one. */
public final class Messages {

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

    /** The same for one reader, so that placeholders about him work. */
    public String line(CommandSender to, String path, String... values) {
        return format(to instanceof Player ? (Player) to : null, raw(path, path), values);
    }

    /** A text everybody sees (boss bar, hologram): placeholders about the server work, those about a player cannot. */
    public static String shared(String text, String... values) {
        return format(null, Hooks.placeholders(null, text), values);
    }

    /** @param player whose placeholders to fill in, or null to leave them as they are */
    public static String format(OfflinePlayer player, String text, String... values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return Colors.parse(Hooks.glyphs(player == null ? text : Hooks.placeholders(player, text)));
    }

    /** Send a prefixed line; an empty text in the file switches the message off. */
    public void send(CommandSender to, String path, String... values) {
        String text = raw(path, path);
        if (!text.isEmpty()) {
            OfflinePlayer player = to instanceof Player ? (Player) to : null;
            to.sendMessage(format(player, raw("prefix", "")) + format(player, text, values));
        }
    }

    public void sendList(CommandSender to, String path) {
        for (String line : yaml.getStringList(path)) {
            to.sendMessage(format(to instanceof Player ? (Player) to : null, line));
        }
    }
}
