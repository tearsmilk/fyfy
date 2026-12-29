package me.tearsmilk.startyfy.util;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Brings files of the owner to new default texts: a line he has not changed, word for word the one of an older version,
 * becomes the new one; what he has written himself stays. Comments and everything else stay where they are. No Bukkit.
 */
public final class LineUpgrade {

    private LineUpgrade() {}

    /** @param table lines "file TAB old TAB new"; # and empty lines are skipped; \n in the new text = more lines (the old one must change then too) */
    public static Map<String, Map<String, String>> parse(String table) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (String line : table.split("\r?\n")) {
            String[] f = line.split("\t", -1);
            if (line.startsWith("#") || f.length != 3) {
                continue;
            }
            out.computeIfAbsent(f[0], k -> new LinkedHashMap<>()).put(f[1], f[2].replace("\\n", "\n"));
        }
        return out;
    }

    /** The text with the old lines replaced; the same object when nothing was to do. */
    public static String apply(String text, Map<String, String> lines) {
        String[] all = text.split("\n", -1);
        boolean changed = false;
        for (int i = 0; i < all.length; i++) {
            String cr = all[i].endsWith("\r") ? "\r" : "";
            String bare = cr.isEmpty() ? all[i] : all[i].substring(0, all[i].length() - 1);
            String now = lines.get(bare);
            if (now != null) {
                all[i] = now.replace("\n", cr + "\n") + cr;
                changed = true;
            }
        }
        return changed ? String.join("\n", all) : text;
    }

    /** @return the files that were changed */
    public static List<String> run(File folder, String table, Consumer<String> trouble) {
        List<String> done = new ArrayList<>();
        parse(table).forEach((name, lines) -> {
            File file = new File(folder, name);
            if (!file.isFile()) {
                return;
            }
            try {
                String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                String next = apply(text, lines);
                if (next != text) {
                    SafeFile.write(file, next);
                    done.add(name);
                }
            } catch (IOException e) {
                trouble.accept(name + ": " + e.getMessage());
            }
        });
        return done;
    }
}
