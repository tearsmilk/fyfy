package me.tearsmilk.bossfy.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Brings the bosses of a new version into the bosses.yml and rewards.yml of an older one. A file nobody has touched is
 * replaced. In an edited one only the new theme and its bosses are written in, as text, so that comments and own values stay.
 * It happens once: what the owner takes out afterwards does not come back.
 */
public final class ContentUpgrade {

    private static final String VERSION = "config-version";
    private static final String MARK = "\n# Версия файла для обновлений плагина. Не менять.\n" + VERSION + ": 2\n";
    /** The theme that is new in version 2. */
    private static final String THEME = "pirates";
    /** SHA-256 of the files as they came with version 1. */
    private static final List<String> RELEASED = Collections.unmodifiableList(java.util.Arrays.asList(
            "3184a5b52e25203c8f8ac440eb353a12d13ed16f82d278ff59249a58cb00b58c",
            "162176f0e6bb9760dede1dabe0b155e56aaaf3fb1a452037388c940f7da07910"));

    /** The new text of the file. */
    public final String text;
    /** The owner has changed the file, his version is worth a copy. */
    public final boolean edited;
    /** What was written into it, for example "bosses.powder_monkey". */
    public final List<String> added;

    private ContentUpgrade(String text, boolean edited, List<String> added) {
        this.text = text;
        this.edited = edited;
        this.added = added;
    }

    /**
     * @param own     the file of the server
     * @param bundled the same file of this version
     * @return null when there is nothing to do
     * @throws InvalidConfigurationException when the file has a mistake; it is left alone until it is corrected
     */
    public static ContentUpgrade of(String own, String bundled) throws InvalidConfigurationException {
        YamlConfiguration mine = yaml(own);
        if (mine.contains(VERSION)) {
            return null;
        }
        if (RELEASED.contains(sha(own.replace("\r\n", "\n")))) {
            return new ContentUpgrade(bundled, false, Collections.emptyList());
        }
        YamlConfiguration fresh = yaml(bundled);
        YamlConfiguration wanted = yaml(own);
        List<String> added = new ArrayList<>();
        StringBuilder text = new StringBuilder(own);
        for (String section : new String[] {"themes", "bosses"}) {
            ConfigurationSection from = fresh.getConfigurationSection(section);
            if (from == null) {
                continue; // rewards.yml has no bosses
            }
            if (mine.get(section) != null && !mine.isConfigurationSection(section)) {
                return null; // the reader tells what is wrong with it
            }
            StringBuilder block = new StringBuilder();
            for (String id : from.getKeys(false)) {
                boolean news = section.equals("themes") ? id.equals(THEME) : THEME.equals(from.getString(id + ".theme"));
                if (news && !has(mine.getConfigurationSection(section), id)) {
                    block.append(block(bundled, section, id));
                    wanted.set(section + "." + id, from.get(id));
                    added.add(section + "." + id);
                }
            }
            if (block.length() > 0) {
                insert(text, section, block.toString());
            }
        }
        String eol = own.contains("\r\n") ? "\r\n" : "\n";
        text.append(text.length() == 0 || text.charAt(text.length() - 1) == '\n' ? "" : "\n").append(MARK);
        wanted.set(VERSION, 2);
        String next = text.toString().replace("\r\n", "\n").replace("\n", eol);
        if (!same(next, wanted)) { // written in some unusual way: the values count, not the comments
            next = wanted.saveToString();
        }
        return new ContentUpgrade(next, true, added);
    }

    private static boolean has(ConfigurationSection s, String id) {
        return s != null && s.getKeys(false).stream().anyMatch(k -> k.toLowerCase(Locale.ROOT).equals(id));
    }

    /** One entry of a section of our own file, from its line to the next entry. */
    private static String block(String bundled, String section, String id) {
        String[] lines = bundled.split("\n");
        int i = 0;
        while (!lines[i].equals(section + ":")) {
            i++;
        }
        while (!lines[i].startsWith("  " + id + ":")) {
            i++;
        }
        StringBuilder out = new StringBuilder(section.equals("bosses") ? "\n" : "").append(lines[i++]).append('\n');
        while (i < lines.length && lines[i].startsWith("    ")) {
            out.append(lines[i++]).append('\n');
        }
        return out.toString();
    }

    /** Behind the last line of the section, as deep as the owner writes; a missing section is written at the end. */
    private static void insert(StringBuilder text, String section, String block) {
        int at = -1;
        int indent = 2;
        int pos = 0;
        boolean inside = false;
        boolean first = true;
        while (pos < text.length()) {
            int end = text.indexOf("\n", pos);
            end = end < 0 ? text.length() : end + 1;
            String line = text.substring(pos, end);
            String plain = line.trim();
            if (!plain.isEmpty() && !plain.startsWith("#")) {
                int depth = line.length() - line.replaceFirst("^ +", "").length();
                if (depth == 0) {
                    if (inside) {
                        break;
                    }
                    inside = plain.matches("[\"']?" + section + "[\"']?\\s*:(\\s.*)?");
                } else if (inside && first) {
                    first = false;
                    indent = depth;
                }
                if (inside) {
                    at = end;
                }
            }
            pos = end;
        }
        String head = "";
        if (at < 0) {
            at = text.length();
            head = "\n" + section + ":\n";
        }
        String shift = String.join("", Collections.nCopies(indent, " "));
        String shifted = block.replaceAll("(?m)^ {2}", shift);
        text.insert(at, (at > 0 && text.charAt(at - 1) != '\n' ? "\n" : "") + head + shifted);
    }

    private static boolean same(String text, YamlConfiguration wanted) {
        try {
            return plain(yaml(text)).equals(plain(wanted));
        } catch (InvalidConfigurationException e) {
            return false;
        }
    }

    private static Object plain(Object o) {
        if (o instanceof ConfigurationSection) {
            o = ((ConfigurationSection) o).getValues(false);
        }
        if (o instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<?, ?>) o).forEach((k, v) -> out.put(String.valueOf(k), plain(v)));
            return out;
        }
        if (o instanceof List) {
            List<Object> out = new ArrayList<>();
            ((List<?>) o).forEach(v -> out.add(plain(v)));
            return out;
        }
        return o;
    }

    private static YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    private static String sha(String text) {
        try {
            StringBuilder out = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
