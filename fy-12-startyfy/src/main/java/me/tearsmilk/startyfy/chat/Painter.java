package me.tearsmilk.startyfy.chat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Colours of what a player types, and what a piece of text looks like after another one. No Bukkit. */
final class Painter {

    private static final char S = '\u00a7';
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    private Painter() {}

    /** Only the codes he may use become colours, the others stay visible as typed. */
    static String typed(String text, boolean colors, boolean formats, boolean hex) {
        String t = text.replace(String.valueOf(S), "");
        if (hex) {
            Matcher m = HEX.matcher(t);
            StringBuffer out = new StringBuffer();
            while (m.find()) {
                StringBuilder code = new StringBuilder().append(S).append('x');
                for (char c : m.group(1).toCharArray()) {
                    code.append(S).append(c);
                }
                m.appendReplacement(out, code.toString());
            }
            t = m.appendTail(out).toString();
        }
        if (colors) {
            t = t.replaceAll("&([0-9a-fA-F])", S + "$1");
        }
        if (formats) {
            t = t.replaceAll("&([l-oL-OrR])", S + "$1"); // not the unreadable one
        }
        return t;
    }

    /** The codes in force at the end of the text, to put before what follows. */
    static String tail(String legacy) {
        String color = "";
        StringBuilder formats = new StringBuilder();
        for (int i = 0; i + 1 < legacy.length(); i++) {
            if (legacy.charAt(i) != S) {
                continue;
            }
            char c = Character.toLowerCase(legacy.charAt(i + 1));
            if (c == 'x' && i + 14 <= legacy.length()) {
                color = legacy.substring(i, i + 14);
                formats.setLength(0);
                i += 13;
            } else if (Character.digit(c, 16) >= 0 || c == 'r') {
                color = "" + S + c;
                formats.setLength(0);
                i++;
            } else if ("klmno".indexOf(c) >= 0) {
                formats.append(S).append(c);
                i++;
            }
        }
        return color + formats;
    }

    static String plain(String legacy) {
        return legacy.replaceAll("(?i)" + S + "[0-9a-fk-orx]", "");
    }
}
