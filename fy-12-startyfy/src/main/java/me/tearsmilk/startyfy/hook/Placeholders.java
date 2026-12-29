package me.tearsmilk.startyfy.hook;

import org.bukkit.OfflinePlayer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/** %startyfy_WORD_rest% : every module answers for its own word. */
public final class Placeholders {

    /** Words of the modules: empty, not the raw name, while the module is off. */
    private static final java.util.List<String> OURS = java.util.Arrays.asList("auth", "base", "chat", "claim", "premium", "rubies", "amethysts", "stats", "top", "rank");

    private final Map<String, BiFunction<OfflinePlayer, String, String>> words = new ConcurrentHashMap<>();

    public Placeholders() {
        // {clan_tag}, {clan_name}, ... from ClanFy; "" without it or without a clan
        add("clan", (p, rest) -> !Clans.WORDS.contains(rest) ? null : p == null ? "" : Clans.value(p.getUniqueId(), rest));
        // {credits} from Systematic; "0" without it
        // {title}, {title_after}, {title_before} from Systematic; "" without it or without a title
        add("title", (p, rest) -> {
            String word = rest.isEmpty() ? "title" : "title_" + rest;
            return !Titles.WORDS.contains(word) ? null : Titles.word(word, p == null ? "" : Titles.value(p.getUniqueId()));
        });
        add("credits", (p, rest) -> !rest.isEmpty() ? null : p == null ? "0" : Credits.value(p.getUniqueId()));
    }

    /** @param answer gets the player (may be null) and what follows "WORD_" (may be empty); null = unknown. Any thread, must be fast. */
    public void add(String word, BiFunction<OfflinePlayer, String, String> answer) {
        words.put(word, answer);
    }

    public String get(OfflinePlayer player, String params) {
        int split = params.indexOf('_');
        String word = split < 0 ? params : params.substring(0, split);
        BiFunction<OfflinePlayer, String, String> f = words.get(word);
        return f == null ? OURS.contains(word) ? "" : null : f.apply(player, split < 0 ? "" : params.substring(split + 1));
    }
}
