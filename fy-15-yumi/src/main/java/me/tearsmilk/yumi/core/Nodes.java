package me.tearsmilk.yumi.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Permissions of one group or of one player: true, false, and with a star at the end. The most exact one decides. Never changes. */
public final class Nodes {

    public static final Nodes NONE = new Nodes(Collections.emptyMap());

    /** What was written, in its order. */
    public final Map<String, Boolean> own;
    /** The same with the children the plugins have given to a permission. */
    private final Map<String, Boolean> exact;
    private final boolean stars;

    private Nodes(Map<String, Boolean> own) {
        this(own, own);
    }

    private Nodes(Map<String, Boolean> own, Map<String, Boolean> exact) {
        this.own = Collections.unmodifiableMap(own);
        this.exact = exact;
        this.stars = exact.keySet().stream().anyMatch(n -> n.endsWith("*"));
    }

    public static Nodes of(Map<String, Boolean> nodes) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        nodes.forEach((n, v) -> out.put(n.toLowerCase(Locale.ROOT), v));
        return out.isEmpty() ? NONE : new Nodes(out);
    }

    /** @param children of a permission as its plugin has registered it; null = none */
    public Nodes with(Function<String, Map<String, Boolean>> children) {
        Map<String, Boolean> out = new LinkedHashMap<>(own);
        own.forEach((n, v) -> add(out, n, v, children, 0));
        return out.size() == own.size() ? new Nodes(own) : new Nodes(own, out);
    }

    private void add(Map<String, Boolean> out, String node, boolean value, Function<String, Map<String, Boolean>> children, int deep) {
        Map<String, Boolean> all = deep > 20 ? null : children.apply(node); // plugins that name each other
        if (all != null) {
            all.forEach((child, v) -> {
                String c = child.toLowerCase(Locale.ROOT);
                if (out.putIfAbsent(c, v == value) == null) { // what is written by itself counts
                    add(out, c, v == value, children, deep + 1);
                }
            });
        }
    }

    /** Null = it says nothing about this. @param node in small letters */
    public Boolean check(String node) {
        Boolean known = exact.get(node);
        if (known != null || !stars) {
            return known;
        }
        for (int dot = node.lastIndexOf('.'); dot > 0; dot = node.lastIndexOf('.', dot - 1)) {
            known = exact.get(node.substring(0, dot) + ".*");
            if (known != null) {
                return known;
            }
        }
        return exact.get("*");
    }

    public Map<String, Boolean> all() {
        return Collections.unmodifiableMap(exact);
    }

    /** What can be a permission: no spaces and nothing the journal uses. */
    public static boolean valid(String node) {
        return node.matches("[^\\s;=@,\"']{1,200}") && (node.indexOf('*') < 0 || node.equals("*") || node.endsWith(".*") && node.indexOf('*') == node.length() - 1) && !node.startsWith("-");
    }
}
