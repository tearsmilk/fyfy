package me.tearsmilk.startyfy.auth;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.filter.AbstractFilter;

import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The server writes every command into its log. Lines with a password are left out of the console and of logs/latest.log. */
final class Redactor extends AbstractFilter {

    private static final Pattern ISSUED = Pattern.compile("(\\S{1,40}) issued server command: /\\s*(\\S+)(.*)", Pattern.DOTALL | Pattern.UNICODE_CHARACTER_CLASS);

    /** Whether a command (lower case, without the slash) carries a password. */
    private final Predicate<String> secret;
    /** Whether this player has not logged in yet: then anything he types may be one. */
    private final Predicate<String> outside;
    private volatile LoggerConfig root;

    Redactor(Predicate<String> secret, Predicate<String> outside) {
        this.secret = secret;
        this.outside = outside;
    }

    void install() {
        start();
        root = ((Logger) LogManager.getRootLogger()).getContext().getConfiguration().getRootLogger();
        root.addFilter(this);
    }

    void remove() {
        if (root != null) {
            root.removeFilter(this);
        }
    }

    @Override
    public Result filter(LogEvent event) {
        try {
            String text = event == null || event.getMessage() == null ? null : event.getMessage().getFormattedMessage();
            return text != null && hides(text) ? Result.DENY : Result.NEUTRAL;
        } catch (RuntimeException e) {
            return Result.NEUTRAL;
        }
    }

    boolean hides(String text) {
        if (!text.contains(" issued server command: /")) {
            return false;
        }
        Matcher m = ISSUED.matcher(text);
        if (!m.find()) {
            return false;
        }
        String word = m.group(2).toLowerCase(Locale.ROOT);
        return outside.test(m.group(1)) || secret.test(word) && !m.group(3).trim().isEmpty() || glued(word);
    }

    /** "/loginSecret": the space is missing, so the password is a part of the word. */
    private boolean glued(String word) {
        String w = word.substring(word.indexOf(':') + 1);
        for (int end = w.length() - 1; end >= 4; end--) {
            if (secret.test(w.substring(0, end))) {
                return !secret.test(word);
            }
        }
        return false;
    }
}
