package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads action lists.
 * <pre>
 * - "potion strength 2 10s | chance 50 | if permission rain.vip | to all"
 * - {do: potion, type: strength, level: 2, chance: 50, if: ["permission rain.vip"], else: ["message no"]}
 * - {do: ["heal 2", "message hi"], pick: 1}
 * </pre>
 */
public final class StepParser {

    private static final AtomicInteger NUMBERS = new AtomicInteger();
    private static final Pattern MODIFIER = Pattern.compile("(?i)(chance|if|to|delay|cooldown|limit|weight)[ :=]\\s*(.+)");

    private final Consumer<String> problems;

    /** @param problems receives a text about every mistake; the bad line is skipped */
    public StepParser(Consumer<String> problems) {
        this.problems = problems;
    }

    public List<Step> list(Object node, String where) {
        if (node == null) {
            return Collections.emptyList();
        }
        List<Step> out = new ArrayList<>();
        for (Object o : node instanceof List ? (List<?>) node : Collections.singletonList(node)) {
            Step s = o instanceof Map ? map(Conf.from(o), where) : o == null ? null : line(String.valueOf(o), where);
            if (s != null) {
                out.add(s);
            }
        }
        return Collections.unmodifiableList(out);
    }

    private Step line(String text, String where) {
        Step step = new Step(NUMBERS.incrementAndGet(), where);
        step.checks = new ArrayList<>();
        String rest = text.trim();
        // Modifiers are peeled from the end, so " | " inside a message is left alone.
        for (int cut = rest.lastIndexOf(" | "); cut > 0; cut = rest.lastIndexOf(" | ")) {
            Matcher m = MODIFIER.matcher(rest.substring(cut + 3).trim());
            if (!m.matches()) {
                break;
            }
            modifier(step, m.group(1).toLowerCase(Locale.ROOT), m.group(2).trim());
            rest = rest.substring(0, cut).trim();
        }
        Collections.reverse(step.checks);
        return action(step, rest, Conf.EMPTY) ? step : null;
    }

    private Step map(Conf c, String where) {
        Step step = new Step(NUMBERS.incrementAndGet(), where);
        step.checks = new ArrayList<>();
        for (String key : new String[] {"chance", "to", "delay", "cooldown", "limit", "weight"}) {
            if (c.has(key)) {
                modifier(step, key, c.str(key, ""));
            }
        }
        for (String check : c.strings("if")) {
            modifier(step, "if", check);
        }
        step.pick = c.integer("pick", 0);
        step.otherwise = c.has("else") ? list(c.raw("else"), where) : null;
        Object what = c.raw("do");
        if (what instanceof List) {
            step.children = list(what, where);
            return step;
        }
        if (what == null) {
            problems.accept(where + ": an action has no 'do'");
            return null;
        }
        return action(step, String.valueOf(what), c) ? step : null;
    }

    private boolean action(Step step, String text, Conf conf) {
        Matcher m = Pattern.compile("([A-Za-z][\\w-]*)(?::\\s*|\\s+|$)(.*)", Pattern.DOTALL).matcher(text);
        if (!m.matches()) {
            problems.accept(step.where + ": cannot read the action '" + text + "'");
            return false;
        }
        step.name = m.group(1).toLowerCase(Locale.ROOT);
        Map<String, Object> own = new HashMap<>(conf.map());
        for (String key : new String[] {"do", "chance", "to", "delay", "cooldown", "limit", "weight", "if", "else", "pick"}) {
            own.remove(key);
        }
        step.args = new ActionArgs(m.group(2), new Conf(own));
        return true;
    }

    private void modifier(Step step, String key, String value) {
        switch (key) {
            case "chance":
                step.chance = value.matches("[\\d. -]+%") ? value.substring(0, value.length() - 1).trim() : value;
                if (value.indexOf('{') < 0 && step.chance.indexOf('%') < 0 && !Ranges.valid(step.chance)) {
                    problems.accept(step.where + ": bad chance '" + value + "'");
                    step.chance = "0";
                }
                break;
            case "if":
                step.checks.add(check(value));
                break;
            case "to": {
                String[] parts = value.toLowerCase(Locale.ROOT).split("\\s+");
                if (!parts[0].matches("player|all|wet|sheltered|nearby")) {
                    problems.accept(step.where + ": unknown 'to " + value + "', use player, all, wet, sheltered or nearby <blocks>");
                    break;
                }
                step.to = parts[0];
                step.radius = parts.length > 1 ? Ranges.roll(parts[1], 5) : 5;
                break;
            }
            case "delay":
                step.delay = Times.ticks(value, 0);
                break;
            case "cooldown":
                step.cooldown = Times.ticks(value, 0);
                break;
            case "weight":
                step.weight = Math.max(0, Ranges.roll(value, 1));
                break;
            default:
                step.limit = (int) Ranges.roll(value, 0);
        }
    }

    /** "!permission rain.vip" */
    public static Step.Check check(String text) {
        String t = text.trim();
        boolean not = t.startsWith("!");
        String[] parts = (not ? t.substring(1).trim() : t).split("[:\\s]\\s*", 2);
        return new Step.Check(not, parts[0].toLowerCase(Locale.ROOT), new ActionArgs(parts.length > 1 ? parts[1] : "", Conf.EMPTY));
    }
}
