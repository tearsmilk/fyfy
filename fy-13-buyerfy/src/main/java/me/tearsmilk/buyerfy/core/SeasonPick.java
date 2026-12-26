package me.tearsmilk.buyerfy.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Which goods a week has. Nothing but the number of the week, the pool and the rules decides, so every server
 * and every restart comes to the same answer, also "not twice in a row" without knowing what was there before.
 */
public final class SeasonPick {

    /** Weeks that are worked out one after another. The first one of them does not look back. */
    private static final int CHAIN = 8;

    private final List<Goods> pool;
    private final Rules rules;

    public SeasonPick(Collection<Goods> pool, Rules rules) {
        this.pool = new ArrayList<>(pool);
        this.pool.sort(Comparator.comparing(g -> g.key)); // the order of the file does not matter
        this.rules = rules;
    }

    public List<Goods> week(long week) {
        if (!rules.noRepeat) {
            return pick(week, 0, Collections.emptySet());
        }
        long first = Math.floorDiv(week, (long) CHAIN) * CHAIN;
        List<Goods> out = pick(first, 0, Collections.emptySet());
        for (long w = first + 1; w <= week; w++) {
            Set<String> not = keys(out);
            if (w == first + CHAIN - 1) { // the next one will not look back, so this one looks ahead
                not.addAll(keys(pick(w + 1, 0, Collections.emptySet())));
            }
            out = pick(w, 0, not);
        }
        return out;
    }

    /** A change by command: another choice for the same week. */
    public List<Goods> again(long week, int roll, Set<String> now) {
        return pick(week, roll, rules.noRepeat ? now : Collections.emptySet());
    }

    private static Set<String> keys(List<Goods> list) {
        Set<String> out = new HashSet<>();
        list.forEach(g -> out.add(g.key));
        return out;
    }

    private long seed(long week, int roll) {
        long h = 0xcbf29ce484222325L;
        for (char c : (rules.seed + "/" + week + "/" + roll).toCharArray()) {
            h = (h ^ c) * 0x100000001b3L;
        }
        return h ^ h >>> 29;
    }

    private List<Goods> pick(long week, int roll, Set<String> not) {
        Random random = new Random(seed(week, roll));
        Map<Goods, Double> order = new HashMap<>();
        for (Goods g : pool) {
            double r = random.nextDouble(); // drawn for every one, so that the weight of one does not move the others
            order.put(g, g.weight <= 0 ? -1D : Math.pow(r, 1D / g.weight));
        }
        List<Goods> drawn = new ArrayList<>(pool);
        drawn.sort(Comparator.comparing((Goods g) -> -order.get(g)).thenComparing(g -> g.key));
        List<Goods> out = new ArrayList<>();
        Map<String, Integer> had = new HashMap<>();
        for (Goods g : drawn) {
            if (g.always) {
                take(g, out, had);
            }
        }
        drawn.removeIf(g -> g.always || g.weight <= 0);
        for (Map.Entry<String, Integer> want : rules.groups.entrySet()) {
            for (Goods g : drawn) {
                if (out.size() < rules.seasonCount && g.category.equalsIgnoreCase(want.getKey()) && had.getOrDefault(g.category, 0) < want.getValue()
                        && !not.contains(g.key) && !out.contains(g)) {
                    take(g, out, had);
                }
            }
        }
        // first with all wishes, then without the mix, and only then what was there last week
        for (int pass = 0; pass < 3; pass++) {
            for (Goods g : drawn) {
                if (out.size() < rules.seasonCount && !out.contains(g) && (pass == 2 || !not.contains(g.key))
                        && (pass > 0 || rules.perGroup <= 0 || had.getOrDefault(g.category, 0) < rules.perGroup)) {
                    take(g, out, had);
                }
            }
        }
        return out;
    }

    private static void take(Goods g, List<Goods> out, Map<String, Integer> had) {
        out.add(g);
        had.merge(g.category, 1, Integer::sum);
    }
}
