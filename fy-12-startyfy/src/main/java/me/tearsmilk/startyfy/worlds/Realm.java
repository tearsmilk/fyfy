package me.tearsmilk.startyfy.worlds;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** One world as data/worlds.yml has it: ours, or one of the server that has got settings. */
final class Realm {

    /** The name for commands. */
    final String name;
    /** The name the server gives it. */
    volatile String world;
    /** null = a world of the server itself. */
    final Kind kind;
    final Long seed;
    final String generator;
    /** Made just now: a world of air needs something to stand on. */
    volatile boolean fresh;
    /** "x y z yaw pitch", null = where the server has it. */
    volatile String spawn;
    final Map<Setting, String> settings = new ConcurrentHashMap<>();
    /** Game rules under the name the owner has typed. */
    final Map<String, String> rules = new ConcurrentHashMap<>();

    Realm(String name, String world, Kind kind, Long seed, String generator) {
        this.name = name;
        this.world = world;
        this.kind = kind;
        this.seed = seed;
        this.generator = generator;
    }

    String get(Setting s) {
        return settings.get(s);
    }

    boolean on(Setting s) {
        return "on".equals(settings.get(s));
    }

    boolean off(Setting s) {
        return "off".equals(settings.get(s));
    }

    double number(Setting s, double none) {
        String v = settings.get(s);
        return v == null ? none : Double.parseDouble(v);
    }

    /** With & colours. */
    String alias() {
        return settings.getOrDefault(Setting.ALIAS, name);
    }

    boolean empty() {
        return kind == null && spawn == null && settings.isEmpty() && rules.isEmpty();
    }

    void write(ConfigurationSection to) {
        to.set("world", world);
        if (kind != null) {
            to.set("kind", kind.id());
            to.set("seed", seed);
            to.set("generator", generator);
        }
        to.set("spawn", spawn);
        if (fresh) {
            to.set("fresh", true);
        }
        new TreeMap<>(settings).forEach((k, v) -> to.set("settings." + k.id(), v));
        new TreeMap<>(rules).forEach((k, v) -> to.set("rules." + k, v));
    }

    /** @param wrong told about every value that is left out */
    static Realm read(String name, ConfigurationSection from, java.util.function.Consumer<String> wrong) {
        String kind = from.getString("kind");
        Kind k = kind == null ? null : Kind.of(kind);
        if (kind != null && k == null) {
            wrong.accept("kind: " + kind);
        }
        Realm r = new Realm(name, from.getString("world") == null ? name : from.getString("world"), k, from.isSet("seed") ? (Long) from.getLong("seed") : null, from.getString("generator"));
        r.spawn = from.getString("spawn");
        r.fresh = from.getBoolean("fresh");
        ConfigurationSection s = from.getConfigurationSection("settings");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                Setting what = Setting.of(key);
                Object raw = s.get(key); // on and off without quotes arrive as true and false
                String v = what == null || raw == null ? null : what.parse(String.valueOf(raw));
                if (v == null) {
                    wrong.accept(key + ": " + raw);
                } else {
                    r.settings.put(what, v);
                }
            }
        }
        ConfigurationSection g = from.getConfigurationSection("rules");
        if (g != null) {
            g.getKeys(false).forEach(key -> r.rules.put(key, String.valueOf(g.get(key))));
        }
        return r;
    }
}
