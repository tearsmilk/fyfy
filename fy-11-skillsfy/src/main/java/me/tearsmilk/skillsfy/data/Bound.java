package me.tearsmilk.skillsfy.data;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What one exchange with the inventory did to the data, as differences. When the server died before it saved the inventory, exactly
 * this is taken back, whatever happened to the data in between.
 */
final class Bound {

    final long seq;
    private Map<String, Double> xp = new HashMap<>();
    private Map<String, Integer> paid = new HashMap<>();
    private Map<String, Integer> perks = new HashMap<>();
    private Map<String, Integer> spent = new HashMap<>();
    private Map<String, Long> stats = new HashMap<>();
    /** Setting before the exchange, "" = there was none. */
    private Map<String, String> settings = new HashMap<>();
    private int points;
    private final List<Claim> claimsPlus = new ArrayList<>();
    private final List<Claim> claimsMinus = new ArrayList<>();
    private final List<Booster> boostersPlus = new ArrayList<>();
    private final List<Booster> boostersMinus = new ArrayList<>();

    private Bound(long seq) {
        this.seq = seq;
    }

    Bound(long seq, Data was, Data is) {
        this(seq);
        points = is.points - was.points;
        keys(was.xp, is.xp).forEach(k -> put(xp, k, is.xp(k) - was.xp(k), 0.0));
        ints(was.paid, is.paid, paid);
        ints(was.perks, is.perks, perks);
        ints(was.spent, is.spent, spent);
        keys(was.stats, is.stats).forEach(k -> put(stats, k, is.stats.getOrDefault(k, 0L) - was.stats.getOrDefault(k, 0L), 0L));
        keys(was.settings, is.settings).forEach(k -> {
            String before = was.settings.getOrDefault(k, "");
            if (!before.equals(is.settings.getOrDefault(k, ""))) {
                settings.put(k, before);
            }
        });
        lists(was.claims, is.claims, claimsPlus, claimsMinus);
        lists(was.boosters, is.boosters, boostersPlus, boostersMinus);
    }

    private static List<String> keys(Map<String, ?> a, Map<String, ?> b) {
        Map<String, Object> all = new HashMap<>(a);
        all.putAll(b);
        return new ArrayList<>(all.keySet());
    }

    private static <T> void put(Map<String, T> to, String key, T value, T zero) {
        if (!value.equals(zero)) {
            to.put(key, value);
        }
    }

    private static void ints(Map<String, Integer> was, Map<String, Integer> is, Map<String, Integer> to) {
        keys(was, is).forEach(k -> put(to, k, is.getOrDefault(k, 0) - was.getOrDefault(k, 0), 0));
    }

    private static <T> void lists(List<T> was, List<T> is, List<T> plus, List<T> minus) {
        plus.addAll(is);
        plus.removeAll(was);
        minus.addAll(was);
        minus.removeAll(is);
    }

    void undo(Data d) {
        d.points -= points; // below zero when he spent them meanwhile: he owes them
        xp.forEach((k, v) -> d.xp.put(k, Math.max(0, d.xp(k) - v)));
        paid.forEach((k, v) -> back(d.paid, k, v));
        perks.forEach((k, v) -> back(d.perks, k, v));
        spent.forEach((k, v) -> back(d.spent, k, v));
        stats.forEach((k, v) -> d.stats.put(k, Math.max(0, d.stats.getOrDefault(k, 0L) - v)));
        settings.forEach((k, v) -> {
            if (v.isEmpty()) {
                d.settings.remove(k);
            } else {
                d.settings.put(k, v);
            }
        });
        d.claims.removeAll(claimsPlus);
        d.claims.addAll(claimsMinus);
        d.boosters.removeAll(boostersPlus);
        d.boosters.addAll(boostersMinus);
    }

    private static void back(Map<String, Integer> map, String key, int change) {
        int now = map.getOrDefault(key, 0) - change;
        if (now <= 0) {
            map.remove(key);
        } else {
            map.put(key, now);
        }
    }

    // ---------------------------------------------------------------- file

    void write(ConfigurationSection y) {
        y.set("points", points);
        Data.map(y, "xp", xp);
        Data.map(y, "paid", paid);
        Data.map(y, "perks", perks);
        Data.map(y, "spent", spent);
        Data.map(y, "stats", stats);
        Data.map(y, "settings", settings);
        y.set("claims-plus", texts(claimsPlus, Claim::write));
        y.set("claims-minus", texts(claimsMinus, Claim::write));
        y.set("boosters-plus", texts(boostersPlus, Booster::write));
        y.set("boosters-minus", texts(boostersMinus, Booster::write));
    }

    private static <T> List<String> texts(List<T> list, java.util.function.Function<T, String> text) {
        List<String> lines = new ArrayList<>();
        list.forEach(t -> lines.add(text.apply(t)));
        return lines.isEmpty() ? null : lines;
    }

    static Bound read(long seq, ConfigurationSection y) {
        Bound b = new Bound(seq);
        b.points = y.getInt("points");
        b.xp = Data.map(y, "xp", Double::parseDouble);
        b.paid = Data.map(y, "paid", Integer::parseInt);
        b.perks = Data.map(y, "perks", Integer::parseInt);
        b.spent = Data.map(y, "spent", Integer::parseInt);
        b.stats = Data.map(y, "stats", Long::parseLong);
        b.settings = Data.map(y, "settings", s -> s);
        y.getStringList("claims-plus").forEach(l -> b.claimsPlus.add(Claim.read(l)));
        y.getStringList("claims-minus").forEach(l -> b.claimsMinus.add(Claim.read(l)));
        y.getStringList("boosters-plus").forEach(l -> b.boostersPlus.add(Booster.read(l)));
        y.getStringList("boosters-minus").forEach(l -> b.boostersMinus.add(Booster.read(l)));
        return b;
    }
}
