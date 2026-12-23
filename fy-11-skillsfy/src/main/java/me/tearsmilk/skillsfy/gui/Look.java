package me.tearsmilk.skillsfy.gui;

import java.util.Locale;

/** Numbers and bars as the menus show them. */
final class Look {

    private Look() {
    }

    /** Filled parts of a bar. Full only when it is really full, and a beginning is always seen. */
    static int filled(double have, double need, int parts) {
        if (!(have > 0) || parts <= 0) {
            return 0;
        }
        if (!(need > 0) || have >= need) {
            return parts;
        }
        return Math.max(1, Math.min(parts - 1, (int) (have / need * parts)));
    }

    static String bar(double have, double need, int parts, String full, String empty) {
        StringBuilder out = new StringBuilder();
        int n = filled(have, need, parts);
        for (int i = 0; i < parts; i++) {
            out.append(i < n ? full : empty);
        }
        return out.toString();
    }

    /** 0..100, never 100 before the end. */
    static int percent(double have, double need) {
        if (!(need > 0) || have >= need) {
            return 100;
        }
        return have > 0 ? (int) (have / need * 100) : 0;
    }

    /** 950, 1 012, 12.4k, 3.1M: always rounded down, so that nobody has more on the paper than in fact. */
    static String number(double n) {
        if (Double.isNaN(n)) {
            return "0";
        }
        double a = Math.abs(n);
        String sign = n < 0 ? "-" : "";
        if (a < 1000) {
            return sign + cut(a);
        }
        if (a < 10000) {
            return sign + String.format(Locale.ROOT, "%,d", (long) a).replace(',', ' ');
        }
        String[] units = {"k", "M", "B", "T"};
        int i = -1;
        while (a >= 1000 && i < units.length - 1) {
            a /= 1000;
            i++;
        }
        return sign + cut(a) + units[i];
    }

    private static String cut(double a) {
        double down = Math.floor(a * 10 + 1e-6) / 10;
        return down == Math.rint(down) ? String.format(Locale.ROOT, "%.0f", down) : String.format(Locale.ROOT, "%.1f", down);
    }

    /** Breaks a long line of a list after a comma. Colour codes do not count. */
    static String wrap(String line, int max) {
        StringBuilder out = new StringBuilder();
        int seen = 0;
        for (String part : line.split("(?<=, )")) {
            int length = part.replaceAll("&(#[0-9a-fA-F]{6}|[0-9a-fk-orA-FK-OR])", "").length();
            if (seen > 0 && seen + length > max) {
                out.append("\n&7  ");
                seen = 2;
            }
            out.append(part);
            seen += length;
        }
        return out.toString();
    }

    /** How many pages are needed, at least one. */
    static int pages(int count, int perPage) {
        return Math.max(1, (count + perPage - 1) / perPage);
    }

    static int page(int wanted, int count, int perPage) {
        return Math.max(0, Math.min(wanted, pages(count, perPage) - 1));
    }

    /** Slots inside of the frame for a few icons, over the lines evenly and centred. At most seven a line. */
    static int[] spread(int count, int lines) {
        String[] columns = {"", "4", "35", "246", "1357", "23456", "123567", "1234567"};
        int[] out = new int[Math.min(count, lines * 7)];
        int n = 0;
        for (int line = 0; line < lines; line++) {
            int here = out.length / lines + (line < out.length % lines ? 1 : 0);
            for (char column : columns[here].toCharArray()) {
                out[n++] = (1 + line) * 9 + column - '0';
            }
        }
        return out;
    }
}
