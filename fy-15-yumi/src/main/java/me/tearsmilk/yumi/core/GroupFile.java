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
            boolean normal = id.equals(Group.DEFAULT);
            out.add(new Group(id, normal ? 0 : s.getInt("weight", 0), s.getString("display", key), s.getString("prefix", normal ? "" : "{display} &f"), s.getString("suffix", ""),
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
    public static final int VERSION = 2;
    private static final String VERSION_KEY = "groups-version";
    private static final String[] CHAOS = {"weight: 5", "display: \"<gradient:#B0BEC5:#546E7A>ᴄʜᴀᴏꜱ</gradient>\"", "prefix: \"{display} &f\"", "suffix: \"\"", "inherit: true",
        "parents: []", "permissions: []"};

    /**
     * A file of an older jar gets the groups that came later, once: version 2 brings chaos, below aura. A group of that
     * name the owner already has stays as it is. The version is written, so a group he deletes later does not come back.
     *
     * @return the same object when there is nothing to do
     */
    public static String upgrade(String text) throws InvalidConfigurationException {
        YamlConfiguration y = yaml(text);
        if (y.getInt(VERSION_KEY, 1) >= VERSION || y.getConfigurationSection(TOP) == null) {
            return text;
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String out = text.replace("\r\n", "\n");
        boolean has = false;
        for (String key : y.getConfigurationSection(TOP).getKeys(false)) {
            has |= key.equalsIgnoreCase("chaos");
        }
        if (!has) {
            java.util.regex.Matcher aura = java.util.regex.Pattern.compile("(?m)^([ \\t]+)aura:[ \\t]*(#.*)?$").matcher(out);
            if (aura.find()) {
                String in = aura.group(1);
                StringBuilder b = new StringBuilder(in).append("# Стартовая группа.\n").append(in).append("chaos:\n");
                for (String line : CHAOS) {
                    b.append(in).append(in).append(line).append('\n');
                }
                out = out.substring(0, aura.start()) + b.append('\n') + out.substring(aura.start());
            } else {
                for (String line : CHAOS) {
                    int at = line.indexOf(": ");
                    out = YamlText.set(out, line.substring(at + 2), TOP, "chaos", line.substring(0, at));
                }
            }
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
