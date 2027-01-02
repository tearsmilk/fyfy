package me.tearsmilk.yumi.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Everything one player may, worked out. Asked level by level, the first one that says something about a node decides:
 * his own permissions, his groups from the highest to the lowest with what each has from others, "default". Never changes.
 */
public final class Rights {

    /** The group people see. */
    public final Group primary;
    /** From then on it is not true any more. */
    public final long until;
    private final List<Nodes> levels = new ArrayList<>();

    private Rights(Group primary, long until, Nodes own) {
        this.primary = primary;
        this.until = until;
        levels.add(own);
    }

    /** @param children see {@link Nodes#with}; the nodes of the groups have theirs already */
    public static Rights of(Person who, Groups groups, long now, Function<String, Map<String, Boolean>> children) {
        Person p = who.at(now);
        Map<String, Boolean> own = new LinkedHashMap<>();
        p.nodes.forEach((n, o) -> own.put(n, o.value));
        List<String> his = new ArrayList<>();
        p.groups.keySet().stream().filter(id -> groups.get(id) != null).forEach(his::add); // one that was deleted may come back
        his.sort((a, b) -> Groups.compare(groups, a, b));
        his.add(Group.DEFAULT);
        Rights out = new Rights(groups.get(his.get(0)), p.next(), Nodes.of(own).with(children));
        Set<Group> seen = new LinkedHashSet<>();
        his.forEach(id -> seen.addAll(groups.line(id)));
        seen.forEach(g -> out.levels.add(g.nodes));
        return out;
    }

    /** Null = nobody says anything about it. */
    public Boolean check(String node) {
        for (Nodes level : levels) {
            Boolean says = level.check(node);
            if (says != null) {
                return says;
            }
        }
        return null;
    }

    /** What stands somewhere by its name, with the value that counts. */
    public Map<String, Boolean> named() {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (Nodes level : levels) {
            level.all().forEach((n, v) -> out.computeIfAbsent(n, this::check));
        }
        return out;
    }

    /** What is forbidden to him by its name below "plugin.*". */
    public Set<String> deniedBelow(String star) {
        String head = star.substring(0, star.length() - 1);
        Set<String> out = new LinkedHashSet<>();
        for (Nodes level : levels) {
            for (Map.Entry<String, Boolean> e : level.all().entrySet()) {
                if (!e.getValue() && e.getKey().startsWith(head) && !Boolean.TRUE.equals(check(e.getKey()))) {
                    out.add(e.getKey());
                }
            }
        }
        return out;
    }
}
