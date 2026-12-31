package me.tearsmilk.startyfy.custom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Slots of an item: 5, "10-16", "1,3,5", or a list of these. No Bukkit. */
final class Slots {

    private Slots() {}

    /** @param size slots of the window; slots outside it go to bad */
    static List<Integer> parse(Object raw, int size, Consumer<String> bad) {
        Set<Integer> out = new LinkedHashSet<>();
        add(raw, size, bad, out);
        return new ArrayList<>(out);
    }

    private static void add(Object raw, int size, Consumer<String> bad, Set<Integer> out) {
        if (raw == null) {
            return;
        }
        if (raw instanceof Collection) {
            for (Object o : (Collection<?>) raw) {
                add(o, size, bad, out);
            }
            return;
        }
        for (String part : String.valueOf(raw).split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            try {
                int dash = p.indexOf('-', 1);
                int from = Integer.parseInt((dash < 0 ? p : p.substring(0, dash)).trim());
                int to = dash < 0 ? from : Integer.parseInt(p.substring(dash + 1).trim());
                if (from > to) {
                    int t = from;
                    from = to;
                    to = t;
                }
                if (from < 0 || to >= size) {
                    bad.accept("slot " + p + " is outside the window (0-" + (size - 1) + ")");
                    from = Math.max(0, from);
                    to = Math.min(size - 1, to);
                }
                for (int i = from; i <= to; i++) {
                    out.add(i);
                }
            } catch (NumberFormatException e) {
                bad.accept("not a slot: " + p);
            }
        }
    }

    /** The outer ring of a chest window. */
    static boolean border(int slot, int size) {
        int rows = size / 9;
        int column = slot % 9;
        return size % 9 == 0 && rows >= 3 && (slot < 9 || slot >= size - 9 || column == 0 || column == 8);
    }
}
