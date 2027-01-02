package me.tearsmilk.eventyfy;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * EventyFy was called VolcanoFy. At its first start it copies the folder of VolcanoFy; the old folder is never changed.
 * The copy is made beside and moved to its place at once, so a crash in between leaves nothing half done.
 */
final class Takeover {

    /** Files as VolcanoFy shipped them. Nobody has changed those: the new ones of EventyFy are better. SHA-256. */
    private static final Set<String> SHIPPED = new HashSet<>(Arrays.asList(
            "5d37045ed6ecc5bd19227ef561eb9e97a03f2ae2b353682ae83e3c445cea6451", // config.yml
            "7387fc64f3b32e932cb2ceaa8870e617c34d629876079a210c5216c03a163ca7", // loot.yml
            "77db43a7c8a8723b4411e6b6a933dc7959e6114e15dda0852aae06d0b93295b1", // menus.yml
            "462989d7d0a2e6dd7eb4f606fd1498f56e357480f2abc411612e41fcad19e73c", // messages_en_en.yml
            "3b54f27c04d78e06a3dcbfe671ab5766febb8c085b2aad0e27280cec7ee5bae3",
            "a2d5f57661687e06c5a5798468b66cb2d901517243d744b92bab701b103bd1e0", // messages_ru_ru.yml
            "be83d40982e10011b94f6763c17de8dfbac38cc4184740b32ae6f5452e21bcd3",
            "282fd924ec288197eca346cde59c9291347d8bac82be8f105b320e907e7465db")); // volcanoes.yml

    private final File folder;
    private final File old;
    private final Function<String, String> bundled;
    private final Logger logger;

    /** @param folder of EventyFy @param bundled text of a file in the jar, null when there is none */
    Takeover(File folder, Function<String, String> bundled, Logger logger) {
        this.folder = folder;
        this.old = new File(folder.getAbsoluteFile().getParentFile(), "VolcanoFy");
        this.bundled = bundled;
        this.logger = logger;
    }

