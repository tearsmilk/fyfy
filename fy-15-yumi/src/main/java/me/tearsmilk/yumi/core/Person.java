package me.tearsmilk.yumi.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** What a player was given. Ends are milliseconds since 1970, 0 = never. Never changes: every "with" makes a new one. */
public final class Person {

    public static final class Own {
        public final boolean value;
        public final long end;

        public Own(boolean value, long end) {
            this.value = value;
            this.end = end;
        }
    }

    public static final Person NOBODY = new Person("", Collections.emptyMap(), Collections.emptyMap());

    public final String name;
    public final Map<String, Long> groups;
    public final Map<String, Own> nodes;

    public Person(String name, Map<String, Long> groups, Map<String, Own> nodes) {
        this.name = name == null ? "" : name;
        this.groups = Collections.unmodifiableMap(new TreeMap<>(groups));
        this.nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
    }

    public Person named(String next) {
        return next == null || next.isEmpty() || next.equals(name) ? this : new Person(next, groups, nodes);
    }

    public Person with(String group, long end) {
        Map<String, Long> next = new TreeMap<>(groups);
        next.put(group, end);
        return new Person(name, next, nodes);
    }

    public Person without(String group) {
        Map<String, Long> next = new TreeMap<>(groups);
        next.remove(group);
        return new Person(name, next, nodes);
    }

    public Person only(String group, long end) {
        return new Person(name, group.equals(Group.DEFAULT) ? Collections.emptyMap() : Collections.singletonMap(group, end), nodes);
    }

    public Person with(String node, boolean value, long end) {
        Map<String, Own> next = new LinkedHashMap<>(nodes);
        next.remove(node);
        next.put(node, new Own(value, end));
        return new Person(name, groups, next);
    }

    public Person withoutNode(String node) {
        Map<String, Own> next = new LinkedHashMap<>(nodes);
        next.remove(node);
        return new Person(name, groups, next);
    }

    /** Both are the same player: of everything that he has twice the longer one. */
    public Person and(Person other) {
        Map<String, Long> g = new TreeMap<>(groups);
        other.groups.forEach((id, end) -> g.merge(id, end, (a, b) -> a == 0 || b == 0 ? 0 : Math.max(a, b)));
        Map<String, Own> n = new LinkedHashMap<>(other.nodes);
        n.putAll(nodes);
        return new Person(name.isEmpty() ? other.name : name, g, n);
    }

    public boolean empty() {
        return groups.isEmpty() && nodes.isEmpty();
    }

    private static boolean over(long end, long now) {
        return end != 0 && end <= now;
    }

    /** Without what has ended; the same object when nothing has. */
    public Person at(long now) {
        if (groups.values().stream().noneMatch(e -> over(e, now)) && nodes.values().stream().noneMatch(o -> over(o.end, now))) {
            return this;
        }
        Map<String, Long> g = new TreeMap<>(groups);
        g.values().removeIf(e -> over(e, now));
        Map<String, Own> n = new LinkedHashMap<>(nodes);
        n.values().removeIf(o -> over(o.end, now));
        return new Person(name, g, n);
    }

    /** When the next thing of his ends, Long.MAX_VALUE = never. */
    public long next() {
        long out = Long.MAX_VALUE;
        for (long e : groups.values()) {
            out = e == 0 ? out : Math.min(out, e);
        }
        for (Own o : nodes.values()) {
            out = o.end == 0 ? out : Math.min(out, o.end);
        }
        return out;
    }

    // ---------------------------------------------------------------- the journal

    String groupsText() {
        StringBuilder b = new StringBuilder();
        groups.forEach((id, end) -> b.append(b.length() == 0 ? "" : ";").append(id).append('@').append(end));
        return b.toString();
    }

    String nodesText() {
        StringBuilder b = new StringBuilder();
        nodes.forEach((n, o) -> b.append(b.length() == 0 ? "" : ";").append(n).append('=').append(o.value ? 1 : 0).append('@').append(o.end));
        return b.toString();
    }

    /** @throws RuntimeException when it is damaged */
    static Person read(String name, String groups, String nodes) {
        Map<String, Long> g = new TreeMap<>();
        for (String one : groups.isEmpty() ? new String[0] : groups.split(";")) {
            int at = one.lastIndexOf('@');
            g.put(one.substring(0, at), end(one.substring(at + 1)));
        }
        Map<String, Own> n = new LinkedHashMap<>();
        for (String one : nodes.isEmpty() ? new String[0] : nodes.split(";")) {
            int at = one.lastIndexOf('@');
            int is = one.lastIndexOf('=', at);
            String value = one.substring(is + 1, at);
            if (!value.equals("1") && !value.equals("0")) {
                throw new IllegalArgumentException(one);
            }
            n.put(one.substring(0, is), new Own(value.equals("1"), end(one.substring(at + 1))));
        }
        return new Person(name, g, n);
    }

    private static long end(String text) {
        long end = Long.parseLong(text);
        if (end < 0) {
            throw new IllegalArgumentException(text);
        }
        return end;
    }
}
