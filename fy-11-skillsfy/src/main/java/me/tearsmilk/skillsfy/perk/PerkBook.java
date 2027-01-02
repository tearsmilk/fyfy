package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Match;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.logic.Tree;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** perks.yml, read once. A perk with a mistake is left out and reported, the others work. */
public final class PerkBook {

    public static final List<String> GESTURES = Collections.unmodifiableList(Arrays.asList("sneak-use", "use", "sneak-attack", "swap", "sneak-swap", "double-jump"));
    private static final List<String> KEYS = Arrays.asList("skill", "name", "description", "icon", "permission", "max-level", "level", "level-step", "cost", "requires", "active", "effects");

    private final Map<String, Perk> perks = new LinkedHashMap<>();
    private final Map<String, Tree.Node> nodes = new LinkedHashMap<>();
    private final Map<String, List<Perk>> bySkill = new HashMap<>();

    /** @param groups lists of names from skills.yml @param skill whether there is such a skill */
    static PerkBook read(ConfigurationSection file, Map<String, List<String>> groups, Predicate<String> skill, Problems problems) {
        PerkBook book = new PerkBook();
        ConfigurationSection all = file.getConfigurationSection("perks");
        for (String id : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            try {
                ConfigurationSection y = all.getConfigurationSection(id);
                if (y == null) {
                    throw new IllegalArgumentException("is not a section");
                }
                Perk p = perk(id, y, groups, skill, problems);
                book.perks.put(id, p);
                book.nodes.put(id, p.node);
            } catch (IllegalArgumentException e) {
                problems.add("perks.yml: " + id, e.getMessage());
            }
        }
        Tree.check(book.nodes).forEach(line -> problems.add("perks.yml", line));
        for (Perk p : book.perks.values()) {
            book.bySkill.computeIfAbsent(p.node.skill, k -> new ArrayList<>()).add(p);
        }
        return book;
    }

    private static Perk perk(String id, ConfigurationSection y, Map<String, List<String>> groups, Predicate<String> skill, Problems problems) {
        for (String key : y.getKeys(false)) {
            if (!KEYS.contains(key)) {
                problems.add("perks.yml: " + id, key + " is not known, possible: " + String.join(", ", KEYS));
            }
        }
        String of = y.getString("skill");
        if (of == null || !skill.test(of)) {
            throw new IllegalArgumentException("skill: there is no \"" + of + "\" in skills.yml");
        }
        int max = whole(y, "max-level", 1, 1, 100);
        Map<String, Integer> requires = new LinkedHashMap<>();
        ConfigurationSection r = y.getConfigurationSection("requires");
        for (String other : r == null ? Collections.<String>emptySet() : r.getKeys(false)) {
            requires.put(other, r.getInt(other));
        }
        Scale cost = Scale.parse(y.contains("cost") ? y.get("cost") : 1);
        Tree.Node node = new Tree.Node(id, of, max, whole(y, "level", 1, 0, 100000), whole(y, "level-step", 0, 0, 100000), cost, requires);
        Map<String, Scale> own = new HashMap<>();
        Perk.Active active = null;
        ConfigurationSection a = y.getConfigurationSection("active");
        if (a != null) {
            Params p = new Params(a.getValues(false), groups);
            String gesture = p.word("gesture", null, GESTURES.toArray(new String[0]));
            Match tool = p.match("tool");
            active = new Perk.Active(gesture, tool == null ? Match.ANY : tool, p.scale("cooldown", 30D), p.scale("energy", 0D), p.scale("time", 0D));
            strange("active", p);
            own.putAll(p.scales());
        }
        List<Effect> effects = new ArrayList<>();
        List<Map<?, ?>> list = y.getMapList("effects");
        for (int i = 0; i < list.size(); i++) {
            String where = "effects, line " + (i + 1) + ": ";
            try {
                Params p = new Params(list.get(i), groups);
                String type = p.text("type", null);
                Effect e = Effects.make(type, p);
                When when = When.parse(p.map("when"), groups);
                strange(type, p);
                e.init(p, when, Effects.hooks(type, p));
                effects.add(e);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + e.getMessage());
            }
        }
        if (effects.isEmpty()) {
            throw new IllegalArgumentException("effects: at least one is needed");
        }
        String name = y.getString("name");
        String icon = y.getString("icon");
        String permission = y.getString("permission");
        Perk perk = new Perk(node, name == null ? id : name, y.getStringList("description"), icon == null ? "BOOK" : icon, permission == null ? "" : permission, active, effects, own);
        if (!perk.wrongValues().isEmpty()) {
            problems.add("perks.yml: " + id, "description: no effect has " + perk.wrongValues());
        }
        return perk;
    }

    private static void strange(String what, Params p) {
        if (!p.unknown().isEmpty()) {
            throw new IllegalArgumentException(what + ": " + p.unknown() + " is not known, possible: " + String.join(", ", p.known()));
        }
    }

    private static int whole(ConfigurationSection y, String key, int def, int min, int max) {
        Object v = y.get(key);
        if (v == null) {
            return def;
        }
        if (!(v instanceof Integer) || (Integer) v < min || (Integer) v > max) {
            throw new IllegalArgumentException(key + ": " + v + ", a whole number from " + min + " to " + max + " is expected");
        }
        return (Integer) v;
    }

    public Collection<Perk> all() {
        return perks.values();
    }

    /** null when there is none */
    public Perk get(String id) {
        return perks.get(id);
    }

    public List<Perk> of(String skill) {
        return bySkill.getOrDefault(skill, Collections.emptyList());
    }

    Map<String, Tree.Node> nodes() {
        return nodes;
    }
}
