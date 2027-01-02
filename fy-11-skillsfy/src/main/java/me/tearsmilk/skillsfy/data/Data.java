package me.tearsmilk.skillsfy.data;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything the plugin knows about one player. The one given by {@link Profile#view()} never changes and may be read on any thread;
 * the one given to an editor may be changed freely, it is a copy.
 */
public final class Data {

    static final int VERSION = 1;

    public String name = "";
    /** All XP ever earned in a skill. The level comes out of it, see engine.Skill. */
    public Map<String, Double> xp = new HashMap<>();
    /** Free points for perks. */
    public int points;
    /** Up to which level of a skill points were given. Never goes down, so a level never pays twice. */
    public Map<String, Integer> paid = new HashMap<>();
    /** Up to which level of a skill the rewards were given. Never goes down. */
    public Map<String, Integer> rewarded = new HashMap<>();
    /** Perk and its level. */
    public Map<String, Integer> perks = new HashMap<>();
    /** Points paid for a perk, all levels together: exactly this comes back at a reset. */
    public Map<String, Integer> spent = new HashMap<>();
    public List<Claim> claims = new ArrayList<>();
    public List<Booster> boosters = new ArrayList<>();
    /** Switches of the player and small remarks of the plugin. */
    public Map<String, String> settings = new HashMap<>();
    /** Counters for texts and statistics. */
    public Map<String, Long> stats = new HashMap<>();
    /** Exchanges with the inventory that the player file of the server may not contain yet, see {@link DataService#bound}. */
    List<Bound> bound = new ArrayList<>();
    /** Number of the last exchange. */
    long seq;
    /** Number of this version, counts from the loading. */
    long rev;

    public double xp(String skill) {
        return xp.getOrDefault(skill, 0.0);
    }

    public int perk(String id) {
        return perks.getOrDefault(id, 0);
    }

    public boolean setting(String key, boolean def) {
        String v = settings.get(key);
        return v == null ? def : v.equals("true");
    }

    Data copy() {
        Data d = new Data();
        d.name = name;
        d.xp = new HashMap<>(xp);
        d.points = points;
        d.paid = new HashMap<>(paid);
        d.rewarded = new HashMap<>(rewarded);
        d.perks = new HashMap<>(perks);
        d.spent = new HashMap<>(spent);
        d.claims = new ArrayList<>(claims);
        d.boosters = new ArrayList<>(boosters);
        d.settings = new HashMap<>(settings);
        d.stats = new HashMap<>(stats);
        d.bound = new ArrayList<>(bound);
        d.seq = seq;
        d.rev = rev;
        return d;
    }

    Data freeze() {
        xp = Collections.unmodifiableMap(xp);
        paid = Collections.unmodifiableMap(paid);
        rewarded = Collections.unmodifiableMap(rewarded);
        perks = Collections.unmodifiableMap(perks);
        spent = Collections.unmodifiableMap(spent);
        claims = Collections.unmodifiableList(claims);
        boosters = Collections.unmodifiableList(boosters);
        settings = Collections.unmodifiableMap(settings);
        stats = Collections.unmodifiableMap(stats);
        bound = Collections.unmodifiableList(bound);
        return this;
    }

    // ---------------------------------------------------------------- file

    String write() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("version", VERSION);
        y.set("name", name);
        y.set("points", points);
        y.set("seq", seq);
        map(y, "xp", xp);
        map(y, "paid", paid);
        map(y, "rewarded", rewarded);
        map(y, "perks", perks);
        map(y, "spent", spent);
        map(y, "settings", settings);
        map(y, "stats", stats);
        List<String> list = new ArrayList<>();
        claims.forEach(c -> list.add(c.write()));
        y.set("claims", list.isEmpty() ? null : new ArrayList<>(list));
        list.clear();
        boosters.forEach(b -> list.add(b.write()));
        y.set("boosters", list.isEmpty() ? null : new ArrayList<>(list));
        for (Bound b : bound) {
            b.write(y.createSection("bound." + b.seq));
        }
        return y.saveToString();
    }

    /** Skills and perks may have any characters, a dot would be a path, so maps are lists of "key: value". */
    static void map(ConfigurationSection y, String path, Map<String, ?> map) {
        if (map.isEmpty()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        new TreeMap<>(map).forEach((k, v) -> lines.add(k + " = " + v));
        y.set(path, lines);
    }

    interface Value<T> {
        T of(String text);
    }

    static <T> Map<String, T> map(ConfigurationSection y, String path, Value<T> value) {
        Map<String, T> map = new HashMap<>();
        for (String line : y.getStringList(path)) {
            int i = line.indexOf(" = ");
            if (i < 0) {
                throw new IllegalArgumentException(path + ": \"" + line + "\"");
            }
            map.put(line.substring(0, i), value.of(line.substring(i + 3)));
        }
        return map;
    }

    /** @throws RuntimeException when anything in it is not as it should be: the caller must not go on with half of the data */
    static Data read(YamlConfiguration y) {
        if (!y.isInt("version") || y.getInt("version") > VERSION) {
            throw new IllegalArgumentException("version " + y.get("version") + " is not known");
        }
        for (String key : new String[] {"xp", "paid", "rewarded", "perks", "spent", "settings", "stats", "claims", "boosters"}) {
            if (y.contains(key) && !y.isList(key)) {
                throw new IllegalArgumentException(key + " is not a list");
            }
        }
        Data d = new Data();
        d.name = y.getString("name", "");
        d.points = y.getInt("points");
        d.seq = y.getLong("seq");
        d.xp = map(y, "xp", Double::parseDouble);
        d.paid = map(y, "paid", Integer::parseInt);
        d.rewarded = map(y, "rewarded", Integer::parseInt);
        d.perks = map(y, "perks", Integer::parseInt);
        d.spent = map(y, "spent", Integer::parseInt);
        d.settings = map(y, "settings", s -> s);
        d.stats = map(y, "stats", Long::parseLong);
        y.getStringList("claims").forEach(l -> d.claims.add(Claim.read(l)));
        y.getStringList("boosters").forEach(l -> d.boosters.add(Booster.read(l)));
        ConfigurationSection b = y.getConfigurationSection("bound");
        if (b != null) {
            b.getKeys(false).stream().sorted((p, q) -> Long.compare(Long.parseLong(p), Long.parseLong(q)))
                    .forEach(k -> d.bound.add(Bound.read(Long.parseLong(k), b.getConfigurationSection(k))));
        }
        return d;
    }
}
