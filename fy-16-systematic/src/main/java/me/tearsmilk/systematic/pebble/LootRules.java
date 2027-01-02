package me.tearsmilk.systematic.pebble;

import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How many pebbles lie in which chest of the game. Never changes. */
public final class LootRules {

    private record Rule(double chance, int from, int to) {}

    private static final String FOLDER = "chests/";
    private static final Pattern AMOUNT = Pattern.compile("(\\d{1,2})(?:-(\\d{1,2}))?");
    private final Map<String, Rule> rules = new HashMap<>();
    private final Rule other;

    /** @param loot table without "chests/" -> {chance: percent, amount: 1-3}; "other" = all that are not named */
    public LootRules(ConfigurationSection loot, List<String> problems) {
        if (loot != null) {
            for (String key : loot.getKeys(false)) {
                ConfigurationSection s = loot.getConfigurationSection(key);
                Matcher m = AMOUNT.matcher(s == null ? "" : String.valueOf(s.get("amount", "1")));
                double chance = s == null ? -1 : s.getDouble("chance", -1);
                int from = m.matches() ? Integer.parseInt(m.group(1)) : 0;
                int to = m.matches() && m.group(2) != null ? Integer.parseInt(m.group(2)) : from;
                if (chance < 0 || chance > 100 || from < 1 || to < from || to > 64) {
                    problems.add("loot, " + key + ": needs chance: 0 to 100 and amount: 3 or 1-5 (at most 64)");
                } else {
                    rules.put(key, new Rule(chance, from, to));
                }
            }
        }
        other = rules.getOrDefault("other", new Rule(0, 1, 1));
    }

    /** Whether it is a chest of the game at all. */
    public static boolean chest(String namespace, String path) {
        return namespace.equals("minecraft") && path.startsWith(FOLDER);
    }

    /** @return 0 = none this time */
    public int roll(String path, RandomGenerator random) {
        Rule r = rules.getOrDefault(path.substring(FOLDER.length()), other);
        return random.nextDouble() * 100 < r.chance ? random.nextInt(r.from, r.to + 1) : 0;
    }
}
