package me.tearsmilk.startyfy.util;

import me.tearsmilk.startyfy.hook.Hooks;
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

    /** The same for a name of an entity, which may not be longer than 256 characters with its codes. */
    public static String name(String text, String... values) {
        return Colors.fit(shared(text, values), 256);
    }

    private static final char LITERAL = '\u0001';

    /** A value typed by a player: shown exactly as it is, colour codes, tags and placeholders in it do nothing. */
    public static String literal(String typed) {
        return LITERAL + typed.replace(LITERAL, ' ').replace('\u00a7', '&');
    }

    /**
     * Placeholders of other plugins are filled in first and never looked for in the values.
     * @param player whose placeholders to fill in, or null to leave them as they are
     */
    public static String format(OfflinePlayer player, String text, String... values) {
        text = player == null ? text : Hooks.placeholders(player, text);
        boolean typed = false;
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i + 1].indexOf(LITERAL) == 0) {
                typed = true;
            } else {
                text = text.replace("{" + values[i] + "}", values[i + 1]);
            }
        }
        text = Colors.parse(Hooks.glyphs(text));
        if (typed) {
            text = literals(text, values);
        }
        return text;
    }

    /** One pass from left to right, so that a typed "{other}" is not filled in either. */
    private static String literals(String text, String... values) {
        StringBuilder out = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            int next = at + 1;
            String put = String.valueOf(text.charAt(at));
            for (int i = 0; put.equals("{") && i + 1 < values.length; i += 2) {
                if (values[i + 1].indexOf(LITERAL) == 0 && text.startsWith("{" + values[i] + "}", at)) {
                    put = values[i + 1].substring(1);
                    next = at + values[i].length() + 2;
                    break;
                }
            }
            out.append(put);
            at = next;
        }
        return out.toString();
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

    // ---------------------------------------------------------------- numbers

    /** "2 min 5 s" in the language of the texts. */
    public String time(long seconds) {
        long s = Math.max(0, seconds);
        StringBuilder out = new StringBuilder();
        long[] parts = {s / 86400, s % 86400 / 3600, s % 3600 / 60, s % 60};
        String[] units = {"time.day", "time.hour", "time.minute", "time.second"};
        int shown = 0;
        for (int i = 0; i < 4 && shown < 2; i++) {
            if (parts[i] > 0 || i == 3 && shown == 0) {
                out.append(shown > 0 ? " " : "").append(parts[i]).append(raw(units[i], ""));
                shown++;
            } else if (shown > 0) {
                shown++; // "1 h 5 s" helps nobody
            }
        }
        return out.toString();
    }

    /** 12345.6 as "12 346"; small numbers keep one digit after the point. */
    public String number(double value) {
        if (value > 0 && value < 10 && value != Math.rint(value)) {
            return String.format(java.util.Locale.ROOT, "%.1f", value);
        }
        return String.format(java.util.Locale.ROOT, "%,d", Math.round(value)).replace(',', ' ');
    }

    /** 0.2345 as "23.5". */
    public String percent(double part) {
        return String.format(java.util.Locale.ROOT, "%.1f", part * 100);
    }
}
