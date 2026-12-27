package me.tearsmilk.yumi.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A length of time as people write it: 3y, 2m (months!), 1w, 30d, 12h, 1m15d, also with spaces. Minutes and seconds are
 * "min" and "s". Months and years go by the calendar: 1m from the 27th ends on the 27th.
 */
public final class Span {

    public static final Span FOREVER = new Span(0, 0);
    private static final Pattern PART = Pattern.compile("(\\d{1,6})(min|[ymwdhs])");
    /** Nothing sensible is longer. */
    private static final long MOST_MONTHS = 12 * 100;

    public final long months;
    public final long seconds;

    private Span(long months, long seconds) {
        this.months = months;
        this.seconds = seconds;
    }

    public static Span seconds(long seconds) {
        return seconds <= 0 ? FOREVER : new Span(0, seconds);
    }

    /** Null when it is none; "forever" and "0" are {@link #FOREVER}. */
    public static Span parse(String raw) {
        String text = raw.toLowerCase(Locale.ROOT).replace(" ", "");
        if (text.equals("forever") || text.equals("0")) {
            return FOREVER;
        }
        Matcher m = PART.matcher(text);
        long months = 0;
        long seconds = 0;
        int end = 0;
        while (m.find() && m.start() == end) {
            long n = Long.parseLong(m.group(1));
            switch (m.group(2)) {
                case "y":
                    months += n * 12;
                    break;
                case "m":
                    months += n;
                    break;
                case "w":
                    seconds += n * 604800;
                    break;
                case "d":
                    seconds += n * 86400;
                    break;
                case "h":
                    seconds += n * 3600;
                    break;
                case "min":
                    seconds += n * 60;
                    break;
                default:
                    seconds += n;
            }
            end = m.end();
        }
        return end == 0 || end != text.length() || months > MOST_MONTHS || seconds > MOST_MONTHS * 31 * 86400 || months + seconds == 0 ? null : new Span(months, seconds);
    }

    public boolean forever() {
        return months == 0 && seconds == 0;
    }

    /** Milliseconds; 0 = never. */
    public long end(long from, ZoneId zone) {
        return forever() ? 0 : ZonedDateTime.ofInstant(Instant.ofEpochMilli(from), zone).plusMonths(months).plusSeconds(seconds).toInstant().toEpochMilli();
    }
}
