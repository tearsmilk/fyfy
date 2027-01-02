package me.tearsmilk.bossfy.boss;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Reads bosses.yml. Mistakes go to {@link Problems}; a boss that cannot work is left out, the others stay. */
public final class BossRegistry {

    private static final String[] SLOTS = {"hand", "off-hand", "head", "chest", "legs", "feet"};
    private static final String[] SOUNDS = {"spawn", "hurt", "death", "leave", "attack"};
    private static final String[] TEXTS = {"spawn", "death", "leave"};

    private final AbilityRegistry abilities;
    private final Map<String, Function<Params, Appearance.Factory>> looks = new LinkedHashMap<>();
    private volatile Map<String, BossType> bosses = Collections.emptyMap();
    private volatile Map<String, String> themes = Collections.emptyMap();

    public BossRegistry(AbilityRegistry abilities) {
        this.abilities = abilities;
    }

    /** A new kind of "looks:" line. The function reads the settings and must not throw. */
    public void registerLook(String type, Function<Params, Appearance.Factory> reader) {
        looks.put(type, reader);
    }

    public Collection<BossType> all() {
        return bosses.values();
    }

    public BossType get(String id) {
        return id == null ? null : bosses.get(id.toLowerCase(Locale.ROOT));
    }

    /** Theme id to its name, in the order of the file. */
    public Map<String, String> themes() {
        return themes;
    }

    public void load(ConfigurationSection yaml, Problems problems) {
        Params root = new Params(yaml, "bosses.yml", problems);
        Map<String, String> readThemes = new LinkedHashMap<>();
        Params themeBlock = root.child("themes");
        for (String id : themeBlock.raw().getKeys(false)) {
            readThemes.put(id, themeBlock.text(id, id));
        }
        Params all = root.child("bosses");
        root.leave("config-version");
        root.finish();
        Map<String, BossType> read = new LinkedHashMap<>();
        for (String raw : all.raw().getKeys(false)) {
            String id = raw.toLowerCase(Locale.ROOT);
            if (!id.matches("[a-z0-9_]+")) {
                problems.add("bosses.yml", "the id '" + raw + "' may only have a-z, 0-9 and _");
                continue;
            }
            ConfigurationSection s = all.raw().getConfigurationSection(raw);
            if (s == null) {
                problems.add("bosses.yml", raw + " must be a block of settings");
                continue;
            }
            try {
                BossType type = boss(id, new Params(s, "bosses.yml, " + id, problems), readThemes);
                if (type != null) {
                    read.put(id, type);
                }
            } catch (RuntimeException | LinkageError e) { // a bug of a reader must not take the other bosses down
                problems.add("bosses.yml, " + id, "could not be read: " + e);
            }
        }
        themes = Collections.unmodifiableMap(readThemes);
        bosses = Collections.unmodifiableMap(read);
    }

    private BossType boss(String id, Params p, Map<String, String> themes) {
        BossType.Builder b = new BossType.Builder();
        b.id = id;
        b.theme = p.string("theme", themes.isEmpty() ? "" : themes.keySet().iterator().next());
        if (!themes.containsKey(b.theme)) {
            p.problem("theme '" + b.theme + "' is not in the list of themes");
        }
        b.name = p.text("name", id);
        b.description = p.lines("description");
        b.icon = p.string("icon", "NETHER_STAR");
        b.entity = p.entity("entity", "ZOMBIE");
        b.size = p.number("size", 1, 0.1, 16);
        b.baby = p.flag("baby", false);
        b.glowing = p.flag("glowing", false);
        b.silent = p.flag("silent", false);
        b.color = p.color("color", "#FF5555");
        b.bar = barStyle(p.choice("bar-style", "solid", "solid", "segmented_6", "segmented_10", "segmented_12", "segmented_20"));

        Params health = p.child("health");
        b.health = health.number("base", 500, 1, 1e7);
        b.healthPerFighter = health.number("per-fighter", b.health * 0.5, 0, 1e7);
        b.healthMax = Math.max(b.health, health.number("max", 1e7, 1, 1e7));
        health.finish();
        b.armor = p.number("armor", 0, 0, 30);
        b.toughness = p.number("toughness", 0, 0, 20);
        b.speed = p.number("speed", 0.28, 0, 1.5);
        b.knockbackResistance = p.number("knockback-resistance", 0.8, 0, 1);
        b.movement = BossType.Movement.valueOf(p.choice("movement", "walk", "walk", "hover", "static").toUpperCase(Locale.ROOT));
        Class<?> body = b.entity == null ? null : b.entity.getEntityClass();
        if (body != null && (!LivingEntity.class.isAssignableFrom(body) || EnderDragon.class.isAssignableFrom(body))) {
            p.problem("'entity': " + b.entity + " cannot be a boss, take a mob");
            b.entity = null;
        } else if (body != null && b.movement == BossType.Movement.WALK && !Mob.class.isAssignableFrom(body)) {
            p.problem("'entity': " + b.entity + " cannot walk, movement is set to static");
            b.movement = BossType.Movement.STATIC;
        }
        b.hoverHeight = p.number("hover-height", 2, 0, 20);

        Params attack = p.child("attack");
        b.attackDamage = attack.number("damage", 6, 0, 10000);
        b.attackReach = attack.number("reach", 2.5, 0, 16);
        b.attackCooldown = Math.max(5, attack.ticks("cooldown", 1, 60));
        b.attackKnockback = attack.number("knockback", 0.4, 0, 5);
        b.vanillaAttacks = attack.flag("vanilla", false);
        attack.finish();

        b.equipment = strings(p.child("equipment"), SLOTS, false);
        b.sounds = strings(p.child("sounds"), SOUNDS, false);
        b.texts = strings(p.child("texts"), TEXTS, true);
        b.weight = p.number("weight", 10, 0, 1e6);
        b.timeLimit = p.ticks("time-limit", 0, 86400);
        b.looks = looks(p);
        b.loot = p.leave("loot");
        b.core = p.leave("core");
        b.phases = phases(p);
        p.finish();
        if (b.phases.isEmpty()) {
            p.problem("has no phases, the boss is left out");
            return null;
        }
        return b.entity == null ? null : new BossType(b);
    }

