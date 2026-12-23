package me.tearsmilk.bossfy.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Changes an older config.yml as text, so that the owner's comments and values stay. */
public final class ConfigUpgrade {

    private static final Pattern VERSION = Pattern.compile("(?m)^config-version:");
    /** The line of arena.pvp: "arena:" at the left edge, then only indented, empty or comment lines. */
    private static final Pattern ARENA_PVP = Pattern.compile("(?m)^arena:[^\\n]*\\n(?:(?:[ \\t#][^\\n]*|\\r?)\\n)*?[ \\t]+pvp:[ \\t]*(true)\\b");

    private ConfigUpgrade() {}

    /** @return the new text, or null when the file is up to date */
    public static String upgrade(String text) {
        if (VERSION.matcher(text).find()) {
            return null;
        }
        // 2: PvP in arenas is off unless the owner turns it on
        Matcher m = ARENA_PVP.matcher(text);
        String next = m.find() ? text.substring(0, m.start(1)) + "false" + text.substring(m.end(1)) : text;
        return next + (next.endsWith("\n") ? "" : "\n") + "\n# Версия файла для обновлений плагина. Не менять.\nconfig-version: 2\n";
    }
}
