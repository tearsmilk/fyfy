package me.tearsmilk.yumi.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Changes one setting in the text of a YAML file and leaves everything else as the owner wrote it: comments, order,
 * empty lines. The result is read again and compared, so a file is never damaged by a guess.
 */
public final class YamlText {

    private YamlText() {}

    /**
     * @param path  keys from the outside in
     * @param value as it stands behind the key: 5, "text", {price: 1-2}; null = delete the setting
     * @return the new text, or null when this cannot be done in place
     */
    public static String set(String text, String value, String... path) {
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        int from = 0;
        int to = lines.size();
        int indent = 0;
        for (int depth = 0; depth < path.length; depth++) {
            int at = find(lines, from, to, indent, path[depth]);
            boolean last = depth == path.length - 1;
            if (at < 0) {
                if (value == null) {
                    return text;
                }
                StringBuilder add = new StringBuilder();
                List<String> more = new ArrayList<>();
                for (int d = depth; d < path.length; d++) {
                    add.setLength(0);
                    for (int i = 0; i < indent + 2 * (d - depth); i++) {
                        add.append(' ');
                    }
                    more.add(add.append(key(path[d])).append(':').append(d == path.length - 1 ? " " + value : "").toString());
                }
                int end = to;
                while (end > from && note(lines.get(end - 1))) {
                    end--;
                }
                lines.addAll(end, more);
                return checked(text, String.join("\n", lines), value, path);
            }
            int end = end(lines, at, to, indent);
            if (last) {
                String old = lines.get(at);
                for (int i = end - 1; i > at; i--) {
                    lines.remove(i);
                }
                if (value == null) {
                    lines.remove(at);
                } else {
                    String behind = old.substring(old.indexOf(':', keyEnd(old)) + 1);
                    lines.set(at, old.substring(0, old.length() - behind.length()) + " " + value + (end == at + 1 ? comment(behind) : ""));
                }
                return checked(text, String.join("\n", lines), value, path);
            }
            String rest = lines.get(at).substring(lines.get(at).indexOf(':', keyEnd(lines.get(at))) + 1);
            String inline = rest.substring(0, rest.length() - comment(rest).length()).trim();
            if (inline.equals("{}")) {
                lines.set(at, lines.get(at).replaceFirst("\\{\\s*}", "").replaceAll("\\s+$", ""));
            } else if (!inline.isEmpty()) {
                return null;
            }
            from = at + 1;
            to = end;
            int inner = indent + 2;
            for (int i = from; i < to; i++) {
                if (!note(lines.get(i))) {
                    inner = indent(lines.get(i));
                    break;
                }
            }
            indent = inner;
        }
        return null;
    }

    /**
     * One entry of a list goes and another one comes, the rest and its comments stay.
     *
     * @param remove as it is read, null = none
     * @param add    as it stands behind the dash, null = none
     * @return null when the list is not written with a dash and a line for each entry
     */
    public static String entry(String text, String remove, String add, String... path) {
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        int from = 0;
        int to = lines.size();
        int indent = 0;
        for (String key : path) {
            int at = find(lines, from, to, indent, key);
            if (at < 0) {
                return null;
            }
            String rest = lines.get(at).substring(lines.get(at).indexOf(':', keyEnd(lines.get(at))) + 1);
            if (!rest.substring(0, rest.length() - comment(rest).length()).trim().isEmpty()) {
                return null;
            }
            to = end(lines, at, to, indent);
            from = at + 1;
            for (int i = from; i < to; i++) {
                if (!note(lines.get(i))) {
                    indent = indent(lines.get(i));
                    break;
                }
            }
        }
        String at = String.join("\n", path);
        try {
            List<String> want = new ArrayList<>(parse(text).getStringList(at));
            for (int i = to - 1; i >= from; i--) {
                String line = lines.get(i).trim();
                if (note(line)) {
                    continue;
                }
                List<String> one = line.startsWith("-") && indent(lines.get(i)) == indent ? parse("v:\n" + line).getStringList("v") : new ArrayList<>();
                if (one.size() != 1) {
                    return null;
                }
                if (one.get(0).equals(remove)) {
                    lines.remove(i);
                    to--;
                }
            }
            want.removeIf(w -> w.equals(remove));
            if (add != null) {
                StringBuilder line = new StringBuilder();
                for (int i = 0; i < indent; i++) {
                    line.append(' ');
                }
                lines.add(to, line.append("- ").append(add).toString());
                want.add(parse("v: " + add).getString("v"));
            }
            String after = String.join("\n", lines);
            YamlConfiguration before = parse(text);
            YamlConfiguration is = parse(after);
            if (want.isEmpty() || !is.getStringList(at).equals(want)) {
                return null;
            }
            before.set(at, null);
            is.set(at, null);
            return plain(before).equals(plain(is)) ? after : null;
        } catch (InvalidConfigurationException e) {
            return null;
        }
    }

