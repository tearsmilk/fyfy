package me.tearsmilk.yumi.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** All groups, the highest first. "default" is always there. Never changes. */
public final class Groups {

    private final Map<String, Group> all = new LinkedHashMap<>();
    private final Map<String, List<Group>> lines = new LinkedHashMap<>();

    public Groups(Collection<Group> groups) {
        List<Group> list = new ArrayList<>(groups);
        if (list.stream().noneMatch(g -> g.id.equals(Group.DEFAULT))) {
            list.add(new Group(Group.DEFAULT, 0, "", "", "", false, Collections.emptyList(), Nodes.NONE));
        }
        list.sort((a, b) -> before(a, b));
        list.forEach(g -> all.put(g.id, g));
        list.forEach(g -> lines.put(g.id, line(g)));
    }

    /** By weight, "default" always last, equal ones by name. */
    private static int before(Group a, Group b) {
        boolean da = a.id.equals(Group.DEFAULT);
        boolean db = b.id.equals(Group.DEFAULT);
        return da != db ? da ? 1 : -1 : a.weight != b.weight ? Integer.compare(b.weight, a.weight) : a.id.compareTo(b.id);
    }

    private List<Group> line(Group g) {
        Set<Group> found = new LinkedHashSet<>();
        collect(g, found);
        found.add(all.get(Group.DEFAULT));
        List<Group> out = new ArrayList<>(found);
        out.remove(g);
        out.sort(Groups::before);
        out.add(0, g); // it comes before all it has from others, also from a heavier parent
        return Collections.unmodifiableList(out);
    }

    private void collect(Group g, Set<Group> found) {
        if (!found.add(g)) {
            return; // two that name each other
        }
        if (g.inherit) {
            all.values().stream().filter(o -> o.weight < g.weight).forEach(o -> collect(o, found));
        }
        for (String p : g.parents) {
            if (all.containsKey(p)) {
                collect(all.get(p), found);
            }
        }
    }

    public Group get(String id) {
        return all.get(id);
    }

    public Collection<Group> all() {
        return Collections.unmodifiableCollection(all.values());
    }

    /** The group and everything it has from others, in the order in which they decide. */
    public List<Group> line(String id) {
        return lines.getOrDefault(id, Collections.emptyList());
    }

    /** For a player: "default" is not one he is given. */
    static int compare(Groups all, String a, String b) {
        return before(all.get(a), all.get(b));
    }
}
