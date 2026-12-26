package me.tearsmilk.startyfy.auth;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** What a password must look like. */
final class Rules {

    final int min;
    final int max;
    private final Set<String> banned = new HashSet<>();

    Rules(int min, int max, Collection<?> words) {
        this.min = Math.max(1, min);
        this.max = Math.max(this.min, Math.min(100, max));
        words.forEach(w -> banned.add(String.valueOf(w).toLowerCase(Locale.ROOT)));
    }

    /** @return the key of the text that says what is wrong, or null */
    String wrong(String name, String password) {
        String low = password.toLowerCase(Locale.ROOT);
        if (password.length() < min || password.length() > max) {
            return "auth.password-length";
        }
        if (low.equals(name.toLowerCase(Locale.ROOT)) || banned.contains(low) || password.chars().distinct().count() < 3) {
            return "auth.password-weak";
        }
        return null;
    }
}
