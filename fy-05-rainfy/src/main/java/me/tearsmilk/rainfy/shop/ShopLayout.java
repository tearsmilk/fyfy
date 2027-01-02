package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.util.Conf;

import java.util.ArrayList;
import java.util.List;

/** Which slots of the shop hold what. By itself it is as high as the number of rains needs, with centred lines. */
final class ShopLayout {

    /** Columns for 0 to 7 icons in a line. */
    private static final String[] COLUMNS = {"", "4", "35", "246", "1357", "23456", "123567", "1234567"};

    final int size;
    final int perPage;
    private final int lines;
    /** Slots named in shop.yml, empty = centred lines. */
    private final List<Integer> fixed = new ArrayList<>();

    private ShopLayout(int rows, int lines, List<Integer> fixed) {
        this.size = rows * 9;
        this.lines = lines;
        for (int slot : fixed) {
            if (slot >= 0 && slot < size && !this.fixed.contains(slot)) {
                this.fixed.add(slot);
            }
        }
        this.perPage = this.fixed.isEmpty() ? lines * 7 : this.fixed.size();
    }

    static ShopLayout of(Conf look, int rains) {
        List<Integer> fixed = new ArrayList<>();
        for (String s : look.strings("rain-slots")) {
            if (s.matches("\\d{1,2}")) {
                fixed.add(Integer.parseInt(s));
            }
        }
        int needed = Math.max(1, Math.min(4, (rains + 6) / 7));
        String text = look.str("rows", "auto");
        int rows = text.matches("[1-6]") ? Integer.parseInt(text) : !fixed.isEmpty() || needed == 4 ? 6 : 5;
        if (fixed.isEmpty()) {
            rows = Math.max(3, rows);
        }
        return new ShopLayout(rows, Math.min(needed, rows - 2), fixed);
    }

    int pages(int rains) {
        return Math.max(1, (rains + perPage - 1) / perPage);
    }

    /** Slots for so many rains on one page. */
    int[] slots(int count) {
        int[] out = new int[Math.max(0, count)];
        int n = 0;
        if (!fixed.isEmpty()) {
            for (; n < out.length; n++) {
                out[n] = fixed.get(n);
            }
            return out;
        }
        int used = Math.max(1, Math.min(lines, (out.length + 6) / 7));
        int inner = size / 9 - 2;
        for (int line = 0; line < used; line++) {
            int here = out.length / used + (line < out.length % used ? 1 : 0);
            int row = used == 2 && inner == 3 ? 1 + line * 2 : 1 + (inner - used) / 2 + line;
            for (char column : COLUMNS[here].toCharArray()) {
                out[n++] = row * 9 + column - '0';
            }
        }
        return out;
    }

    /** @param text a slot number, or "last+3" for the fourth slot of the lowest line. @return -1 when there is no such slot */
    int slot(String text) {
        String t = text.replace(" ", "");
        int slot = t.matches("last\\+[0-8]") ? size - 9 + t.charAt(5) - '0' : t.matches("\\d{1,2}") ? Integer.parseInt(t) : -1;
        return slot < size ? slot : -1;
    }

    /** The border, or with named slots everything around them. */
    boolean frame(int slot) {
        int column = slot % 9;
        return fixed.isEmpty() ? slot < 9 || slot >= size - 9 || column == 0 || column == 8 : !fixed.contains(slot);
    }

    boolean corner(int slot) {
        return slot == 0 || slot == 8 || slot == size - 9 || slot == size - 1;
    }
}
