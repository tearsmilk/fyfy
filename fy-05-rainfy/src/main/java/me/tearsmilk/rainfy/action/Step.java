package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.api.ActionArgs;

import java.util.List;

/** One line of an action list: an action or a group, with its modifiers. Made by {@link StepParser}. */
public final class Step {

    /** One "if": a condition that may be inverted. */
    public static final class Check {
        final boolean not;
        final String name;
        final ActionArgs args;

        Check(boolean not, String name, ActionArgs args) {
            this.not = not;
            this.name = name;
            this.args = args;
        }
    }

    /** Unique, for cooldowns and limits. */
    final int number;
    /** For log messages: rains/coins.yml on-start. */
    final String where;
    /** Null for a group. */
    String name;
    ActionArgs args;
    /** Actions of a group, null for a single action. */
    List<Step> children;
    /** 0 = all children, otherwise that many random ones. */
    int pick;
    /** Share of this step among its neighbours when the group picks random ones. */
    double weight = 1;
    List<Step> otherwise;
    /** Percent, as written (may be a placeholder); null = always. */
    String chance;
    List<Check> checks;
    /** Null = by the kind of the action; player, all, wet, sheltered or nearby. */
    String to;
    double radius;
    int delay;
    int cooldown;
    int limit;

    Step(int number, String where) {
        this.number = number;
        this.where = where;
    }

    public String name() {
        return name;
    }

    public List<Step> children() {
        return children;
    }

    public List<Step> otherwise() {
        return otherwise;
    }

    public String where() {
        return where;
    }
}
