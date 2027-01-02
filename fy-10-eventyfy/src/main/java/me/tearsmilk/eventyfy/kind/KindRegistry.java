package me.tearsmilk.eventyfy.kind;

import me.tearsmilk.eventyfy.eruption.EruptionSpec;
import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.event.Phase;
import me.tearsmilk.eventyfy.event.Play;
import me.tearsmilk.eventyfy.terrain.MountainSpec;
import me.tearsmilk.eventyfy.terrain.TerrainSpec;
import me.tearsmilk.eventyfy.terrain.TreeSpec;
import me.tearsmilk.eventyfy.tree.PresentSpec;
import me.tearsmilk.eventyfy.util.Params;
import me.tearsmilk.eventyfy.util.Problems;
import me.tearsmilk.eventyfy.util.Weighted;
import org.bukkit.boss.BarColor;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/** The kinds of all events: volcanoes.yml, trees.yml, and "events:" of config.yml. Read on the global thread, used on any. */
public final class KindRegistry {

    /** "events: tree:" of config.yml. */
    private static final class Rule {
        boolean enabled = true;
        double weight = 1;
        /** Both or none. */
        MonthDay from;
        MonthDay to;
    }

    private static final class Data {
        final Map<String, VolcanoKind> kinds = new LinkedHashMap<>();
        final Map<EventType, Rule> rules = new EnumMap<>(EventType.class);
    }

    private final Function<EventType, Play> plays;
    private volatile Data data = new Data();

    public KindRegistry(Function<EventType, Play> plays) {
        this.plays = plays;
    }