    private static Map<String, String> strings(Params p, String[] keys, boolean texts) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : keys) {
            String v = texts ? p.text(key, null) : p.string(key, null);
            if (v != null && !v.isEmpty()) {
                out.put(key, v);
            }
        }
        p.finish();
        return Collections.unmodifiableMap(out);
    }

    private List<Appearance.Factory> looks(Params p) {
        List<Appearance.Factory> out = new ArrayList<>();
        for (Params look : p.children("looks", "look")) {
            String type = look.string("type", "");
            Function<Params, Appearance.Factory> reader = looks.get(type.toLowerCase(Locale.ROOT));
            if (reader == null) {
                look.problem("unknown type '" + type + "', known: " + String.join(", ", looks.keySet()));
                continue;
            }
            Params named = look.named(" (" + type + ")");
            Appearance.Factory f = reader.apply(named);
            named.finish();
            if (f != null) {
                out.add(f);
            }
        }
        return Collections.unmodifiableList(out);
    }

    private List<PhaseType> phases(Params p) {
        List<PhaseType> out = new ArrayList<>();
        for (Params ph : p.children("phases", "phase")) {
            double at = ph.number("at", out.isEmpty() ? 100 : 50, 0.1, 100) / 100;
            if (out.isEmpty() && at != 1) {
                ph.problem("the first phase always begins at 100");
                at = 1;
            } else if (!out.isEmpty() && at >= out.get(out.size() - 1).at) {
                ph.problem("'at' must be lower than in the phase before, this phase is left out");
                continue;
            }
            String color = ph.choice("bar", "red", "pink", "blue", "red", "green", "yellow", "purple", "white");
            out.add(new PhaseType(at, ph.text("name", ""), ph.text("say", ""), ph.string("sound", ""),
                    BarColor.valueOf(color.toUpperCase(Locale.ROOT)), ph.number("speed", 1, 0, 5), ph.number("damage", 1, 0, 100),
                    ph.ticks("immune", 0, 60), ph.ticks("pause", 2, 600), abilities(ph)));
            ph.finish();
        }
        return Collections.unmodifiableList(out);
    }

    private List<AbilitySlot> abilities(Params phase) {
        List<AbilitySlot> out = new ArrayList<>();
        for (Params a : phase.children("abilities", "ability")) {
            String type = a.string("type", "").toLowerCase(Locale.ROOT);
            Params p = a.named(" (" + type + ")");
            Ability ability = abilities.create(type, p);
            if (ability == null) {
                continue; // reported
            }
            double min = p.number("min-range", 0, 0, 200);
            double max = p.number("max-range", 200, 0, 200);
            if (max < min) {
                p.problem("'max-range' is lower than 'min-range', the ability would never be used");
                max = 200;
            }
            out.add(new AbilitySlot(type, ability, p.where, p.ticks("cooldown", 10, 3600), p.ticks("first-delay", 0, 3600),
                    p.number("weight", 10, 0, 1e6), min, max, p.integer("min-players", 1, 0, 1000),
                    AbilitySlot.Target.valueOf(p.choice("target", "nearest", "nearest", "farthest", "random", "top", "weakest").toUpperCase(Locale.ROOT)),
                    p.flag("on-enter", false), p.text("say", "")));
            p.finish();
        }
        return Collections.unmodifiableList(out);
    }

    private static BarStyle barStyle(String name) {
        return Arrays.stream(BarStyle.values()).filter(s -> s.name().equalsIgnoreCase(name)).findFirst().orElse(BarStyle.SOLID);
    }
}
