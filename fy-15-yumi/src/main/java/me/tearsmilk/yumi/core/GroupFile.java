package me.tearsmilk.yumi.core;

import me.tearsmilk.yumi.util.SafeFile;
import me.tearsmilk.yumi.util.YamlText;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** groups.yml. A change from the game touches only its own lines: what the owner wrote, and his comments, stay. */
public final class GroupFile {

    /** One change of the text. */
    public interface Change {
        /** @return null when it cannot be done in place */
        String on(String text) throws InvalidConfigurationException;
    }

    public static final class Read {
        public final Groups groups;
        public final List<String> problems;

        Read(Groups groups, List<String> problems) {
            this.groups = groups;
            this.problems = problems;
        }
    }

    private static final String TOP = "groups";
    private final File file;

    public GroupFile(File file) {
        this.file = file;
    }

    public String text() throws IOException, InvalidConfigurationException {
        byte[] now = SafeFile.read(file);
        if (now == null) {
            throw new IOException("there is no " + file.getName());
        }
        return SafeFile.text(now);
    }

    public void write(String text) throws IOException {
        SafeFile.write(file, text);
    }

    private static YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\n'); // names with a dot in them
        y.loadFromString(text);
        return y;
    }

    /** What is wrong with one group does not touch the others; a file that is no YAML at all is not taken. */
    public static Read parse(String text, Function<String, Map<String, Boolean>> children) throws InvalidConfigurationException {
        ConfigurationSection all = yaml(text).getConfigurationSection(TOP);
        if (all == null) {
            throw new InvalidConfigurationException("there is no \"groups:\" in it");
        }
        List<Group> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (String key : all.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            ConfigurationSection s = all.getConfigurationSection(key);
            if (s == null || !Group.validId(id) || out.stream().anyMatch(g -> g.id.equals(id))) {
                problems.add(key + ": " + (s == null ? "it has no settings" : "this name cannot be used (a-z, 0-9, _ and -, not a word of the commands, every name once)"));
                continue;
            }
            Map<String, Boolean> nodes = new LinkedHashMap<>();
            for (String raw : s.getStringList("permissions")) {
                String node = bare(raw);
                if (Nodes.valid(node)) {
                    nodes.put(node, !raw.trim().startsWith("-"));
                } else {
                    problems.add(key + ": \"" + raw + "\" is not a permission");
                }
            }
            if (s.contains("permissions") && !s.isList("permissions")) {
                problems.add(key + ": permissions has to be a list, a line with a dash for each");
            }
            if (s.contains("weight") && !s.isInt("weight")) {
                problems.add(key + ": weight is not a whole number, 0 is used");
            }
            List<String> parents = new ArrayList<>();
            s.getStringList("parents").forEach(p -> parents.add(p.toLowerCase(Locale.ROOT)));
            if (s.contains("tab") && !s.isInt("tab")) {
                problems.add(key + ": tab is not a whole number, the weight is used");
            }
            boolean normal = id.equals(Group.DEFAULT);
            int weight = normal ? 0 : s.getInt("weight", 0);
            out.add(new Group(id, weight, normal ? 0 : s.isInt("tab") ? s.getInt("tab") : weight, s.getString("display", key), s.getString("prefix", normal ? "" : "{display} &f"), s.getString("suffix", ""),
                    s.getBoolean("inherit", !normal), parents, Nodes.of(nodes).with(children)));
        }
        for (Group g : out) {
            g.parents.stream().filter(p -> out.stream().noneMatch(o -> o.id.equals(p))).forEach(p -> problems.add(g.id + ": there is no group " + p + " (parents)"));
        }
        return new Read(new Groups(out), problems);
    }

    /** "- Some.Node" is some.node, forbidden. */
    private static String bare(String raw) {
        String node = raw.trim().toLowerCase(Locale.ROOT);
        return node.startsWith("-") ? node.substring(1).trim() : node;
    }

    // ---------------------------------------------------------------- upgrade

    /** The version of the groups of the jar; a file without the key is of version 1. */
    public static final int VERSION = 3;
    private static final String VERSION_KEY = "groups-version";
    private static final String[] CHAOS = {"weight: 5", "display: \"<gradient:#B0BEC5:#546E7A>ᴄʜᴀᴏꜱ</gradient>\"", "prefix: \"{display} &f\"", "suffix: \"\"", "inherit: true",
        "parents: []", "permissions: []"};
    private static final String[] WIPE = {"weight: 15", "display: \"<gradient:#FFE082:#FF8F00>ᴡɪᴘᴇ</gradient>\"", "prefix: \"{display} &f\"", "suffix: \"\"", "inherit: true",
        "parents: []", "permissions: []"};
    private static final String[] QWERTY = {"weight: 100", "tab: 55", "display: \"<gradient:#E8ECF1:#9AA4B2>ǫᴡᴇʀᴛʏ</gradient>\"", "prefix: \"{display} &f\"", "suffix: \"\"",
        "inherit: false", "parents: []", "permissions: []"};

    /**
     * A file of an older jar gets the groups that came later, once: version 2 brings chaos, below aura; version 3 brings
     * wipe, below holly, and qwerty at the end. A group of that name the owner already has stays as it is. The version is
     * written, so a group he deletes later does not come back.
     *
     * @return the same object when there is nothing to do
     */
    public static String upgrade(String text) throws InvalidConfigurationException {
        YamlConfiguration y = yaml(text);
        int version = y.getInt(VERSION_KEY, 1);
        if (version >= VERSION || y.getConfigurationSection(TOP) == null) {
            return text;
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String out = text.replace("\r\n", "\n");
        if (version < 2) {
            out = add(y, out, "chaos", "Стартовая группа.", CHAOS, "aura");
        }
        if (version < 3) {
            String weight = "#   weight       вес: чем больше, тем выше группа. Игроку показывается самая высокая из его групп\n";
            if (out.contains(weight) && !out.contains("\n#   tab ")) { // the help at the top, when it is the one of the jar
                out = out.replace(weight, weight + "#   tab          место в табе (чем больше, тем выше); без него - как weight\n");
            }
            out = add(y, out, "wipe", "Вайп-донат: покупается только на вайп.", WIPE, "holly");
            out = add(y, out, "qwerty", "Донат за Штуковины: префикс выше всех, а в табе он между demon и succub (tab).", QWERTY, null);
        }
        java.util.regex.Matcher top = java.util.regex.Pattern.compile("(?m)^" + VERSION_KEY + ":.*$").matcher(out);
        if (top.find()) {
            out = out.substring(0, top.start()) + VERSION_KEY + ": " + VERSION + out.substring(top.end());
        } else {
            java.util.regex.Matcher groups = java.util.regex.Pattern.compile("(?m)^" + TOP + ":").matcher(out);
            String line = "# Версия файла: по ней Yumi добавляет новые группы один раз. Не меняй.\n" + VERSION_KEY + ": " + VERSION + "\n\n";
            out = groups.find() ? out.substring(0, groups.start()) + line + out.substring(groups.start()) : out + "\n" + line;
        }
        yaml(out); // it must still be read
        return nl.equals("\n") ? out : out.replace("\n", nl);
    }

    /** @param before the group it goes above, null = after the last group */
    private static String add(YamlConfiguration y, String out, String id, String comment, String[] lines, String before) throws InvalidConfigurationException {
        for (String key : y.getConfigurationSection(TOP).getKeys(false)) {
            if (key.equalsIgnoreCase(id)) {
                return out;
            }
        }
        java.util.regex.Matcher first = java.util.regex.Pattern.compile("(?m)^([ \\t]+)[A-Za-z0-9_-]+:[ \\t]*(#.*)?$").matcher(out.substring(Math.max(0, out.indexOf("\n" + TOP + ":"))));
        String in = first.find() ? first.group(1) : "  ";
        StringBuilder b = new StringBuilder(in).append("# ").append(comment).append('\n').append(in).append(id).append(":\n");
        for (String line : lines) {
            b.append(in).append(in).append(line).append('\n');
        }
        if (before != null) {
            java.util.regex.Matcher at = java.util.regex.Pattern.compile("(?m)^" + java.util.regex.Pattern.quote(in) + before + ":[ \\t]*(#.*)?$").matcher(out);
            if (at.find()) {
                return out.substring(0, at.start()) + b.append('\n') + out.substring(at.start());
            }
        }
        boolean last = !java.util.regex.Pattern.compile("(?m)^" + TOP + ":[\\s\\S]*\\n[A-Za-z]").matcher(out).find(); // nothing else comes after the groups
        if (last) {
            return (out.endsWith("\n") ? out : out + "\n") + "\n" + b;
        }
        for (String line : lines) {
            int at = line.indexOf(": ");
            out = YamlText.set(out, line.substring(at + 2), TOP, id, line.substring(0, at));
        }
        return out;
    }

    // ---------------------------------------------------------------- changes

    /** @param value as it stands behind the key, null = delete */
    public static Change set(String group, String key, String value) {
        return text -> YamlText.set(text, value, TOP, spelled(text, group), key);
    }

    public static Change delete(String group) {
        return text -> YamlText.set(text, null, TOP, spelled(text, group));
    }

    /** @param value null = the group says nothing about it any more */
    public static Change node(String group, String node, Boolean value) {
        return text -> {
            String id = spelled(text, group);
            List<String> now = new ArrayList<>(yaml(text).getStringList(TOP + "\n" + id + "\npermissions"));
            List<String> gone = new ArrayList<>(now);
            gone.removeIf(raw -> !bare(raw).equals(node));
            String add = value == null ? null : (value ? "" : "-") + node;
            if (gone.size() <= 1) {
                String one = YamlText.entry(text, gone.isEmpty() ? null : gone.get(0), add == null ? null : quote(add), TOP, id, "permissions");
                if (one != null) {
                    return one;
                }
            }
            now.removeAll(gone);
            if (add != null) {
                now.add(add);
            }
            return YamlText.set(text, list(now), TOP, id, "permissions");
        };
    }

    /** The name of the group as the owner writes it. */
    private static String spelled(String text, String group) throws InvalidConfigurationException {
        ConfigurationSection all = yaml(text).getConfigurationSection(TOP);
        if (all != null) {
            for (String key : all.getKeys(false)) {
                if (key.equalsIgnoreCase(group)) {
                    return key;
                }
            }
        }
        return group;
    }

    public static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** As it stands behind a key, a line for each. */
    public static String list(List<String> all) {
        if (all.isEmpty()) {
            return "[]";
        }
        StringBuilder b = new StringBuilder();
        all.forEach(one -> b.append("\n      - ").append(quote(one)));
        return b.toString();
    }
}