    /** @param files what the file of each event contains @param events the block "events:" of config.yml, may be null */
    public void load(Map<EventType, ConfigurationSection> files, ConfigurationSection events, Problems problems) {
        Data next = new Data();
        for (EventType e : EventType.values()) {
            next.rules.put(e, rule(events, e, problems));
            ConfigurationSection all = files.get(e).getConfigurationSection(e.block);
            if (all == null) {
                problems.add(e.file, "no block '" + e.block + ":'");
                continue;
            }
            for (String key : all.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9_-]{1,32}")) {
                    problems.add(e.file, "the name '" + key + "' may have only latin letters, digits, _ and -");
                } else if (id.equals("random") || id.startsWith("random_") || EventType.of(id) != null) {
                    problems.add(e.file, "the name '" + key + "' is taken by the plugin itself, choose another one");
                } else if (next.kinds.containsKey(id)) {
                    problems.add(e.file, "the name '" + key + "' is already used in " + next.kinds.get(id).event.file);
                } else {
                    next.kinds.put(id, read(e, id, new Params(all.getConfigurationSection(key), e.file + ", " + key, problems)));
                }
            }
        }
        data = next;
    }

    private VolcanoKind read(EventType event, String id, Params p) {
        String bar = p.string("bar", event == EventType.TREE ? "GREEN" : "RED").toUpperCase(Locale.ROOT);
        try {
            BarColor.valueOf(bar);
        } catch (IllegalArgumentException e) {
            p.problem("'bar' must be PINK, BLUE, RED, GREEN, YELLOW, PURPLE or WHITE, found '" + bar + "'");
            bar = "RED";
        }
        Map<String, Integer> phases = new LinkedHashMap<>();
        Params own = p.child("phases");
        for (Phase f : new Phase[] {Phase.COUNTDOWN, Phase.TREMOR, Phase.GROWTH, Phase.RUMBLE, Phase.ERUPTION, Phase.COOLING, Phase.SINKING}) {
            if (own.has(f.key())) {
                phases.put(f.key(), own.integer(f.key(), 30, 1, 3600));
            }
        }
        own.finish();
        boolean tree = event == EventType.TREE;
        Params mountain = p.child("mountain");
        Params play = p.child(tree ? "presents" : "eruption");
        TerrainSpec terrain = tree ? TreeSpec.read(mountain) : MountainSpec.read(mountain);
        VolcanoKind kind = new VolcanoKind(event, plays.apply(event), id, p.text("name", id), p.lines("lore"), p.string("icon", tree ? "SPRUCE_SAPLING" : "MAGMA_BLOCK"),
                p.number("weight", 10, 0, 1e6), p.flag("enabled", true), p.color("color", tree ? "#2FBF71" : "#FF6A00"), bar, phases, terrain,
                tree ? null : EruptionSpec.read(play), tree ? PresentSpec.read(play) : null);
        mountain.finish();
        play.finish();
        p.finish();
        return kind;
    }

    private static Rule rule(ConfigurationSection events, EventType e, Problems problems) {
        Rule rule = new Rule();
        ConfigurationSection s = events == null ? null : events.getConfigurationSection(e.key());
        if (s == null) {
            return rule;
        }
        Params p = new Params(s, "config.yml, events, " + e.key(), problems);
        rule.enabled = p.flag("enabled", true);
        rule.weight = p.number("weight", 1, 0, 1e6);
        MonthDay from = day(p, "from");
        MonthDay to = day(p, "to");
        if ((from == null) != (to == null)) {
            p.problem("'from' and 'to' are needed both, the event comes all year");
        } else {
            rule.from = from;
            rule.to = to;
        }
        p.finish();
        return rule;
    }

    private static MonthDay day(Params p, String key) {
        String text = p.string(key, "").trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            String[] n = text.split("[-./]");
            if (n.length == 2) {
                return MonthDay.of(Integer.parseInt(n[0]), Integer.parseInt(n[1]));
            }
        } catch (DateTimeException | NumberFormatException e) {
            // told below
        }
        p.problem("'" + key + "' must be a month and a day like \"12-15\", found '" + text + "'");
        return null;
    }

    /** Both days belong to the time; from 12-15 to 01-15 goes over New Year. */
    static boolean within(LocalDate today, MonthDay from, MonthDay to) {
        if (from == null || to == null) {
            return true;
        }
        MonthDay now = MonthDay.from(today);
        boolean after = !now.isBefore(from);
        boolean before = !now.isAfter(to);
        return from.isAfter(to) ? after || before : after && before;
    }

    /** Events that are switched on and have at least one kind, in the order of the enum. */
    public List<EventType> events() {
        Data d = data;
        List<EventType> out = new ArrayList<>();
        for (EventType e : EventType.values()) {
            if (d.kinds.values().stream().anyMatch(k -> k.event == e && usable(d, k))) {
                out.add(e);
            }
        }
        return out;
    }

    private static boolean usable(Data d, VolcanoKind k) {
        return k.enabled && d.rules.get(k.event).enabled;
    }

    /** All enabled kinds of the events that are switched on: first the volcanoes, each in the order of its file. */
    public Collection<VolcanoKind> all() {
        return all(null);
    }

    /** @param event null for all */
    public Collection<VolcanoKind> all(EventType event) {
        Data d = data;
        List<VolcanoKind> out = new ArrayList<>(d.kinds.values());
        out.removeIf(k -> !usable(d, k) || event != null && k.event != event);
        return Collections.unmodifiableList(out);
    }

    /** Any case; null when there is no such enabled kind. */
    public VolcanoKind get(String id) {
        Data d = data;
        VolcanoKind k = id == null ? null : d.kinds.get(id.toLowerCase(Locale.ROOT));
        return k == null || !usable(d, k) ? null : k;
    }

    /** One of this event by weight, or null when nothing may come at random. */
    public VolcanoKind random(EventType event, Random random) {
        Weighted<VolcanoKind> w = new Weighted<>();
        all(event).forEach(k -> w.add(k, k.weight));
        return w.pick(random);
    }

    /** First an event by weight, then one of its kinds. @param today only events that come by themselves on this day; null = any */
    public VolcanoKind random(LocalDate today, Random random) {
        Data d = data;
        Weighted<EventType> w = new Weighted<>();
        for (EventType e : events()) {
            Rule r = d.rules.get(e);
            if ((today == null || within(today, r.from, r.to)) && all(e).stream().anyMatch(k -> k.weight > 0)) {
                w.add(e, r.weight);
            }
        }
        EventType e = w.pick(random);
        return e == null ? null : random(e, random);
    }
}
