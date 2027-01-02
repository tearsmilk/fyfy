package me.tearsmilk.chestfy.util;

import me.tearsmilk.chestfy.hook.Hooks;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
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

    /** A part of the file, or null; the file of the user wins as a whole. */
    public ConfigurationSection section(String path) {
        // Asked without a look first, Bukkit would invent an empty section where only the bundled file has one.
        return yaml.get(path, null) != null || yaml.getDefaults() == null ? yaml.getConfigurationSection(path)
                : yaml.getDefaults().getConfigurationSection(path);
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
        String text = raw(path, path);
        if (!text.isEmpty()) {
            OfflinePlayer player = to instanceof Player ? (Player) to : null;
            to.sendMessage(format(player, raw("prefix", "")) + format(player, text, values));
        }
    }

    public void sendList(CommandSender to, String path) {
        for (String line : yaml.getStringList(path)) {
            to.sendMessage(format(null, line));
        }
    }
}
