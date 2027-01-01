package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.axe.Box;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/** data/claims.yml: all claims, the settings of the worlds and the names of the people in them. */
final class ClaimFile {

    private ClaimFile() {}

    /** @return whether anything has changed */
    static boolean move(ClaimIndex index, Map<UUID, String> names, UUID from, UUID to) {
        boolean changed = false;
        for (Claim c : index.all()) {
            changed |= c.move(from, to);
        }
        for (Claim c : index.globals()) {
            changed |= c.move(from, to);
        }
        String name = from.equals(to) ? null : names.remove(from);
        if (name != null) {
            names.put(to, name);
        }
        return changed;
    }

    private static List<String> texts(Collection<UUID> ids) {
        List<String> out = new ArrayList<>();
        ids.forEach(i -> out.add(i.toString()));
        return out;
    }

    static YamlConfiguration write(ClaimIndex index, Map<UUID, String> names) {
        YamlConfiguration y = new YamlConfiguration();
        Set<UUID> used = new HashSet<>();
        for (Claim c : index.all()) {
            if (c.name.charAt(0) == 0) {
                continue; // the shadow of one that is being replaced
            }
            String k = "claims." + c.name.toLowerCase(Locale.ROOT) + ".";
            y.set(k + "name", c.name);
            y.set(k + "world", c.world);
            y.set(k + "box", c.box.toString());
            y.set(k + "made", c.made);
            if (c.priority != 0) {
                y.set(k + "priority", c.priority);
            }
            if (c.block != null) {
                y.set(k + "kind", c.kind);
                y.set(k + "block", c.block[0] + " " + c.block[1] + " " + c.block[2]);
                if (c.wear > 0) {
                    y.set(k + "wear", c.wear);
                }
                if (c.bonus > 0) {
                    y.set(k + "bonus", c.bonus);
                }
                if (c.material != null) {
                    y.set(k + "material", c.material);
                }
                if (c.group != null) {
                    y.set(k + "group", c.group);
                }
                long now = System.currentTimeMillis();
                for (java.util.Map.Entry<String, Long> b : c.boosts.entrySet()) {
                    if (b.getValue() > now) {
                        y.set(k + "boosts." + b.getKey(), b.getValue());
                    }
                }
            }
            double[] h = c.home;
            if (h != null) {
                y.set(k + "home", h[0] + " " + h[1] + " " + h[2] + " " + h[3] + " " + h[4]);
            }
            people(y, k, c, used);
        }
        for (Claim c : index.globals()) {
            y.set("worlds." + c.world.replace('.', '\u2024') + ".name", c.world);
            people(y, "worlds." + c.world.replace('.', '\u2024') + ".", c, used);
        }
        for (UUID id : used) {
            y.set("names." + id, names.get(id));
        }
        return y;
    }

    private static void people(YamlConfiguration y, String k, Claim c, Set<UUID> used) {
        used.addAll(c.owners());
        used.addAll(c.members());
        if (!c.owners().isEmpty()) {
            y.set(k + "owners", texts(c.owners()));
        }
        if (!c.members().isEmpty()) {
            y.set(k + "members", texts(c.members()));
        }
        c.flags().forEach((f, v) -> y.set(k + "flags." + f.id, v));
    }

    static void read(YamlConfiguration y, ClaimIndex index, Map<UUID, String> names, Logger log) {
        ConfigurationSection n = y.getConfigurationSection("names");
        for (String k : n == null ? Collections.<String>emptySet() : n.getKeys(false)) {
            try {
                names.put(UUID.fromString(k), n.getString(k, "?"));
            } catch (IllegalArgumentException ignored) {
                // a broken line costs a name, nothing more
            }
        }
        ConfigurationSection all = y.getConfigurationSection("claims");
        for (String k : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(k);
            try {
                double[] b = numbers(s.getString("box"), 6);
                double[] block = s.getString("block") == null ? null : numbers(s.getString("block"), 3);
                Claim c = new Claim(s.getString("name", k), java.util.Objects.requireNonNull(s.getString("world")),
                        new Box((int) b[0], (int) b[1], (int) b[2], (int) b[3], (int) b[4], (int) b[5]), s.getLong("made"),
                        block == null ? null : new int[] {(int) block[0], (int) block[1], (int) block[2]});
                c.priority = s.getInt("priority");
                c.kind = s.getString("kind");
                c.wear = Math.max(0, s.getInt("wear"));
                c.bonus = Math.max(0, s.getInt("bonus"));
                c.material = s.getString("material");
                c.group = s.getString("group");
                org.bukkit.configuration.ConfigurationSection bs = s.getConfigurationSection("boosts");
                if (bs != null) {
                    java.util.Map<String, Long> boosts = new java.util.LinkedHashMap<>();
                    for (String id : bs.getKeys(false)) {
                        boosts.put(id, bs.getLong(id));
                    }
                    c.boosts = java.util.Collections.unmodifiableMap(boosts);
                }
                c.home = s.getString("home") == null ? null : numbers(s.getString("home"), 5);
                people(s, c);
                index.add(c);
            } catch (RuntimeException e) {
                log.severe("data/claims.yml: claim " + k + " cannot be read: " + e);
            }
        }
        ConfigurationSection worlds = y.getConfigurationSection("worlds");
        for (String k : worlds == null ? Collections.<String>emptySet() : worlds.getKeys(false)) {
            ConfigurationSection s = worlds.getConfigurationSection(k);
            Claim c = new Claim(ClaimsModule.GLOBAL, s.getString("name", k), null, 0, null);
            people(s, c);
            index.global(c);
        }
    }

    private static double[] numbers(String text, int n) {
        String[] p = text.split(" ");
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = Double.parseDouble(p[i]);
        }
        return out;
    }

    private static void people(ConfigurationSection s, Claim c) {
        s.getStringList("owners").forEach(i -> c.owner(UUID.fromString(i), true));
        s.getStringList("members").forEach(i -> c.member(UUID.fromString(i), true));
        ConfigurationSection f = s.getConfigurationSection("flags");
        for (String k : f == null ? Collections.<String>emptySet() : f.getKeys(false)) {
            Flag flag = Flag.of(k);
            if (flag != null) {
                c.flag(flag, f.getString(k));
            }
        }
    }
}
