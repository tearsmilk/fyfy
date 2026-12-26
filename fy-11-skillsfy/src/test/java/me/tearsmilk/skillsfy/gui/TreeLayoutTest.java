package me.tearsmilk.skillsfy.gui;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TreeLayoutTest {

    /** "a", "b<a", "c<a,b" */
    private static Map<String, Collection<String>> tree(String... perks) {
        Map<String, Collection<String>> out = new LinkedHashMap<>();
        for (String p : perks) {
            String[] x = p.split("<");
            out.put(x[0], x.length == 1 ? Collections.<String>emptyList() : Arrays.asList(x[1].split(",")));
        }
        return out;
    }

    /** The page as text: perks by name, copies in brackets, lines as +. */
    private static String picture(TreeLayout.Page page) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 45; i++) {
            TreeLayout.Spot spot = page.perks.get(i);
            out.append(spot != null ? spot.copy ? spot.perk.toUpperCase() : spot.perk : page.lines.containsKey(i) ? "+" : ".");
            if (i % 9 == 8) {
                out.append('/');
            }
        }
        return out.toString().replaceAll("(\\.{9}/)+$", "");
    }

    private static void check(Map<String, Collection<String>> tree, List<TreeLayout.Page> pages) {
        Map<String, Integer> shown = new HashMap<>();
        assertFalse(pages.isEmpty());
        for (TreeLayout.Page page : pages) {
            Map<String, Integer> here = new HashMap<>();
            for (Map.Entry<Integer, TreeLayout.Spot> e : page.perks.entrySet()) {
                assertTrue("in the area", e.getKey() >= 0 && e.getKey() < 45);
                assertEquals("perks stand in even columns", 0, e.getKey() % 9 % 2);
                assertFalse("a line over a perk", page.lines.containsKey(e.getKey()));
                if (!e.getValue().copy) {
                    shown.merge(e.getValue().perk, 1, Integer::sum);
                    here.put(e.getValue().perk, e.getKey()); // a line never leads to a copy
                }
            }
            for (Map.Entry<Integer, List<String>> line : page.lines.entrySet()) {
                assertEquals(1, line.getKey() % 9 % 2);
                Set<Integer> from = new HashSet<>();
                for (String child : line.getValue()) { // all of a line comes from one perk, which its children need
                    int column = here.get(child) % 9;
                    assertEquals(line.getKey() % 9 + 1, column);
                    boolean found = false;
                    for (Map.Entry<Integer, TreeLayout.Spot> e : page.perks.entrySet()) {
                        if (e.getKey() % 9 == column - 2 && tree.get(child).contains(e.getValue().perk) && connected(page, e.getKey(), here.get(child), child)) {
                            from.add(e.getKey());
                            found = true;
                        }
                    }
                    assertTrue("a line from nowhere to " + child, found);
                }
                assertEquals("lines of two perks meet", 1, from.size());
            }
        }
        assertEquals("every perk", tree.keySet(), shown.keySet());
        for (Map.Entry<String, Integer> e : shown.entrySet()) {
            assertEquals("once: " + e.getKey(), 1, (int) e.getValue());
        }
    }

    private static boolean connected(TreeLayout.Page page, int from, int to, String child) {
        int a = Math.min(from / 9, to / 9);
        int b = Math.max(from / 9, to / 9);
        for (int row = a; row <= b; row++) {
            List<String> line = page.lines.get(row * 9 + from % 9 + 1);
            if (line == null || !line.contains(child)) {
                return false;
            }
        }
        return true;
    }

    private static List<TreeLayout.Page> of(Map<String, Collection<String>> tree) {
        List<TreeLayout.Page> pages = TreeLayout.of(tree);
        check(tree, pages);
        return pages;
    }

    @Test
    public void branches() {
        List<TreeLayout.Page> p = of(tree("a", "b<a", "c<a", "d<b", "e<c", "f<c"));
        assertEquals(1, p.size());
        assertEquals("a+b+d..../.+c+e..../...+f..../", picture(p.get(0)));
    }

    @Test
    public void singlesShareRows() {
        List<TreeLayout.Page> p = of(tree("a", "b", "c", "d", "e", "f", "g"));
        assertEquals("a.b.c.d.e/f.g....../", picture(p.get(0)));
    }

    @Test
    public void nothing() {
        assertEquals(1, of(tree()).size());
    }

    @Test
    public void longChainGoesOnWithACopy() {
        List<TreeLayout.Page> p = of(tree("a", "b<a", "c<b", "d<c", "e<d", "f<e", "g<f"));
        assertEquals("a+b+c+d+e/E+f+g..../", picture(p.get(0)));
    }

    @Test
    public void wideBranchGoesOnWithACopy() {
        List<TreeLayout.Page> p = of(tree("a", "b<a", "c<a", "d<a", "e<a", "f<a", "g<a", "h<a"));
        assertEquals(2, p.size());
        assertEquals("A+g....../.+h....../", picture(p.get(1)));
        assertEquals(1, TreeLayout.pageOf(p, "h"));
        assertEquals(0, TreeLayout.pageOf(p, "a"));
    }

    @Test
    public void circlesAndUnknown() {
        of(tree("a<b", "b<a", "c<nobody", "d<d", "e<c"));
        of(tree("a<c", "b<a", "c<b", "x<b", "y<x,a"));
    }

    @Test
    public void severalNeedsHangOnTheDeepest() {
        List<TreeLayout.Page> p = of(tree("a", "b<a", "c<a,b"));
        assertEquals("a+b+c..../", picture(p.get(0)));
    }

    @Test
    public void random() {
        Random r = new Random(11);
        for (int round = 0; round < 20000; round++) {
            Map<String, Collection<String>> tree = new LinkedHashMap<>();
            int n = r.nextInt(40);
            for (int i = 0; i < n; i++) {
                List<String> needs = new ArrayList<>();
                for (int k = r.nextInt(3); k > 0; k--) {
                    needs.add("p" + r.nextInt(round % 4 == 0 ? n + 2 : i + 1)); // every fourth with circles and unknown ones
                }
                tree.put("p" + i, needs);
            }
            of(tree);
        }
    }
}
