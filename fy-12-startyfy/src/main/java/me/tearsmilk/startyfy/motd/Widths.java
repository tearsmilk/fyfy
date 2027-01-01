package me.tearsmilk.startyfy.motd;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** How wide a text is on the screen of a player without a resource pack. */
public final class Widths {

    private static final char S = '\u00a7';
    private static final int SPACE = 4;
    /** Letters that are not in the main font come from another one, half or wholly as wide as high. */
    private static final int OTHER = 5;
    private static final int OTHER_WIDE = 9;

    private final Map<Character, Integer> widths = new HashMap<>();

    /** @param file font-widths.txt: "width letters", closed here */
    public Widths(InputStream file) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                int gap = line.indexOf(' ');
                if (gap > 0 && !line.startsWith("#")) {
                    int width = Integer.parseInt(line.substring(0, gap));
                    for (char c : line.substring(gap + 1).toCharArray()) {
                        widths.put(c, width);
                    }
                }
            }
        }
    }

    private int letter(char c) {
        if (c == ' ' || c == '\u00a0') {
            return SPACE;
        }
        Integer known = widths.get(c);
        return known != null ? known : c >= 0x2e80 && c < 0xe000 || c >= 0xf900 && c < 0xfb00 || c >= 0xff01 && c < 0xff61 ? OTHER_WIDE : OTHER;
    }

    /** @param legacy with section signs, one line */
    public int of(String legacy) {
        int sum = 0;
        boolean bold = false;
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if (c == S && i + 1 < legacy.length()) {
                char code = Character.toLowerCase(legacy.charAt(++i));
                if (code == 'l') {
                    bold = true;
                } else if (code == 'r' || code == 'x' || Character.digit(code, 16) >= 0) {
                    bold = false; // a colour ends bold
                }
            } else if (!Character.isLowSurrogate(c)) {
                sum += letter(c) + (bold ? 1 : 0);
            }
        }
        return sum;
    }

    /** With spaces before it, so that it stands in the middle. A line that is too long stays as it is. */
    public String centre(String legacy, int line) {
        int spaces = Math.max(0, Math.round((line - of(legacy)) / 2f / SPACE));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < spaces; i++) {
            out.append(' ');
        }
        return out.append(legacy).toString();
    }
}
