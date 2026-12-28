package me.tearsmilk.buyerfy.till;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.util.Messages;
import me.tearsmilk.buyerfy.util.SafeFile;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** The files of one section: NAME.yml and its texts NAME_LANGUAGE.yml. */
public final class Files {

    private final BuyerFyPlugin plugin;
    private final String section;
    private volatile YamlConfiguration settings;
    private volatile Messages texts;

    public Files(BuyerFyPlugin plugin, String section) {
        this.plugin = plugin;
        this.section = section;
    }

    /** @return whether there are other settings now; with a mistake in the file everything stays as it was */
    public boolean reload() {
        for (String name : new String[] {section + ".yml", section + "_ru_ru.yml", section + "_en_en.yml"}) {
            if (!new File(plugin.getDataFolder(), name).exists()) {
                plugin.saveResource(name, false);
            }
        }
        String language = section + "_" + plugin.getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT) + ".yml";
        String file = new File(plugin.getDataFolder(), language).exists() ? language : section + "_ru_ru.yml";
        YamlConfiguration words = read(file);
        words = words == null ? bundled(file) : words;
        words.setDefaults(bundled(plugin.getResource(file) != null ? file : section + "_en_en.yml"));
        texts = new Messages(words);
        YamlConfiguration now = read(section + ".yml");
        if (now == null && settings != null) {
            return false;
        }
        settings = now == null ? bundled(section + ".yml") : now;
        return true;
    }

    /** Null when the file has a mistake; it is reported and never written over. */
    private YamlConfiguration read(String name) {
        try {
            return SafeFile.parse(SafeFile.read(new File(plugin.getDataFolder(), name)));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(name + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = plugin.getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    public YamlConfiguration settings() {
        return settings;
    }

    public Messages texts() {
        return texts;
    }

    /** The name of an item for people, raw. */
    public String name(String key) {
        String text = texts.raw("items." + key, null);
        text = text == null ? plugin.messages().raw("items." + key, null) : text;
        return text == null ? me.tearsmilk.buyerfy.util.Translate.token(key) : text; // the game shows it in the language of the player
    }
}
