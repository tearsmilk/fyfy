package me.tearsmilk.skillsfy.logic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A list of names: {@code STONE}, {@code "*_ORE"}, {@code "#ores"} (a list of the section groups), {@code "!GRASS_BLOCK"} (not this one). */
public final class Match {

    public static final Match ANY = new Match(Collections.emptyList(), Collections.emptyList());

    private final List<String> yes;
    private final List<String> no;
    private final Map<String, Boolean> known = new ConcurrentHashMap<>();

    private Match(List<String> yes, List<String> no) {
        this.yes = yes;
        this.no = no;
    }

    /**
     * @param value one line or a list; null = everything fits
     * @throws IllegalArgumentException when a group does not exist
     */
    public static Match parse(Object value, Map<String, List<String>> groups) {
        if (value == null) {
            return ANY;
        }
        Set<String> yes = new LinkedHashSet<>();
        Set<String> no = new LinkedHashSet<>();
        read(value instanceof Collection ? (Collection<?>) value : Collections.singletonList(value), groups, yes, no, 0);
        return yes.isEmpty() && no.isEmpty() ? ANY : new Match(new ArrayList<>(yes), new ArrayList<>(no));
    }

    private static void read(Collection<?> lines, Map<String, List<String>> groups, Set<String> yes, Set<String> no, int depth) {
        for (Object o : lines) {
            for (String part : String.valueOf(o).split(",")) {
                String s = part.trim().toUpperCase(Locale.ROOT);
                boolean not = s.startsWith("!");
                s = not ? s.substring(1) : s;
                if (s.isEmpty()) {
                    continue;
                }
                if (s.startsWith("#")) {
                    List<String> group = groups.get(s.substring(1).toLowerCase(Locale.ROOT));
                    if (group == null || depth > 5) {
                        throw new IllegalArgumentException("there is no group \"" + s.toLowerCase(Locale.ROOT) + "\"");
                    }
                    read(group, groups, not ? no : yes, not ? yes : no, depth + 1);
                } else {
                    (not ? no : yes).add(s);
                }
            }
        }
    }

    public boolean any() {
        return yes.isEmpty() && no.isEmpty();
    }

    /** @param name in capitals, as the server calls it */
    public boolean test(String name) {
        return any() || known.computeIfAbsent(name, n -> (yes.isEmpty() || fits(yes, n)) && !fits(no, n));
    }

    private static boolean fits(List<String> patterns, String name) {
        for (String p : patterns) {
            if (one(p, name)) {
                return true;
            }
        }
        return false;
    }

    static boolean one(String p, String name) {
        boolean front = p.startsWith("*");
        boolean back = p.endsWith("*");
        if (p.length() == 1 && front) {
            return true;
        }
        String word = p.substring(front ? 1 : 0, p.length() - (back ? 1 : 0));
        return front && back ? name.contains(word) : front ? name.endsWith(word) : back ? name.startsWith(word) : name.equals(word);
    }

    /** The patterns as written, for error messages about names that do not exist. */
    public List<String> lines() {
        List<String> out = new ArrayList<>(yes);
        out.addAll(no);
        return out;
    }
}
