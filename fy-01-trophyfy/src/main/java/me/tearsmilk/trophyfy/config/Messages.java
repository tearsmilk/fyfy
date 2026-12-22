package me.tearsmilk.trophyfy.config;

import me.tearsmilk.trophyfy.util.GlyphService;
import me.tearsmilk.trophyfy.util.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Loads and formats messages.yml. Placeholders are written as {name}. */
public final class Messages {

    private FileConfiguration cfg;
    private String prefix = "";
    private GlyphService glyphs;

    public Messages(File messagesFile) {
        load(messagesFile);
    }

    /** Attach a glyph resolver so {glyph:name} tokens render from a resource pack. */
    public void setGlyphs(GlyphService glyphs) {
        this.glyphs = glyphs;
        // prefix may contain a glyph too
        this.prefix = render(cfg.getString("prefix", ""));
    }

    public void load(File messagesFile) {
        this.cfg = YamlConfiguration.loadConfiguration(messagesFile);
        this.prefix = render(cfg.getString("prefix", ""));
    }

    /** Apply colors, then resolve glyph tokens. */
    private String render(String input) {
        String colored = Text.color(input);
        return glyphs == null ? colored : glyphs.apply(colored);
    }

    /** Raw colored string at path (no prefix, no replacements). */
    public String raw(String path) {
        return render(cfg.getString(path, path));
    }

    /** Colored string at path with {key}->value replacements (no prefix). */
    public String get(String path, String... placeholders) {
        return render(replace(cfg.getString(path, path), placeholders));
    }

    /** Colored, prefixed line. */
    public String line(String path, String... placeholders) {
        return prefix + get(path, placeholders);
    }

    public List<String> list(String path) {
        List<String> out = new ArrayList<>();
        for (String s : cfg.getStringList(path)) {
            out.add(render(s));
        }
        return out;
    }

    /** Send a prefixed line to a sender. Blank message = nothing sent. */
    public void send(CommandSender to, String path, String... placeholders) {
        String body = cfg.getString(path, "");
        if (body == null || body.isEmpty()) {
            return;
        }
        to.sendMessage(prefix + render(replace(body, placeholders)));
    }

    public void sendList(CommandSender to, String path) {
        for (String s : list(path)) {
            to.sendMessage(s);
        }
    }

    public String prefix() {
        return prefix;
    }

    private static String replace(String input, String... placeholders) {
        if (placeholders == null || placeholders.length == 0) {
            return input;
        }
        String out = input;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            out = out.replace("{" + placeholders[i] + "}", String.valueOf(placeholders[i + 1]));
        }
        return out;
    }
}
