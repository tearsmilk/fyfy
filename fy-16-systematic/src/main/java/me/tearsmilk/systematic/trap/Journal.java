package me.tearsmilk.systematic.trap;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The traps on the disk (traps.yml). It is written before a trap puts a single block in the world and again when one
 * is gone, so after a crash every block of a trap is known and goes back.
 */
public final class Journal {

    private Journal() {}

    public static String write(Collection<Trap> traps) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Traps that stand now. TrapFy takes them away by this file after a crash. Do not edit."));
        for (Trap t : traps) {
            ConfigurationSection s = y.createSection("traps." + t.id());
            s.set("world", t.world());
            s.set("owner", t.owner().toString());
            s.set("box", t.box().text());
            s.set("until", t.until());
            List<String> lines = new ArrayList<>(t.placed().size());
            for (Trap.Placed p : t.placed()) {
                lines.add(p.x() + " " + p.y() + " " + p.z() + " " + p.before() + " " + p.after());
            }
            s.set("placed", lines);
            List<String> near = new ArrayList<>(t.near().size());
            for (Trap.Near n : t.near()) {
                near.add(n.x() + " " + n.y() + " " + n.z() + " " + n.before());
            }
            s.set("near", near);
        }
        return y.saveToString();
    }

    /**
     * @param problems gets what could not be read; such a trap is left out
     */
    public static List<Trap> read(String text, List<String> problems) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        List<Trap> out = new ArrayList<>();
        ConfigurationSection all = y.getConfigurationSection("traps");
        if (all == null) {
            return out;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            try {
                List<Trap.Placed> placed = new ArrayList<>();
                for (String line : s.getStringList("placed")) {
                    String[] p = line.split(" ");
                    if (p.length != 5) {
                        throw new IllegalArgumentException("not \"x y z before after\": " + line);
                    }
                    placed.add(new Trap.Placed(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3], p[4]));
                }
                List<Trap.Near> near = new ArrayList<>();
                for (String line : s.getStringList("near")) {
                    String[] p = line.split(" ");
                    if (p.length != 4) {
                        throw new IllegalArgumentException("not \"x y z before\": " + line);
                    }
                    near.add(new Trap.Near(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3]));
                }
                out.add(new Trap(id, s.getString("world"), UUID.fromString(s.getString("owner")), Box.parse(s.getString("box")),
                        s.getLong("until"), placed, near));
            } catch (RuntimeException e) {
                problems.add("trap " + id + ": " + e);
            }
        }
        return out;
    }
}
