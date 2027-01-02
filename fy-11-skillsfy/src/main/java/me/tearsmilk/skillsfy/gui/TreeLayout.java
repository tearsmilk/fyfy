package me.tearsmilk.skillsfy.gui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the perks of a skill stand in the menu, worked out from their requirements alone.
 * Columns 0, 2, 4, 6, 8 are steps of the tree, the columns between hold the lines, five rows a page.
 * What does not fit goes on on another page, where the perk it grows from is shown once more (a copy).
 */
final class TreeLayout {

    static final int ROWS = 5;
    static final int STEPS = 5;

    /** A perk at a slot. */
    static final class Spot {
        final String perk;
        /** Shown a second time, only as the beginning of a branch. */
        final boolean copy;

        Spot(String perk, boolean copy) {
            this.perk = perk;
            this.copy = copy;
        }
    }

    static final class Page {
        final Map<Integer, Spot> perks = new LinkedHashMap<>();
        /** Slot of a line -> the perks it leads to. */
        final Map<Integer, List<String>> lines = new LinkedHashMap<>();
    }

    private static final class Node {
        final String perk;
        final boolean copy;
        final List<Node> children = new ArrayList<>();
        int row;

        Node(String perk, boolean copy) {
            this.perk = perk;
            this.copy = copy;
        }

        int rows() {
            int n = 0;
            for (Node child : children) {
                n += child.rows();
            }
            return Math.max(1, n);
        }
    }

    private final Map<String, List<String>> children = new LinkedHashMap<>();
    private final Set<String> grown = new HashSet<>();
    private final Map<String, Integer> width = new HashMap<>();
    private final List<Node> pieces = new ArrayList<>();
    private final List<Page> pages = new ArrayList<>();

    private TreeLayout() {
    }

    /** @param requires perk -> perks it needs, in the order of the file; unknown ones and circles are ignored. At least one page. */
    static List<Page> of(Map<String, ? extends Collection<String>> requires) {
        TreeLayout t = new TreeLayout();
        t.link(requires);
        List<String> single = new ArrayList<>();
        for (String perk : requires.keySet()) {
            if (t.grown.contains(perk)) {
                continue;
            }
            if (t.children.get(perk).isEmpty()) {
                single.add(perk);
            } else {
                t.grow(perk);
            }
        }
        t.draw(single);
        return t.pages;
    }

    /** Page of the perk itself, not of a copy, or 0. */
    static int pageOf(List<Page> pages, String perk) {
        for (int i = 0; i < pages.size(); i++) {
            for (Spot spot : pages.get(i).perks.values()) {
                if (!spot.copy && spot.perk.equals(perk)) {
                    return i;
                }
            }
        }
        return 0;
    }

    /** Every perk hangs on the deepest of the perks it needs. */
    private void link(Map<String, ? extends Collection<String>> requires) {
        Map<String, Integer> depth = new HashMap<>();
        for (String perk : requires.keySet()) {
            children.put(perk, new ArrayList<>());
        }
        for (String perk : requires.keySet()) {
            depth(perk, requires, depth, new HashSet<>());
        }
        for (Map.Entry<String, ? extends Collection<String>> e : requires.entrySet()) {
            String best = null;
            for (String need : e.getValue()) {
                // only a perk of a smaller depth, so there can be no circle
                if (depth.containsKey(need) && depth.get(need) < depth.get(e.getKey()) && (best == null || depth.get(need) > depth.get(best))) {
                    best = need;
                }
            }
            if (best != null) {
                grown.add(e.getKey());
                children.get(best).add(e.getKey());
            }
        }
    }

    private static int depth(String perk, Map<String, ? extends Collection<String>> requires, Map<String, Integer> known, Set<String> way) {
        Integer had = known.get(perk);
        if (had != null) {
            return had;
        }
        way.add(perk);
        int d = 0;
        for (String need : requires.get(perk)) {
            if (requires.containsKey(need) && !way.contains(need)) {
                d = Math.max(d, depth(need, requires, known, way) + 1);
            }
        }
        way.remove(perk);
        known.put(perk, d);
        return d;
    }

    private int width(String perk) {
        Integer had = width.get(perk);
        if (had == null) {
            int n = 0;
            for (String child : children.get(perk)) {
                n += width(child);
            }
            width.put(perk, had = Math.max(1, n));
        }
        return had;
    }

    /** Cuts the tree of a root into pieces of at most five rows and five steps. */
    private void grow(String root) {
        List<Object[]> todo = new ArrayList<>(); // {perk, its children still to show, copy}
        todo.add(new Object[]{root, children.get(root), false});
        while (!todo.isEmpty()) {
            Object[] next = todo.remove(0);
            @SuppressWarnings("unchecked")
            List<String> kids = (List<String>) next[1];
            List<Object[]> later = new ArrayList<>();
            pieces.add(piece((String) next[0], kids, (Boolean) next[2], STEPS, ROWS, later));
            todo.addAll(0, later);
        }
    }

    private Node piece(String perk, List<String> kids, boolean copy, int steps, int rows, List<Object[]> later) {
        Node node = new Node(perk, copy);
        if (kids.isEmpty()) {
            return node;
        }
        if (steps == 1) {
            later.add(new Object[]{perk, kids, true});
            return node;
        }
        int left = rows;
        int i = 0;
        for (; i < kids.size() && left > 0; i++) {
            String kid = kids.get(i);
            if (width(kid) > left && i > 0) {
                break; // starts better on a page of its own
            }
            Node child = piece(kid, children.get(kid), false, steps - 1, left, later);
            node.children.add(child);
            left -= child.rows();
        }
        if (i < kids.size()) {
            later.add(new Object[]{perk, kids.subList(i, kids.size()), true});
        }
        return node;
    }

    private void draw(List<String> single) {
        List<Integer> used = new ArrayList<>();
        for (Node piece : pieces) {
            int rows = piece.rows();
            int at = used.size() - 1; // only the last page: branches stay in their order
            if (at < 0 || used.get(at) + rows > ROWS) {
                used.add(0);
                pages.add(new Page());
                at++;
            }
            rows(piece, used.get(at));
            put(pages.get(at), piece, 0);
            used.set(at, used.get(at) + rows);
        }
        int n = 0;
        int page = 0;
        while (n < single.size()) { // perks without any ties, five in a row, first into rows that are left
            if (page == pages.size()) {
                pages.add(new Page());
                used.add(0);
            }
            for (int row = used.get(page); row < ROWS && n < single.size(); row++) {
                int here = Math.min(STEPS, single.size() - n);
                for (int i = 0; i < here; i++) {
                    pages.get(page).perks.put(row * 9 + i * 2, new Spot(single.get(n++), false));
                }
            }
            page++;
        }
        if (pages.isEmpty()) {
            pages.add(new Page());
        }
    }

    /** A perk stands in the middle of the rows of its children, so lines of two perks never meet. */
    private static void rows(Node node, int from) {
        int at = from;
        for (Node child : node.children) {
            rows(child, at);
            at += child.rows();
        }
        node.row = node.children.isEmpty() ? from
                : node.children.get((node.children.size() - 1) / 2).row;
    }

    private static void put(Page page, Node node, int step) {
        page.perks.put(node.row * 9 + step * 2, new Spot(node.perk, node.copy));
        for (Node child : node.children) {
            int from = Math.min(node.row, child.row);
            int to = Math.max(node.row, child.row);
            for (int row = from; row <= to; row++) {
                page.lines.computeIfAbsent(row * 9 + step * 2 + 1, k -> new ArrayList<>()).add(child.perk);
            }
            put(page, child, step + 1);
        }
    }
}