    /** @return whether something was taken over */
    boolean run() throws IOException {
        String[] own = folder.list();
        if (!old.isDirectory() || own != null && own.length > 0) {
            return false;
        }
        File part = new File(folder.getAbsoluteFile().getParentFile(), "EventyFy.part");
        clear(part.toPath());
        copy(old.toPath(), part.toPath());
        List<String> kept = adapt(part);
        if (own != null) {
            Files.delete(folder.toPath()); // it is empty
        }
        try {
            Files.move(part.toPath(), folder.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(part.toPath(), folder.toPath());
        }
        logger.info("The data of VolcanoFy is taken over: players, rewards, money, points, items and settings. The old folder plugins/VolcanoFy is left as it is."
                + (kept.isEmpty() ? "" : " Files with your own changes: " + String.join(", ", kept)));
        return true;
    }

    /** Only our own leftover of an interrupted start. */
    private static void clear(Path part) throws IOException {
        if (!Files.exists(part)) {
            return;
        }
        List<Path> all;
        try (Stream<Path> s = Files.walk(part)) {
            all = s.collect(Collectors.toList());
        }
        Collections.reverse(all);
        for (Path p : all) {
            Files.delete(p);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        List<Path> all;
        try (Stream<Path> s = Files.walk(from)) {
            all = s.collect(Collectors.toList());
        }
        for (Path p : all) {
            Path target = to.resolve(from.relativize(p).toString());
            if (Files.isDirectory(p)) {
                Files.createDirectories(target);
            } else {
                Files.copy(p, target, StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
    }

    /** @return the settings files that keep changes of the owner */
    private List<String> adapt(File part) throws IOException {
        List<String> kept = new ArrayList<>();
        String[] names = part.list();
        Arrays.sort(names);
        for (String name : names) {
            boolean text = name.matches("messages_[a-z0-9_]+\\.yml");
            if (!text && !Arrays.asList("config.yml", "loot.yml", "menus.yml", "volcanoes.yml").contains(name)) {
                continue;
            }
            Path file = new File(part, name).toPath();
            byte[] content = Files.readAllBytes(file);
            if (SHIPPED.contains(hash(content))) {
                Files.delete(file); // the new one is put there by the start
                continue;
            }
            kept.add(name);
            String mine = new String(content, StandardCharsets.UTF_8);
            String next = name.equals("config.yml") ? add(name, mine, null) : name.equals("loot.yml") ? add(name, mine, "tables") : text ? prefix(mine) : mine;
            if (!next.equals(mine)) {
                Files.write(file, next.getBytes(StandardCharsets.UTF_8));
            }
        }
        return kept;
    }

    static String hash(byte[] content) {
        try {
            StringBuilder out = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(content)) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has it
        }
    }

    /** The line everybody knows from the volcanoes stays with them; the other events have their own. */
    private static String prefix(String mine) {
        YamlConfiguration y = yaml(mine);
        String prefix = y == null ? null : y.getString("prefix");
        if (prefix == null || y.contains("prefixes")) {
            return mine;
        }
        YamlConfiguration more = new YamlConfiguration();
        more.set("prefixes.volcano", prefix);
        String next = end(mine) + more.saveToString();
        return same(y, yaml(next)) ? next : mine;
    }

    // ---- new settings in the file of the owner -------------------------------------------

    /**
     * Add the blocks that the bundled file has and the owner's has not, with their comments; nothing else changes.
     *
     * @param parent null: blocks of the first level, otherwise the block they are in
     */
    private String add(String name, String mine, String parent) {
        String theirs = bundled.apply(name);
        YamlConfiguration have = yaml(mine);
        YamlConfiguration want = theirs == null ? null : yaml(theirs);
        if (have == null || want == null) {
            return mine; // a mistake in it is told when the plugin reads it
        }
        ConfigurationSection to = parent == null ? have : have.getConfigurationSection(parent);
        ConfigurationSection from = parent == null ? want : want.getConfigurationSection(parent);
        List<String> missing = new ArrayList<>(from.getKeys(false));
        if (to != null) {
            missing.removeAll(to.getKeys(false));
        }
        if (missing.isEmpty()) {
            return mine;
        }
        String next = to == null ? null : insert(mine, theirs, parent, missing);
        YamlConfiguration check = next == null ? null : yaml(next);
        if (check == null || !same(have, check) || !missing.stream().allMatch(k -> check.contains(parent == null ? k : parent + "." + k))) {
            logger.warning(name + ": could not add the new blocks " + missing + (parent == null ? "" : " of '" + parent + ":'")
                    + " to your file by itself. Copy them from the " + name + " inside the jar.");
            return mine;
        }
        return next;
    }

    static String insert(String mine, String theirs, String parent, List<String> missing) {
        List<String> own = new ArrayList<>(Arrays.asList(mine.replace("\r\n", "\n").split("\n", -1)));
        List<String> all = Arrays.asList(theirs.replace("\r\n", "\n").split("\n", -1));
        int at = own.size();
        int indent = 0;
        int shift = 0;
        int begin = 0;
        int until = all.size();
        if (parent != null) {
            int head = head(own, parent);
            int from = head(all, parent);
            if (head < 0 || from < 0) {
                return null;
            }
            at = after(own, head, 0);
            begin = from + 1;
            until = after(all, from, 0);
            indent = first(all, begin, until);
            int mineIndent = first(own, head + 1, at);
            if (indent < 0 || mineIndent <= 0) {
                return null;
            }
            shift = mineIndent - indent;
        }
        Map<String, List<String>> blocks = blocks(all.subList(begin, until), indent);
        while (at > 0 && own.get(at - 1).trim().isEmpty()) {
            at--;
        }
        List<String> add = new ArrayList<>();
        for (String key : missing) {
            List<String> block = blocks.get(key);
            if (block == null) {
                return null;
            }
            add.add("");
            for (String line : block) {
                add.add(line.trim().isEmpty() ? "" : shift >= 0 ? spaces(shift) + line : line.substring(-shift));
            }
        }
        own.addAll(at, add);
        return end(String.join("\n", own));
    }

    /** Every block of this depth with the comments right before it. */
    private static Map<String, List<String>> blocks(List<String> lines, int indent) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        List<String> waiting = new ArrayList<>();
        List<String> now = null;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                waiting.clear();
            } else if (t.startsWith("#") && depth(line) <= indent) {
                waiting.add(line);
            } else if (depth(line) == indent && t.matches("[A-Za-z0-9_-]+:.*")) {
                now = new ArrayList<>(waiting);
                waiting.clear();
                now.add(line);
                out.put(t.substring(0, t.indexOf(':')), now);
            } else if (now != null) {
                now.add(line);
            }
        }
        return out;
    }

    private static int depth(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    private static int head(List<String> lines, String key) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).matches(key + ":\\s*(#.*)?")) {
                return i;
            }
        }
        return -1;
    }

    /** The line where the block that begins at the head is over. */
    private static int after(List<String> lines, int head, int indent) {
        for (int i = head + 1; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (!t.isEmpty() && !t.startsWith("#") && depth(lines.get(i)) <= indent) {
                while (i > head + 1 && lines.get(i - 1).startsWith("#")) {
                    i--; // comments about the next block
                }
                return i;
            }
        }
        return lines.size();
    }

    /** Depth of the first entry. */
    private static int first(List<String> lines, int from, int to) {
        for (int i = from; i < to; i++) {
            String t = lines.get(i).trim();
            if (!t.isEmpty() && !t.startsWith("#")) {
                return depth(lines.get(i));
            }
        }
        return -1;
    }

    private static String spaces(int n) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) {
            out.append(' ');
        }
        return out.toString();
    }

    private static String end(String text) {
        return text.endsWith("\n") ? text : text + "\n";
    }

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
            return y;
        } catch (InvalidConfigurationException | RuntimeException e) {
            return null;
        }
    }

    /** Whether every value of the owner is there unchanged. */
    private static boolean same(YamlConfiguration before, YamlConfiguration after) {
        if (after == null) {
            return false;
        }
        for (Map.Entry<String, Object> e : before.getValues(true).entrySet()) {
            Object now = after.get(e.getKey());
            if (e.getValue() instanceof ConfigurationSection ? !(now instanceof ConfigurationSection) : !java.util.Objects.equals(e.getValue(), now)) {
                return false;
            }
        }
        return true;
    }
}
