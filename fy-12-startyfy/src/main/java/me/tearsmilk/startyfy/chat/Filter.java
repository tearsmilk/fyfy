package me.tearsmilk.startyfy.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Spam, capitals, advertising, bad words. No Bukkit. */
final class Filter {

    /** Why a line was stopped (a key of the texts), or the line as it may be shown. */
    static final class Result {
        final String why;
        final String text;

        Result(String why, String text) {
            this.why = why;
            this.text = text;
        }
    }

    private static final class Past {
        long time;
        String text = "";
        long since;
        int count;
    }

    private static final Pattern IP = Pattern.compile("(?<![\\d.])(\\d{1,3})[.,](\\d{1,3})[.,](\\d{1,3})[.,](\\d{1,3})(?![\\d.])");
    static final Pattern SITE = Pattern.compile("(?i)(?:https?://)?(?:[a-z0-9\\u0430-\\u044f\\u0451-]+\\.)+(?:ru|su|com|net|org|gg|fun|me|xyz|pro|online|site|club|top|eu|io|by|kz|ua|info|biz|store|world|space|link|host|cc|tv|us|de|\\u0440\\u0444)(?![a-z0-9\\u0430-\\u044f\\u0451-])(?::\\d+)?(?:/\\S*)?");

    private final LongSupplier clock;
    private final Map<UUID, Past> past = new ConcurrentHashMap<>();
    volatile long pauseMillis;
    volatile long repeatMillis;
    volatile int perHalfMinute;
    volatile int capsPercent;
    volatile int capsFrom;
    volatile boolean ads;
    volatile List<String> allowed = new ArrayList<>();
    volatile List<Pattern> words = new ArrayList<>();
    volatile boolean stretch;

    Filter(LongSupplier clock) {
        this.clock = clock;
    }

    void forget(UUID id) {
        past.remove(id);
    }

    static Pattern word(String w) {
        StringBuilder b = new StringBuilder("(?iu)");
        String clean = w.replace("*", "");
        b.append(w.startsWith("*") ? "" : "(?<![\\p{L}\\p{N}])");
        for (int i = 0; i < clean.length(); i++) { // "b.a_d" and "baaad" are the same word
            b.append(i == 0 ? "" : "[^\\p{L}\\p{N}]{0,2}").append(Pattern.quote(clean.substring(i, i + 1))).append('+');
        }
        return Pattern.compile(b.append(w.endsWith("*") ? "" : "(?![\\p{L}\\p{N}])").toString());
    }

    /** @param links he may write addresses */
    Result check(UUID id, String line, boolean links) {
        long now = clock.getAsLong();
        String text = line.trim();
        String same = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
        if (same.isEmpty()) {
            same = text;
        }
        Past p = past.computeIfAbsent(id, k -> new Past());
        synchronized (p) {
            if (p.time > 0 && now - p.time < pauseMillis) {
                return new Result("chat.too-fast", null);
            }
            if (now - p.since > 30_000) {
                p.since = now;
                p.count = 0;
            }
            if (perHalfMinute > 0 && p.count >= perHalfMinute) {
                return new Result("chat.too-many", null);
            }
            if (p.time > 0 && now - p.time < repeatMillis && same.equals(p.text)) {
                return new Result("chat.repeat", null);
            }
            if (ads && !links && ad(text)) {
                return new Result("chat.ad", null);
            }
            p.time = now;
            p.text = same;
            p.count++;
        }
        for (Pattern w : words) {
            Matcher m = w.matcher(text);
            StringBuffer out = new StringBuffer();
            while (m.find()) {
                StringBuilder stars = new StringBuilder();
                for (int i = 0; i < m.group().length(); i++) {
                    stars.append('*');
                }
                m.appendReplacement(out, stars.toString());
            }
            text = m.appendTail(out).toString();
        }
        if (stretch) {
            text = text.replaceAll("(?U)([\\p{L}!?)(])\\1{4,}", "$1$1$1");
        }
        return new Result(null, caps(text));
    }

    private boolean ad(String text) {
        Matcher ip = IP.matcher(text);
        while (ip.find()) {
            boolean real = true;
            for (int i = 1; i <= 4; i++) {
                real &= Integer.parseInt(ip.group(i)) < 256;
            }
            if (real && !allowed(ip.group().replace(',', '.'))) {
                return true;
            }
        }
        // "play . server . ru" and "play(dot)server(dot)ru"
        String tight = text.replaceAll("(?i)\\s*[(\\[]\\s*(dot|\\u0442\\u043e\\u0447\\u043a\\u0430|\\.)\\s*[)\\]]\\s*", ".").replaceAll("(?<=[a-zA-Z0-9]) \\. ?(?=[a-zA-Z])", ".");
        Matcher site = SITE.matcher(tight);
        while (site.find()) {
            if (!allowed(site.group().replaceFirst("(?i)^https?://", "").replaceAll("[:/].*$", ""))) {
                return true;
            }
        }
        return false;
    }

    private boolean allowed(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        for (String a : allowed) {
            if (h.equals(a) || h.endsWith("." + a)) {
                return true;
            }
        }
        return false;
    }

    private String caps(String text) {
        int letters = 0;
        int big = 0;
        for (char c : text.toCharArray()) {
            letters += Character.isLetter(c) ? 1 : 0;
            big += Character.isUpperCase(c) ? 1 : 0;
        }
        return capsPercent < 100 && letters >= capsFrom && big * 100 > letters * capsPercent ? text.toLowerCase(Locale.ROOT) : text;
    }
}