    private static String key(String key) {
        return key.matches("[A-Za-z][A-Za-z0-9_-]*") && !key.matches("(?i)y|n|yes|no|on|off|true|false|null") ? key : "'" + key.replace("'", "''") + "'";
    }

    /** Where the key of this line ends: a quoted one may hold a colon. */
    private static int keyEnd(String line) {
        int i = indent(line);
        char c = i < line.length() ? line.charAt(i) : ' ';
        return c == '"' || c == '\'' ? Math.max(i, line.indexOf(c, i + 1)) : i;
    }

    private static int find(List<String> lines, int from, int to, int indent, String key) {
        Pattern p = Pattern.compile("(?:" + Pattern.quote(key) + "|'" + Pattern.quote(key) + "'|\"" + Pattern.quote(key) + "\")\\s*:(?:\\s.*)?");
        for (int i = from; i < to; i++) {
            String line = lines.get(i).replace("\r", "");
            if (!note(line) && indent(line) == indent && p.matcher(line.substring(indent)).matches()) {
                return i;
            }
        }
        return -1;
    }

    /** The first line that does not belong to the key any more. Comments and empty lines at the end belong to what follows. */
    private static int end(List<String> lines, int at, int to, int indent) {
        int end = at + 1;
        for (int i = at + 1; i < to; i++) {
            String line = lines.get(i);
            if (note(line)) {
                continue;
            }
            if (indent(line) < indent || indent(line) == indent && !line.trim().startsWith("-")) {
                break;
            }
            end = i + 1;
        }
        return end;
    }

    private static boolean note(String line) {
        return line.trim().isEmpty() || line.trim().startsWith("#");
    }

    private static int indent(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    /** " # words" at the end of a line, or an empty text. */
    private static String comment(String behind) {
        char quote = 0;
        for (int i = 0; i < behind.length(); i++) {
            char c = behind.charAt(i);
            if (quote == '"' && c == '\\') {
                i++; // the next one belongs to the text
            } else if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#' && i > 0 && Character.isWhitespace(behind.charAt(i - 1))) {
                int start = i;
                while (start > 0 && Character.isWhitespace(behind.charAt(start - 1))) {
                    start--;
                }
                return behind.substring(start);
            }
        }
        return "";
    }

    private static String checked(String before, String after, String value, String[] path) {
        try {
            YamlConfiguration want = parse(before);
            YamlConfiguration is = parse(after);
            String at = String.join("\n", path);
            Object now = is.get(at);
            want.set(at, null);
            put(want, at, value == null ? null : parse("v: " + value).get("v"));
            if (value == null ? now != null : now == null) {
                return null;
            }
            return plain(want).equals(plain(is)) ? after : null;
        } catch (InvalidConfigurationException e) {
            return null;
        }
    }

    private static YamlConfiguration parse(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\n');
        y.loadFromString(text);
        return y;
    }

    private static void put(YamlConfiguration into, String at, Object value) {
        if (value instanceof ConfigurationSection) {
            into.createSection(at);
            ((ConfigurationSection) value).getValues(false).forEach((k, v) -> put(into, at + "\n" + k, v));
        } else {
            into.set(at, value);
        }
    }

    /** Everything in it, without the order. */
    private static String plain(YamlConfiguration y) {
        List<String> out = new ArrayList<>();
        y.getValues(true).forEach((k, v) -> {
            if (!(v instanceof ConfigurationSection)) {
                out.add(k + "=" + v);
            }
        });
        out.sort(null);
        return out.toString();
    }
}
