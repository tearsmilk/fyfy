package me.tearsmilk.startyfy.motd;

/** Texts for places and clients that know only the sixteen old colours. */
final class Plain {

    private static final char S = '\u00a7';
    private static final int[] OLD = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    private Plain() {}

    /** The nearest old colour, as the eye sees it. */
    static char near(int rgb) {
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 16; i++) {
            double red = ((rgb >> 16 & 255) + (OLD[i] >> 16 & 255)) / 2D;
            double r = (rgb >> 16 & 255) - (OLD[i] >> 16 & 255);
            double g = (rgb >> 8 & 255) - (OLD[i] >> 8 & 255);
            double b = (rgb & 255) - (OLD[i] & 255);
            double d = (2 + red / 256) * r * r + 4 * g * g + (2 + (255 - red) / 256) * b * b;
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return Character.forDigit(best, 16);
    }

    /** Every hex colour as an old one; codes that change nothing are left out. */
    static String of(String legacy) {
        StringBuilder out = new StringBuilder();
        StringBuilder codes = new StringBuilder();
        String written = "";
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if (c != S || i + 1 >= legacy.length()) {
                if (codes.length() > 0) {
                    String now = codes.toString();
                    char first = now.charAt(1);
                    boolean whole = first == 'r' || Character.digit(first, 16) >= 0;
                    if (!whole || !now.equals(written)) {
                        out.append(now);
                    }
                    written = whole ? now : written + now;
                    codes.setLength(0);
                }
                out.append(c);
                continue;
            }
            char code = Character.toLowerCase(legacy.charAt(++i));
            if (code == 'x' && i + 12 < legacy.length()) {
                StringBuilder hex = new StringBuilder();
                for (int k = i + 2; k <= i + 12; k += 2) {
                    hex.append(legacy.charAt(k));
                }
                code = near(Integer.parseInt(hex.toString(), 16));
                i += 12;
            }
            if (code == 'r' || Character.digit(code, 16) >= 0) {
                codes.setLength(0); // it takes back everything before it
            }
            codes.append(S).append(code);
        }
        return out.toString();
    }
}
