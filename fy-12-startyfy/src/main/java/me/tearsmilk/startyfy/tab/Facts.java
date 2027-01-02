package me.tearsmilk.startyfy.tab;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.motd.MotdModule;
import me.tearsmilk.startyfy.util.Numbers;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The numbers about a player for {words} in the tab and on the board. Only what the texts use is worked out. */
final class Facts {

    private static final List<String> WORDS = Arrays.asList("kills", "deaths", "balance", "playtime", "homes", "claims", "x", "y", "z", "date", "time", "tps", "max");
    /** Words that %startyfy_...% knows as well. */
    private static final Pattern SHARED = Pattern.compile("\\{(rubies|amethysts|credits|title(?:_after|_before)?|(?:top|rank|stats|eco|clan)_[a-z0-9_]+)}");
    private static final Method TPS = method("getTPS");
    private static final Method REGION_TPS = method("getRegionTPS", Location.class);

    private final StartyFyPlugin plugin;
    private final Set<String> used;
    private final String separator;
    private final String[] units;
    private final DateTimeFormatter date;
    private final DateTimeFormatter time;

    /** @param texts everything that is shown. @throws IllegalArgumentException when a format of the date is none */
    Facts(StartyFyPlugin plugin, Collection<String> texts, String separator, String[] units, String date, String time) {
        this.plugin = plugin;
        this.used = used(texts);
        this.separator = separator;
        this.units = units;
        this.date = DateTimeFormatter.ofPattern(date);
        this.time = DateTimeFormatter.ofPattern(time);
    }

    private static Method method(String name, Class<?>... types) {
        try {
            return Bukkit.class.getMethod(name, types);
        } catch (NoSuchMethodException e) {
            return null; // Spigot has none, only Folia knows regions
        }
    }

    static Set<String> used(Collection<String> texts) {
        Set<String> out = new LinkedHashSet<>();
        for (String word : WORDS) {
            if (texts.stream().anyMatch(t -> t != null && t.contains("{" + word + "}"))) {
                out.add(word);
            }
        }
        for (String t : texts) {
            Matcher m = SHARED.matcher(t == null ? "" : t);
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** Word, value, word, value. On the thread of the player. @param told remembers what is not cheap */
    List<String> of(Player p, TabModule.Told told) {
        List<String> out = new ArrayList<>();
        for (String word : used) {
            out.add(word);
            out.add(value(p, word, told));
        }
        return out;
    }

    private String value(Player p, String word, TabModule.Told told) {
        if (!WORDS.contains(word)) {
            String v = plugin.placeholders().get(p, word);
            return v == null ? "{" + word + "}" : v;
        }
        switch (word) {
            case "kills":
                return Numbers.of(p.getStatistic(Statistic.PLAYER_KILLS), separator);
            case "deaths":
                return Numbers.of(p.getStatistic(Statistic.DEATHS), separator);
            case "playtime":
                return Numbers.played(p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L, units); // the name is wrong, it counts ticks
            case "balance": {
                Economy e = plugin.economy().resolve(null);
                double has = e == null ? 0 : e.balance(p);
                return Double.isNaN(has) ? "-" : Numbers.of((long) Math.floor(has), separator);
            }
            case "homes":
                return count(plugin.placeholders().get(p, "base_homes"));
            case "claims":
                if (told.claims == null || System.nanoTime() - told.claimsAt > 5_000_000_000L) { // it looks through all of them
                    told.claims = count(plugin.placeholders().get(p, "claim_count"));
                    told.claimsAt = System.nanoTime();
                }
                return told.claims;
            case "x":
                return String.valueOf(p.getLocation().getBlockX());
            case "y":
                return String.valueOf(p.getLocation().getBlockY());
            case "z":
                return String.valueOf(p.getLocation().getBlockZ());
            case "date":
                return now(date);
            case "time":
                return now(time);
            case "tps":
                return tps(p);
            default: {
                Module motd = plugin.modules().get("motd");
                return String.valueOf(motd instanceof MotdModule && motd.on() ? ((MotdModule) motd).shownMax() : Bukkit.getMaxPlayers());
            }
        }
    }

    private static String now(DateTimeFormatter format) {
        try {
            return format.format(LocalDateTime.now());
        } catch (DateTimeException e) { // for example a time zone in it
            return "-";
        }
    }

    /** The part of the plugin is off or does not know. */
    private static String count(String text) {
        return text == null || text.isEmpty() ? "0" : text;
    }

    private static String tps(Player p) {
        try {
            double[] all = REGION_TPS != null ? (double[]) REGION_TPS.invoke(null, p.getLocation()) : TPS != null ? (double[]) TPS.invoke(null) : null;
            return all == null || all.length == 0 ? "-" : String.format(Locale.ROOT, "%.1f", Math.min(20, all[0]));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "-";
        }
    }
}
