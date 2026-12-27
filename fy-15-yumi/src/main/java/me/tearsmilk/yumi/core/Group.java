package me.tearsmilk.yumi.core;

import java.util.List;

/** A group as groups.yml has it. Texts are raw. Never changes. */
public final class Group {

    public static final String DEFAULT = "default";

    public final String id;
    /** The more, the higher. */
    public final int weight;
    public final String display;
    public final String prefix;
    public final String suffix;
    /** Whether it has everything the groups below it have. */
    public final boolean inherit;
    public final List<String> parents;
    public final Nodes nodes;

    public Group(String id, int weight, String display, String prefix, String suffix, boolean inherit, List<String> parents, Nodes nodes) {
        this.id = id;
        this.weight = weight;
        this.display = display;
        this.prefix = prefix;
        this.suffix = suffix;
        this.inherit = inherit;
        this.parents = parents;
        this.nodes = nodes;
    }

    /** Words of the commands cannot be names of groups. */
    public static boolean validId(String id) {
        return id.matches("[a-z0-9_-]{1,32}") && !id.matches("give|take|set|create|delete|info|help");
    }
}
