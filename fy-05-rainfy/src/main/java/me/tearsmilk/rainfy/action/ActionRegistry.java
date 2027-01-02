package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.RainAction;
import me.tearsmilk.rainfy.api.RainCondition;
import me.tearsmilk.rainfy.api.RainEffect;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Names of actions, conditions and effects. Owner null means built in. */
public final class ActionRegistry {

    static final class ActionSpec {
        final Plugin owner;
        final ActionKind kind;
        final RainAction action;
        final Function<ActionArgs, String> check;

        ActionSpec(Plugin owner, ActionKind kind, RainAction action, Function<ActionArgs, String> check) {
            this.owner = owner;
            this.kind = kind;
            this.action = action;
            this.check = check;
        }
    }

    private static final class Owned<T> {
        final Plugin owner;
        final T value;

        Owned(Plugin owner, T value) {
            this.owner = owner;
            this.value = value;
        }
    }

    private final Map<String, ActionSpec> actions = new ConcurrentHashMap<>();
    private final Map<String, Owned<RainCondition>> conditions = new ConcurrentHashMap<>();
    private final Map<String, Owned<RainEffect>> effects = new ConcurrentHashMap<>();

    /** Built-in action without a check of its arguments. */
    public void action(String name, ActionKind kind, RainAction action) {
        action(name, kind, action, null);
    }

    /**
     * Built-in action.
     *
     * @param check called while the config loads; returns a text about a mistake in the arguments, or null
     */
    public void action(String name, ActionKind kind, RainAction action, Function<ActionArgs, String> check) {
        actions.put(name, new ActionSpec(null, kind, action, check));
    }

    /** Built-in condition. */
    public void condition(String name, RainCondition condition) {
        conditions.put(name, new Owned<>(null, condition));
    }

    /** Built-in effect. */
    public void effect(String name, RainEffect effect) {
        effects.put(name, new Owned<>(null, effect));
    }

    public void addAction(Plugin owner, String name, ActionKind kind, RainAction action) {
        ActionSpec old = actions.get(key(name));
        guard(old != null && old.owner == null, name);
        actions.put(key(name), new ActionSpec(owner, kind, action, null));
    }

    public void addCondition(Plugin owner, String name, RainCondition condition) {
        Owned<RainCondition> old = conditions.get(key(name));
        guard(old != null && old.owner == null, name);
        conditions.put(key(name), new Owned<>(owner, condition));
    }

    public void addEffect(Plugin owner, String name, RainEffect effect) {
        Owned<RainEffect> old = effects.get(key(name));
        guard(old != null && old.owner == null, name);
        effects.put(key(name), new Owned<>(owner, effect));
    }

    private static void guard(boolean taken, String name) {
        if (taken) {
            throw new IllegalArgumentException("'" + name + "' is a built-in name of RainFy");
        }
    }

    private static String key(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z][\\w-]*")) {
            throw new IllegalArgumentException("Bad name '" + name + "': use letters, digits, - and _");
        }
        return key;
    }

    public void removeAll(Plugin owner) {
        actions.values().removeIf(s -> s.owner == owner);
        conditions.values().removeIf(s -> s.owner == owner);
        effects.values().removeIf(s -> s.owner == owner);
    }

    ActionSpec action(String name) {
        return actions.get(name);
    }

    RainCondition condition(String name) {
        Owned<RainCondition> o = conditions.get(name);
        return o == null ? null : o.value;
    }

    public RainEffect effect(String name) {
        Owned<RainEffect> o = effects.get(name.toLowerCase(Locale.ROOT));
        return o == null ? null : o.value;
    }

    public Collection<String> actionNames() {
        return new TreeSet<>(actions.keySet());
    }

    public Collection<String> conditionNames() {
        return new TreeSet<>(conditions.keySet());
    }

    /** Report unknown names and bad arguments of a list and everything nested in it. */
    public void validate(List<Step> steps, Consumer<String> problems) {
        for (Step s : steps == null ? java.util.Collections.<Step>emptyList() : steps) {
            for (Step.Check c : s.checks) {
                if (!conditions.containsKey(c.name)) {
                    problems.accept(s.where + ": unknown condition '" + c.name + "'");
                }
            }
            if (s.name != null) {
                ActionSpec spec = actions.get(s.name);
                String problem = spec == null ? "unknown action '" + s.name + "'" : spec.check == null ? null : spec.check.apply(s.args);
                if (problem != null) {
                    problems.accept(s.where + ": " + problem);
                }
            }
            validate(s.children, problems);
            validate(s.otherwise, problems);
        }
    }
}
