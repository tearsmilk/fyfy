package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One perk of perks.yml. Never changes. */
public final class Perk implements Features.Perk {

    /** How a perk is switched on, null for one that works always. */
    public static final class Active {
        public final String gesture;
        final Match tool;
        public final Scale cooldown;
        public final Scale energy;
        /** Seconds it works, 0 = only the moment. */
        public final Scale time;

        Active(String gesture, Match tool, Scale cooldown, Scale energy, Scale time) {
            this.gesture = gesture;
            this.tool = tool;
            this.cooldown = cooldown;
            this.energy = energy;
            this.time = time;
        }
    }

    public final Tree.Node node;
    /** As written in the file, with colours. */
    public final String name;
    private final List<String> description;
    /** For util.Items.parse */
    public final String icon;
    /** Without this right it cannot be taken; empty = everybody may. */
    public final String permission;
    public final Active active;
    public final List<Effect> effects;
    private final Map<String, Scale> own;

    Perk(Tree.Node node, String name, List<String> description, String icon, String permission, Active active, List<Effect> effects, Map<String, Scale> own) {
        this.node = node;
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.permission = permission;
        this.active = active;
        this.effects = Collections.unmodifiableList(effects);
        this.own = own;
    }

    @Override
    public String id() {
        return node.id;
    }

    @Override
    public String skill() {
        return node.skill;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public List<String> lore(int level) {
        return describe(level, level);
    }

    @Override
    public List<String> lore(int level, int next) {
        return describe(level, next);
    }

    @Override
    public String gesture() {
        return active == null ? "" : SkillsFyPlugin.get().messages().plain("perk.gesture." + active.gesture);
    }

    @Override
    public String icon() {
        return icon;
    }

    @Override
    public int maxLevel() {
        return node.max;
    }

    @Override
    public int cost(int level) {
        return node.cost(level);
    }

    @Override
    public int skillLevel(int level) {
        return node.levelFor(level);
    }

    @Override
    public Map<String, Integer> requires() {
        return node.requires;
    }

    @Override
    public boolean active() {
        return active != null;
    }

    @Override
    public double cooldown(int level) {
        return active == null ? 0 : active.cooldown.at(level, node.max);
    }

    @Override
    public double energy(int level) {
        return active == null ? 0 : active.energy.at(level, node.max);
    }

    private static final Pattern VALUE = Pattern.compile("\\{(?:(\\d)\\.)?([a-z-]+)}");

    private List<String> describe(int level, int next) {
        List<String> out = new ArrayList<>();
        for (String line : description) {
            Matcher m = VALUE.matcher(line);
            StringBuffer b = new StringBuffer();
            while (m.find()) {
                Scale s = find(m.group(1), m.group(2));
                String now = s == null ? m.group() : Scale.text(s.at(level, node.max));
                String then = s == null ? now : Scale.text(s.at(next, node.max));
                m.appendReplacement(b, Matcher.quoteReplacement(now.equals(then) ? now : now + " → " + then));
            }
            m.appendTail(b);
            out.add(b.toString());
        }
        return out;
    }

    /** Names in the description that no effect has. */
    List<String> wrongValues() {
        List<String> out = new ArrayList<>();
        for (String line : description) {
            Matcher m = VALUE.matcher(line);
            while (m.find()) {
                if (find(m.group(1), m.group(2)) == null) {
                    out.add(m.group());
                }
            }
        }
        return out;
    }

    private Scale find(String number, String key) {
        for (int i = 0; i < effects.size(); i++) {
            Scale s = effects.get(i).params().scales().get(key);
            if (s != null && effects.get(i).params().has(key) && (number == null || Integer.parseInt(number) == i + 1)) {
                return s;
            }
        }
        return number == null ? own.get(key) : null;
    }
}
