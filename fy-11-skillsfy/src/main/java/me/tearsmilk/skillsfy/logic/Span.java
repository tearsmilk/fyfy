package me.tearsmilk.skillsfy.logic;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A length of time written by a human: "90", "30m", "1h30m", "2d". */
public final class Span {

    private static final Pattern PART = Pattern.compile("(\\d{1,9})([smhd]?)");
    /** Ten years: more than that is a slip of the finger. */
    private static final long MAX = 86400L * 3650;

    private Span() {
    }

    /** @return seconds. @throws IllegalArgumentException when it is not a time or is 0 */
    public static long parse(Object value) {
        String text = String.valueOf(value).trim().toLowerCase(Locale.ROOT).replace(" ", "");
        long sum = 0;
        int at = 0;
        Matcher m = PART.matcher(text);
        while (m.find() && m.start() == at) {
            long n = Long.parseLong(m.group(1));
            String unit = m.group(2);
            sum += n * (unit.equals("d") ? 86400 : unit.equals("h") ? 3600 : unit.equals("m") ? 60 : 1);
            at = m.end();
        }
        if (text.isEmpty() || at != text.length() || sum <= 0 || sum > MAX) {
            throw new IllegalArgumentException("\"" + value + "\" is not a time, 30m or 1h30m is expected");
        }
        return sum;
    }
}
