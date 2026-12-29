package me.tearsmilk.clanfy.core;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Questions that wait for a yes, at most one for each player. A button carries the token of its question, so it works for
 * this question only, and once. Times are milliseconds. Main thread. No Bukkit.
 *
 * @param <T> what is asked
 */
public final class Pending<T> {

    private record Question<T>(String token, T what, long until) {}

    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Question<T>> open = new HashMap<>();

    /** The one before it does not count any more. @return the token */
    public String ask(UUID who, T what, long until) {
        String token = Long.toString(random.nextLong() >>> 1, 36);
        open.put(who, new Question<>(token, what, until));
        return token;
    }

    /** It is answered. @return null when this is not his question, or it is over */
    public T take(UUID who, String token, long now) {
        Question<T> q = open.get(who);
        if (q == null || !q.token.equals(token) || q.until <= now) {
            return null;
        }
        open.remove(who);
        return q.what;
    }

    /** Whatever he is asked, he does not want it. @return whether there was something */
    public boolean cancel(UUID who, long now) {
        Question<T> q = open.remove(who);
        return q != null && q.until > now;
    }

    /** Those whose time has run out. They are forgotten with this. */
    public List<UUID> late(long now) {
        List<UUID> out = open.entrySet().stream().filter(e -> e.getValue().until <= now).map(Map.Entry::getKey).toList();
        out.forEach(open::remove);
        return out;
    }

    /** What is still open, to ask it again. */
    public Map<UUID, T> all() {
        Map<UUID, T> out = new HashMap<>();
        open.forEach((k, q) -> out.put(k, q.what));
        return out;
    }

    /** Null when he is asked nothing. */
    public String token(UUID who) {
        Question<T> q = open.get(who);
        return q == null ? null : q.token;
    }

    public void forget(UUID who) {
        open.remove(who);
    }
}
