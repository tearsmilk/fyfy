package me.tearsmilk.startyfy.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "90", "10m", "1h30m", "2d": seconds. */
public final class Times {

    private static final Pattern PART = Pattern.compile("(\\d+)([a-zа-я]*)");

    private Times() {}

    /** @return seconds, or -1 when it cannot be understood */
    public static long parse(String text) {
        String t = text.toLowerCase(Locale.ROOT).replace(" ", "");
        Matcher m = PART.matcher(t);
        long sum = 0;
        int at = 0;
        while (at < t.length()) {
            if (!m.find(at) || m.start() != at || m.group(1).length() > 9) {
                return -1;
            }
            long unit;
            switch (m.group(2)) {
                case "": case "s": case "sec": case "с": case "сек":
                    unit = 1;
                    break;
                case "m": case "min": case "м": case "мин":
                    unit = 60;
                    break;
                case "h": case "ч": case "час":
                    unit = 3600;
                    break;
                case "d": case "д": case "дн":
                    unit = 86400;
                    break;
                case "w": case "н": case "нед":
                    unit = 604800;
                    break;
                default:
                    return -1;
            }
            sum += Long.parseLong(m.group(1)) * unit;
            at = m.end();
        }
        return t.isEmpty() ? -1 : sum;
    }
}
