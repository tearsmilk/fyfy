package me.tearsmilk.clanfy.core;

import java.util.Locale;
import java.util.regex.Pattern;

/** What a clan may be called. */
public final class Names {

    private static final Pattern LETTERS = Pattern.compile("[A-Za-zА-Яа-яЁё0-9]+");
    /** Russian letters that look like Latin ones, and what they look like. */
    private static final String RUSSIAN = "авекмнорстухё";
    private static final String LATIN = "abekmhopctyxe";

    private Names() {}

    public enum Why { FINE, LENGTH, LETTERS }

    public static Why check(String name, int least, int most) {
        return !LETTERS.matcher(name).matches() ? name.isEmpty() ? Why.LENGTH : Why.LETTERS : name.length() < least || name.length() > most ? Why.LENGTH : Why.FINE;
    }

    /** Two names with the same key are one name: big and small letters are the same, and so are letters nobody can tell apart. */
    static String key(String name) {
        StringBuilder out = new StringBuilder();
        for (char c : name.toLowerCase(Locale.ROOT).toCharArray()) {
            int at = RUSSIAN.indexOf(c);
            out.append(at < 0 ? c : LATIN.charAt(at));
        }
        return out.toString();
    }
}
