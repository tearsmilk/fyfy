package me.tearsmilk.trophyfy.util;

import org.bukkit.ChatColor;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Color + text helpers. Supports legacy '&' codes and '&#RRGGBB' hex (1.16+). */
public final class Text {

    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");

    private Text() {}

    public static String color(String input) {
        if (input == null || input.isEmpty()) {
            return input == null ? "" : input;
        }
        String out = input;
        Matcher matcher = HEX.matcher(out);
        if (matcher.find()) {
            StringBuffer sb = new StringBuffer();
            matcher.reset();
            while (matcher.find()) {
                String hex = matcher.group(1);
                matcher.appendReplacement(sb, Matcher.quoteReplacement(toHex(hex)));
            }
            matcher.appendTail(sb);
            out = sb.toString();
        }
        return ChatColor.translateAlternateColorCodes('&', out);
    }

    /** Build the hex color sequence, falling back to a plain reset if unsupported. */
    private static String toHex(String hex) {
        try {
            // net.md_5.bungee.api.ChatColor#of(String) exists on Spigot/Paper 1.16+.
            Class<?> bungee = Class.forName("net.md_5.bungee.api.ChatColor");
            Object chatColor = bungee.getMethod("of", String.class).invoke(null, "#" + hex);
            return chatColor.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Strip all color so plain text can be measured or logged. */
    public static String strip(String input) {
        return ChatColor.stripColor(color(input));
    }
}
