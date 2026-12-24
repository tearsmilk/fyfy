package me.tearsmilk.buyerfy.util;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Brings files of an older plugin version up to date. Works on the text, so comments
 * stay, and touches only lines the owner has not changed.
 */
public final class FileUpdates {

    private static final String VERSION = "texts-version: ";

    private FileUpdates() {
    }

    /**
     * @param changes blocks that start with "@version" and hold pairs of lines: "-old" and "+new"
     *                (an empty new line removes the old one). Only blocks newer than the file are used.
     */
    public static boolean texts(File file, InputStream changes) throws IOException {
        if (changes == null) {
            return false;
        }
        int have = YamlConfiguration.loadConfiguration(file).getInt("texts-version", 1);
        TreeMap<Integer, Map<String, String>> steps = new TreeMap<>();
        Map<String, String> step = new HashMap<>();
        String old = null;
        for (String line : read(changes)) {
            if (line.startsWith("@")) {
                step = steps.computeIfAbsent(Integer.parseInt(line.substring(1).trim()), k -> new HashMap<>());
            } else if (line.startsWith("-")) {
                old = line.substring(1);
            } else if (line.startsWith("+") && old != null) {
                step.put(old, line.substring(1));
            }
        }
        if (steps.isEmpty() || steps.lastKey() <= have) {
            return false;
        }
        List<String> out = new ArrayList<>();
        out.add(VERSION + steps.lastKey());
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            String text = line.trim();
            if (line.startsWith(VERSION)) {
                continue;
            }
            String now = text;
            for (Map<String, String> next : steps.tailMap(have, false).values()) {
                now = next.getOrDefault(now, now);
            }
            if (now.equals(text)) {
                out.add(line);
            } else if (!now.isEmpty()) {
                out.add(line.substring(0, line.indexOf(text)) + now);
            }
        }
        write(file, out);
        return true;
    }

    /** Append a section the file does not have yet, with the comment above it. */
    public static boolean section(File file, String key, InputStream bundled) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            return false; // has a typo; it is reported when the file is loaded
        }
        if (bundled == null || yaml.contains(key)) {
            return false;
        }
        List<String> source = read(bundled);
        int start = source.indexOf(key + ":");
        int end = start + 1;
        while (start > 0 && source.get(start - 1).startsWith("#")) {
            start--;
        }
        while (end < source.size() && (source.get(end).isEmpty() || source.get(end).startsWith(" "))) {
            end++;
        }
        List<String> out = new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        out.add("");
        out.addAll(source.subList(start, end));
        write(file, out);
        return true;
    }

    private static List<String> read(InputStream in) throws IOException {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                out.add(line);
            }
        }
        return out;
    }

    private static void write(File file, List<String> lines) throws IOException {
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        Files.write(temp.toPath(), lines, StandardCharsets.UTF_8);
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
