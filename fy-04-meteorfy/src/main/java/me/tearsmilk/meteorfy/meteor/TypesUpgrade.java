package me.tearsmilk.meteorfy.meteor;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Brings a types.yml of the first release up to date line by line, so that comments and
 * everything the owner changed stay. Only values that are still the old defaults are replaced.
 */
public final class TypesUpgrade {

    private static final Pattern TYPE = Pattern.compile("^ {2}([A-Za-z0-9_-]+):\\s*(#.*)?$");
    private static final Pattern NUMBER = Pattern.compile("^( {4})(size|duration):(\\s*)(\\d+)(.*)$");
    private static final Pattern LOOT = Pattern.compile("^ {6}(shell|core):\\s*(#.*)?$");
    private static final Pattern ROLLS = Pattern.compile("^( {8})rolls:.*$");
    private static final Map<String, int[]> OLD = new HashMap<>(); // size, duration

    static {
        Object[][] all = {{"stone", 2, 240}, {"iron", 3, 300}, {"copper", 3, 300}, {"gold", 3, 300}, {"ice", 3, 300}, {"redstone", 3, 300},
                {"magma", 4, 360}, {"crystal", 4, 360}, {"emerald", 3, 360}, {"diamond", 4, 420}, {"ender", 4, 420},
                {"netherite", 4, 480}, {"star", 5, 480}};
        for (Object[] t : all) {
            OLD.put((String) t[0], new int[] {(Integer) t[1], (Integer) t[2]});
        }
    }

    private TypesUpgrade() {}

    /** @param bundled the "types" section of the bundled file */
    public static String upgrade(String text, ConfigurationSection bundled) {
        List<String> out = new ArrayList<>();
        String type = "";
        String loot = "";
        boolean bigger = false;
        for (String line : text.split("\r?\n", -1)) {
            Matcher m = TYPE.matcher(line);
            if (line.startsWith("types:")) {
                out.add("# shapes: форма, при каждом падении выбирается одна из списка. Есть: " + String.join(", ", Form.SHAPES));
                out.add("# size: теперь до " + Form.MAX_SIZE + ". chance в loot.shell и loot.core: сколько процентов блоков вообще что-то дают");
                out.add("version: 2");
            }
            if (m.matches()) {
                type = m.group(1).toLowerCase(java.util.Locale.ROOT);
                bigger = false;
            }
            ConfigurationSection now = OLD.containsKey(type) ? bundled.getConfigurationSection(type) : null;
            Matcher n = NUMBER.matcher(line);
            Matcher part = LOOT.matcher(line);
            if (part.matches()) {
                loot = part.group(1);
            }
            if (now != null && n.matches()) {
                boolean size = n.group(2).equals("size");
                if (Integer.parseInt(n.group(4)) == OLD.get(type)[size ? 0 : 1]) {
                    line = n.group(1) + n.group(2) + ":" + n.group(3) + now.getInt(n.group(2)) + n.group(5);
                    bigger |= size;
                }
                out.add(line);
                if (size) {
                    out.add("    shapes: [" + String.join(", ", now.getStringList("shapes")) + "]");
                }
                continue;
            }
            out.add(line);
            Matcher rolls = ROLLS.matcher(line);
            if (now != null && bigger && rolls.matches()) { // more blocks, so fewer of them give something
                out.add(rolls.group(1) + "chance: " + now.getInt("loot." + loot + ".chance", 100));
            }
        }
        return String.join("\n", out);
    }
}
