package me.tearsmilk.auctionfy.market;

import me.tearsmilk.auctionfy.util.Messages;

import java.util.ArrayList;
import java.util.List;

/** Raw lines of the texts with their words filled in. No Bukkit. */
final class MarketText {

    private MarketText() {}

    /**
     * A line that is nothing but {word} becomes the lines of that value, or disappears when the value is empty; in the other
     * lines the words and plurals are filled in. The colours stay names: the core turns them into colours.
     */
    static List<String> fill(List<String> lines, String... values) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            String whole = line.matches("\\{[a-z-]+}") ? value(line.substring(1, line.length() - 1), values) : null;
            if (whole == null) {
                out.add(one(line, values));
            } else if (!whole.isEmpty()) {
                for (String part : whole.split("\n", -1)) {
                    out.add(one(part, values));
                }
            }
        }
        return out;
    }

    static String one(String line, String... values) {
        String text = Messages.plurals(line, values);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", values[i + 1]);
        }
        return text;
    }

    private static String value(String word, String... values) {
        for (int i = 0; i + 1 < values.length; i += 2) {
            if (values[i].equals(word)) {
                return values[i + 1];
            }
        }
        return null;
    }

    /** "11ч. 59мин. 36сек.": the hours only when there are some, the minutes when there are hours or minutes. */
    static String left(long millis, String hours, String minutes, String seconds) {
        long[] p = MarketRules.parts(millis + 999); // 0.4 s left is still a second, not "0"
        StringBuilder b = new StringBuilder();
        if (p[0] > 0) {
            b.append(one(hours, "n", String.valueOf(p[0])));
        }
        if (p[0] > 0 || p[1] > 0) {
            b.append(one(minutes, "n", String.valueOf(p[1])));
        }
        return b.append(one(seconds, "n", String.valueOf(p[2]))).toString().trim();
    }
}
