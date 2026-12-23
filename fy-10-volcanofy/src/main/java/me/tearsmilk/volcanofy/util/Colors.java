package me.tearsmilk.volcanofy.util;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Text formatting that ends up as plain legacy strings, so it works the same on
 * every server from 1.16.5 up. Supported:
 * <pre>
 *   &a &l            legacy codes
 *   &#RRGGBB         hex, also <#RRGGBB> and {#RRGGBB}
 *   <red> <bold>     named tags with closing tags
 *   <gradient:#FF0000:#00FF00[:#0000FF...]>text</gradient>
 *   <rainbow>text</rainbow>
 * </pre>
 * Unknown tags (for example Nexo's &lt;glyph:id&gt; and &lt;shift:8&gt;) are kept as they are.
 */
public final class Colors {

    private static final char S = '\u00a7';
    private static final Map<String, Character> NAMES = new HashMap<>();
    private static final Map<String, Character> DECOR = new HashMap<>();

    static {
        String[] names = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
                "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};
        for (int i = 0; i < names.length; i++) {
            NAMES.put(names[i], Character.forDigit(i, 16));
        }
        Object[][] decor = {{'l', "bold", "b"}, {'o', "italic", "i", "em"}, {'n', "underlined", "u"},
                {'m', "strikethrough", "st"}, {'k', "obfuscated", "obf"}};
        for (Object[] d : decor) {
            for (int i = 1; i < d.length; i++) {
                DECOR.put((String) d[i], (Character) d[0]);
            }
        }
    }

    private enum Kind { TEXT, COLOR, POP, DECOR_ON, DECOR_OFF, RESET, GRADIENT, GRADIENT_END }

    private static final class Token {
        final Kind kind;
        final String value;
        int length; // for GRADIENT: visible characters inside

        Token(Kind kind, String value) {
            this.kind = kind;
            this.value = value;
        }
    }

    private Colors() {}

    public static String parse(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        List<Token> tokens = tokenize(input);
        Token open = null;
        for (Token t : tokens) {
            if (t.kind == Kind.GRADIENT) {
                open = t;
            } else if (t.kind == Kind.GRADIENT_END) {
                open = null;
            } else if (t.kind == Kind.TEXT && open != null && t.value.length() <= 2) {
                open.length++;
            }
        }

        StringBuilder out = new StringBuilder(input.length() * 2);
        Deque<String> stack = new ArrayDeque<>();
        TreeSet<Character> decor = new TreeSet<>();
        String color = "";
        String written = "";
        int[][] stops = null;
        int index = 0;
        int length = 0;
        for (Token t : tokens) {
            switch (t.kind) {
                case COLOR:
                    stack.push(color);
                    color = t.value;
                    if (t.value.length() == 1) {
                        decor.clear(); // legacy behaviour: "&a" also drops bold and friends
                    }
                    stops = null;
                    break;
                case POP:
                    color = stack.isEmpty() ? "" : stack.pop();
                    break;
                case DECOR_ON:
                    decor.add(t.value.charAt(0));
                    break;
                case DECOR_OFF:
                    decor.remove(t.value.charAt(0));
                    break;
                case RESET:
                    color = "";
                    stack.clear();
                    decor.clear();
                    stops = null;
                    break;
                case GRADIENT:
                    stops = stops(t.value);
                    index = 0;
                    length = t.length;
                    break;
                case GRADIENT_END:
                    stops = null;
                    break;
                default:
                    if (t.value.length() > 2) { // a foreign tag: never split it with codes
                        out.append(t.value);
                        break;
                    }
                    String current = stops == null ? color : at(stops, index++, length);
                    StringBuilder style = new StringBuilder(current.isEmpty() ? "r" : current).append('|');
                    for (char c : decor) {
                        style.append(c);
                    }
                    String wanted = style.toString();
                    if (!wanted.equals(written) && !(written.isEmpty() && wanted.equals("r|"))) {
                        code(out, current);
                        for (char c : decor) {
                            out.append(S).append(c);
                        }
                        written = wanted;
                    }
                    out.append(t.value);
            }
        }
        return out.toString();
    }

    /**
     * Names of entities are cut by the server at 256 characters with all codes counted, and a bold gradient takes 17
     * for every letter. A longer text gets the same letters with fewer steps of colour.
     *
     * @param legacy a text from {@link #parse}
     */
    public static String fit(String legacy, int max) {
        String out = legacy;
        for (int step = 2; out.length() > max && step < 64; step++) {
            StringBuilder b = new StringBuilder();
            String written = null; // the codes in force
            int since = 0;
            StringBuilder codes = new StringBuilder();
            for (int i = 0; i < legacy.length(); i++) {
                if (legacy.charAt(i) == S && i + 1 < legacy.length()) {
                    codes.append(legacy, i, i + 2);
                    i++;
                    continue;
                }
                if (codes.length() > 0) {
                    String now = codes.toString();
                    codes.setLength(0);
                    boolean shade = written != null && since < step && now.length() >= 14 && written.length() == now.length()
                            && now.charAt(1) == 'x' && written.charAt(1) == 'x' && now.substring(14).equals(written.substring(14));
                    if (!shade) {
                        b.append(now);
                        written = now;
                        since = 0;
                    }
                }
                b.append(legacy.charAt(i));
                since++;
            }
            out = b.toString();
        }
        return out;
    }

    private static void code(StringBuilder out, String color) {
        if (color.isEmpty()) {
            out.append(S).append('r');
        } else if (color.length() == 1) {
            out.append(S).append(color);
        } else {
            out.append(S).append('x');
            for (char c : color.toCharArray()) {
                out.append(S).append(c);
            }
        }
    }

    private static List<Token> tokenize(String in) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        while (i < in.length()) {
            char c = in.charAt(i);
            if ((c == '&' || c == S) && i + 1 < in.length()) {
                char n = Character.toLowerCase(in.charAt(i + 1));
                if (n == '#' && isHex(in, i + 2)) {
                    out.add(new Token(Kind.COLOR, in.substring(i + 2, i + 8).toLowerCase(Locale.ROOT)));
                    i += 8;
                    continue;
                }
                if (n == 'x' && i + 14 <= in.length()) {
                    StringBuilder hex = new StringBuilder();
                    for (int k = i + 3; k < i + 14; k += 2) {
                        hex.append(in.charAt(k));
                    }
                    if (isHex(hex.toString(), 0)) {
                        out.add(new Token(Kind.COLOR, hex.toString().toLowerCase(Locale.ROOT)));
                        i += 14;
                        continue;
                    }
                }
                if (Character.digit(n, 16) >= 0) {
                    out.add(new Token(Kind.COLOR, String.valueOf(n)));
                    i += 2;
                    continue;
                }
                if ("klmno".indexOf(n) >= 0) {
                    out.add(new Token(Kind.DECOR_ON, String.valueOf(n)));
                    i += 2;
                    continue;
                }
                if (n == 'r') {
                    out.add(new Token(Kind.RESET, ""));
                    i += 2;
                    continue;
                }
            }
            if (c == '{' && i + 8 < in.length() && in.charAt(i + 1) == '#' && isHex(in, i + 2) && in.charAt(i + 8) == '}') {
                out.add(new Token(Kind.COLOR, in.substring(i + 2, i + 8).toLowerCase(Locale.ROOT)));
                i += 9;
                continue;
            }
            if (c == '<') {
                int end = in.indexOf('>', i);
                if (end > i + 1) {
                    Token tag = tag(in.substring(i + 1, end));
                    if (tag != null) {
                        out.add(tag);
                        i = end + 1;
                        continue;
                    }
                }
            }
            int size = Character.charCount(in.codePointAt(i));
            out.add(new Token(Kind.TEXT, in.substring(i, i + size)));
            i += size;
        }
        return out;
    }

    private static Token tag(String raw) {
        String t = raw.toLowerCase(Locale.ROOT);
        boolean closing = t.startsWith("/");
        String name = closing ? t.substring(1) : t;
        if (name.equals("reset") || name.equals("r")) {
            return new Token(Kind.RESET, "");
        }
        if (name.equals("rainbow") || name.equals("gradient") || name.startsWith("gradient:")) {
            if (closing) {
                return new Token(Kind.GRADIENT_END, "");
            }
            return stops(name) == null ? null : new Token(Kind.GRADIENT, name);
        }
        if (DECOR.containsKey(name)) {
            return new Token(closing ? Kind.DECOR_OFF : Kind.DECOR_ON, String.valueOf(DECOR.get(name)));
        }
        if (NAMES.containsKey(name)) {
            return closing ? new Token(Kind.POP, "") : new Token(Kind.COLOR, named(NAMES.get(name)));
        }
        if (name.length() == 7 && name.charAt(0) == '#' && isHex(name, 1)) {
            return closing ? new Token(Kind.POP, "") : new Token(Kind.COLOR, name.substring(1));
        }
        if (name.startsWith("glyph:") || name.startsWith("shift:") || name.startsWith("g:")) {
            return new Token(Kind.TEXT, "<" + raw + ">");
        }
        return null;
    }

    /** Exact vanilla RGB of a named colour. */
    private static String named(char code) {
        int n = Character.digit(code, 16);
        int base = n >= 8 ? 0x55 : 0;
        int r = base + ((n & 4) != 0 ? 0xAA : 0);
        int g = base + ((n & 2) != 0 ? 0xAA : 0);
        int b = base + ((n & 1) != 0 ? 0xAA : 0);
        if (n == 6) {
            r = 0xFF;
        }
        return String.format("%02x%02x%02x", r, g, b);
    }

    private static int[][] stops(String tag) {
        if (tag.equals("rainbow")) {
            int[][] out = new int[7][];
            for (int i = 0; i < 7; i++) {
                int rgb = Color.HSBtoRGB(i / 7f, 0.75f, 1f);
                out[i] = new int[] {rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255};
            }
            return out;
        }
        String[] parts = tag.split(":");
        List<int[]> out = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i];
            if (p.length() == 7 && p.charAt(0) == '#' && isHex(p, 1)) {
                out.add(rgb(p));
            } else if (NAMES.containsKey(p)) {
                out.add(rgb('#' + named(NAMES.get(p))));
            } else {
                return null;
            }
        }
        return out.size() < 2 ? null : out.toArray(new int[0][]);
    }

    private static String at(int[][] stops, int index, int length) {
        double pos = length <= 1 ? 0 : Math.min(1D, index / (double) (length - 1)) * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) pos);
        double f = pos - i;
        StringBuilder hex = new StringBuilder();
        for (int c = 0; c < 3; c++) {
            hex.append(String.format("%02x", (int) Math.round(stops[i][c] + (stops[i + 1][c] - stops[i][c]) * f)));
        }
        return hex.toString();
    }

    private static boolean isHex(String s, int from) {
        if (from + 6 > s.length()) {
            return false;
        }
        for (int i = from; i < from + 6; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** "#RRGGBB" to {r, g, b}; white when malformed. */
    public static int[] rgb(String hex) {
        String h = hex != null && hex.startsWith("#") ? hex.substring(1) : hex;
        if (h == null || !isHex(h, 0)) {
            return new int[] {255, 255, 255};
        }
        int v = Integer.parseInt(h.substring(0, 6), 16);
        return new int[] {v >> 16, v >> 8 & 255, v & 255};
    }

    /** Turn section-sign codes into "&" / "&#RRGGBB" for other plugins' config files. */
    public static String toAmpersand(String legacy) {
        return legacy.replaceAll("\u00a7x\u00a7(.)\u00a7(.)\u00a7(.)\u00a7(.)\u00a7(.)\u00a7(.)", "&#$1$2$3$4$5$6").replace(S, '&');
    }
}
