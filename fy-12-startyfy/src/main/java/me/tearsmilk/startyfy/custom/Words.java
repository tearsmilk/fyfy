package me.tearsmilk.startyfy.custom;

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {word} in a text of a menu. Colours ({#RRGGBB}) and glyphs ({glyph:id}) are not words and stay. No Bukkit. */
final class Words {

    private static final Pattern WORD = Pattern.compile("\\{([a-z][a-z0-9_]*)}");

    private Words() {}

    /** @param value null = a word nobody knows, it stays as it is */
    static String fill(String text, Function<String, String> value) {
        if (text == null || text.indexOf('{') < 0) {
            return text;
        }
        Matcher m = WORD.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String v = value.apply(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? m.group() : v));
        }
        return m.appendTail(out).toString();
    }
}
