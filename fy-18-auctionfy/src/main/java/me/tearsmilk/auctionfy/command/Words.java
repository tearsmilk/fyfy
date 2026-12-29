package me.tearsmilk.auctionfy.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Names of things for /ah search: what matches and what TAB offers. No Bukkit.
 * Big and small letters are the same, and so are ё and е; colour codes do not count.
 */
public final class Words {

    private Words() {}

    /** Small letters, ё as е, one space between words, no colour codes. */
    public static String plain(String text) {
        if (text == null) {
            return "";
        }
        String s = text.replaceAll("(?i)[\u00a7&]#[0-9a-f]{6}", "").replaceAll("(?i)[\u00a7&]x([\u00a7&][0-9a-f]){6}", "").replaceAll("(?i)[\u00a7&][0-9a-fk-or]", "").replaceAll("<[^<>]{1,40}>", "");
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ").trim();
    }

    /**
     * Whether one of the names of a thing is what he looks for: every word he wrote is part of the same name
     * ("яйцо акс" finds "Яйцо призыва аксолотля"). Nothing written finds everything.
     */
    public static boolean matches(Collection<String> names, String query) {
        String q = plain(query);
        if (q.isEmpty()) {
            return true;
        }
        String[] parts = q.split(" ");
        for (String name : names) {
            String n = plain(name);
            boolean all = true;
            for (String p : parts) {
                if (!n.contains(p)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    /**
     * What TAB offers for the last word, when the words before it are already written: the rest of each name that begins
     * with them, the part he has written in his own letters. Names of several words come whole, so one TAB writes
     * "яйцо призыва аксолотля". Each once, whatever its letters.
     *
     * @param names  the names of what is on sale, as they are shown
     * @param typed  the words after "search"; the last one is the one being written, it may be empty
     */
    public static List<String> complete(Collection<String> names, String[] typed) {
        int at = Math.max(0, typed.length - 1);
        String last = typed.length == 0 ? "" : typed[at];
        String lastPlain = plain(last);
        Map<String, String> out = new LinkedHashMap<>();
        for (String name : names) {
            String[] w = name == null ? new String[0] : name.trim().split("\\s+");
            if (w.length <= at || w[0].isEmpty() || !plain(w[at]).startsWith(lastPlain)) {
                continue;
            }
            boolean same = true;
            for (int i = 0; i < at && same; i++) {
                same = plain(w[i]).equals(plain(typed[i]));
            }
            if (!same) {
                continue;
            }
            String rest = String.join(" ", Arrays.copyOfRange(w, at, w.length));
            String offer = last.length() <= rest.length() ? last + rest.substring(last.length()) : rest;
            out.putIfAbsent(plain(offer), offer);
        }
        List<String> list = new ArrayList<>(out.values());
        list.sort(String.CASE_INSENSITIVE_ORDER);
        return list;
    }

    /** Nicknames that begin with what he wrote. */
    public static List<String> starting(Collection<String> all, String typed) {
        String t = plain(typed);
        List<String> out = new ArrayList<>();
        for (String s : all) {
            if (plain(s).startsWith(t) && out.stream().noneMatch(s::equalsIgnoreCase)) {
                out.add(s);
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }
}
