package me.tearsmilk.relogfy.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Changes an older config.yml as text, so that the owner's comments and values stay. */
public final class ConfigUpgrade {

    private static final String ELYTRA = "combat.movement.elytra";
    private static final String PEARL = "combat.cooldowns.pearl";
    private static final Pattern VERSION = Pattern.compile("(?m)^config-version:");
    private static final Pattern ELYTRA_VALUE = Pattern.compile("(?m)^[ \\t]+elytra:[ \\t]*(\\w+)");
    /** The first "seconds" at or below the line of the pearl, comments aside. */
    private static final Pattern PEARL_VALUE = Pattern.compile(
            "(?m)^[ \\t]+pearl:[^#\\n]*?(?:(?:#[^\\n]*)?\\n(?:[ \\t]*#[^\\n]*\\n)*[^#\\n]*?)*?\\bseconds:[ \\t]*(\\d+)");

    private ConfigUpgrade() {}

    /**
     * Version 2: pearls and elytra are free in combat. Only values that are still the old defaults change.
     *
     * @return the new text, or null when the file is up to date
     */
    public static String upgrade(String text) throws InvalidConfigurationException {
        if (VERSION.matcher(text).find()) {
            return null;
        }
        YamlConfiguration old = read(text);
        String next = text;
        if (old.isBoolean(ELYTRA) && old.getBoolean(ELYTRA)) {
            next = replace(next, ELYTRA_VALUE, "false");
            old.set(ELYTRA, false);
        }
        if (old.getInt(PEARL + ".seconds") == 16 && "ENDER_PEARL".equalsIgnoreCase(old.getString(PEARL + ".item"))) {
            next = replace(next, PEARL_VALUE, "0");
            old.set(PEARL + ".seconds", 0);
        }
        if (!read(next).getValues(true).toString().equals(old.getValues(true).toString())) {
            throw new InvalidConfigurationException("the lines " + ELYTRA + " and " + PEARL + ".seconds were not found");
        }
        return next + (next.endsWith("\n") ? "" : "\n") + "\n# Версия файла для обновлений плагина. Не менять.\nconfig-version: 2\n";
    }

    private static String replace(String text, Pattern value, String with) {
        Matcher m = value.matcher(text);
        return m.find() ? text.substring(0, m.start(1)) + with + text.substring(m.end(1)) : text;
    }

    private static YamlConfiguration read(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }
}
