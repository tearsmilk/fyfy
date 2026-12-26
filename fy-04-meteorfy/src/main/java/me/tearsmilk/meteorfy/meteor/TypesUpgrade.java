package me.tearsmilk.meteorfy.meteor;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Brings a types.yml of an earlier release up to date line by line, so that comments and
 * everything the owner changed stay. Only values that are still the old defaults are replaced.
 */
public final class TypesUpgrade {

    public static final int VERSION = 3;

    private static final Pattern TYPE = Pattern.compile("^ {2}([A-Za-z0-9_-]+):\\s*(#.*)?$");
    private static final Pattern NUMBER = Pattern.compile("^( {4})(size|duration):(\\s*)(\\d+)(.*)$");
    private static final Pattern LOOT = Pattern.compile("^ {6}(shell|core):\\s*(#.*)?$");
    private static final Pattern ROLLS = Pattern.compile("^( {8})rolls:.*$");
    private static final Pattern CHANCE = Pattern.compile("^( {8}chance:\\s*)(\\d+)(\\s*(?:#.*)?)$");
    private static final Map<String, int[]> OLD = new HashMap<>(); // size, duration
    private static final Map<String, int[]> SECOND = new HashMap<>(); // size, chance of the shell, chance of the core

    static {
        Object[][] all = {{"stone", 2, 240}, {"iron", 3, 300}, {"copper", 3, 300}, {"gold", 3, 300}, {"ice", 3, 300}, {"redstone", 3, 300},
                {"magma", 4, 360}, {"crystal", 4, 360}, {"emerald", 3, 360}, {"diamond", 4, 420}, {"ender", 4, 420},
                {"netherite", 4, 480}, {"star", 5, 480}};
        for (Object[] t : all) {
            OLD.put((String) t[0], new int[] {(Integer) t[1], (Integer) t[2]});
        }
        Object[][] second = {{"stone", 4, 35, 15}, {"iron", 5, 45, 32}, {"copper", 5, 45, 26}, {"gold", 5, 40, 27},
                {"ice", 5, 95, 53}, {"redstone", 5, 45, 34}, {"magma", 6, 65, 45}, {"crystal", 6, 100, 60},
                {"emerald", 5, 45, 35}, {"diamond", 6, 70, 47}, {"ender", 7, 65, 45}, {"netherite", 7, 40, 25},
                {"star", 8, 70, 28}};
        for (Object[] t : second) {
            SECOND.put((String) t[0], new int[] {(Integer) t[1], (Integer) t[2], (Integer) t[3]});
        }
    }

    private TypesUpgrade() {}

    /**
     * @param version of the text
     * @param bundled the "types" section of the bundled file
     */
    public static String upgrade(String text, int version, ConfigurationSection bundled) {
        return version >= 2 ? second(text, bundled) : first(text, bundled);
    }

    private static String crumble(ConfigurationSection type) {
        return "    crumble: " + type.getInt("crumble");
    }

    /** The second release had smaller meteorites and nothing fell off by itself. A type with its own size stays as it is. */
    private static String second(String text, ConfigurationSection bundled) {
        List<String> out = new ArrayList<>();
        String type = "";
        String loot = "";
        boolean bigger = false;
        for (String line : text.split("\r?\n", -1)) {
            Matcher m = TYPE.matcher(line);
            if (m.matches()) {
                type = m.group(1).toLowerCase(java.util.Locale.ROOT);
                loot = "";
                bigger = false;
            }
            Matcher part = LOOT.matcher(line);
            if (part.matches()) {
                loot = part.group(1);
            }
            if (line.matches("version:\\s*2\\s*(#.*)?")) {
                out.add("# crumble: сколько соседних блоков откалывается вместе с выкопанным (не указано = 0), добыча идёт только за выкопанный");
                line = "version: " + VERSION;
            } else if (line.startsWith("#")) {
                line = line.replace("половина размера в блоках, 1-10", "половина размера в блоках, 1-" + Form.MAX_SIZE)
                        .replace("# size: теперь до 10.", "# size: теперь до " + Form.MAX_SIZE + ".");
            }
            int[] old = SECOND.get(type);
            ConfigurationSection now = old == null ? null : bundled.getConfigurationSection(type);
            Matcher n = NUMBER.matcher(line);
            Matcher c = CHANCE.matcher(line);
            if (now != null && n.matches() && n.group(2).equals("size") && Integer.parseInt(n.group(4)) == old[0]) {
                bigger = true;
                out.add(n.group(1) + "size:" + n.group(3) + now.getInt("size") + n.group(5));
                out.add(crumble(now));
                continue;
            }
            if (bigger && !loot.isEmpty() && c.matches() && Integer.parseInt(c.group(2)) == old[loot.equals("shell") ? 1 : 2]) {
                line = c.group(1) + now.getInt("loot." + loot + ".chance") + c.group(3);
            }
            out.add(line);
        }
        return String.join("\n", out);
    }

    private static String first(String text, ConfigurationSection bundled) {
        List<String> out = new ArrayList<>();
        String type = "";
        String loot = "";
        boolean bigger = false;
        for (String line : text.split("\r?\n", -1)) {
            Matcher m = TYPE.matcher(line);
            if (line.startsWith("types:")) {
                out.add("# shapes: форма, при каждом падении выбирается одна из списка. Есть: " + String.join(", ", Form.SHAPES));
                out.add("# size: теперь до " + Form.MAX_SIZE + ". chance в loot.shell и loot.core: сколько процентов блоков вообще что-то дают");
                out.add("# crumble: сколько соседних блоков откалывается вместе с выкопанным (не указано = 0), добыча идёт только за выкопанный");
                out.add("version: " + VERSION);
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
                if (size && bigger) {
                    out.add(crumble(now));
                }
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
