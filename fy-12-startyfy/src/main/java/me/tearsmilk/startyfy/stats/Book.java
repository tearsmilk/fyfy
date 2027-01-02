package me.tearsmilk.startyfy.stats;

import me.tearsmilk.startyfy.util.SafeFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is known about everybody, also those who are away: a copy of the numbers the game keeps for each player in a file
 * of its own. When it is lost, it fills again as they join. No Bukkit.
 */
final class Book {

    static final class Page {
        final String name;
        final long kills;
        final long deaths;
        /** Seconds. */
        final long playtime;
        /** Of an economy that cannot be asked for a list; as it was when he was seen last. */
        final long balance;

        Page(String name, long kills, long deaths, long playtime, long balance) {
            this.name = name;
            this.kills = kills;
            this.deaths = deaths;
            this.playtime = playtime;
            this.balance = balance;
        }

        boolean same(Page p) {
            return p != null && name.equals(p.name) && kills == p.kills && deaths == p.deaths && playtime == p.playtime && balance == p.balance;
        }
    }

    private final File file;
    final Map<UUID, Page> pages = new ConcurrentHashMap<>();
    private volatile boolean dirty;

    Book(File file) throws IOException {
        this.file = file;
        if (!file.exists()) {
            return;
        }
        for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n")) {
            String[] f = line.split("\t");
            try {
                pages.put(UUID.fromString(f[0]), new Page(f[1], Long.parseLong(f[2]), Long.parseLong(f[3]), Long.parseLong(f[4]), Long.parseLong(f[5])));
            } catch (RuntimeException e) {
                // he is counted again when he joins
            }
        }
    }

    void put(UUID id, Page page) {
        if (!page.same(pages.put(id, page))) {
            dirty = true;
        }
    }

    /** What the game kept under the old UUID is under the new one now. */
    void move(UUID from, UUID to) throws IOException {
        Page page = pages.remove(from);
        if (page != null) {
            pages.put(to, page);
            dirty = true;
        }
        save();
    }

    synchronized void save() throws IOException {
        if (!dirty) {
            return;
        }
        dirty = false;
        StringBuilder b = new StringBuilder();
        pages.forEach((id, p) -> b.append(id).append('\t').append(p.name).append('\t').append(p.kills).append('\t').append(p.deaths).append('\t').append(p.playtime).append('\t').append(p.balance).append('\n'));
        try {
            SafeFile.write(file, b.toString());
        } catch (IOException e) {
            dirty = true;
            throw e;
        }
    }

    /** One number of the file the game keeps for a player, 0 when it is not there. */
    static long number(String json, String... names) {
        for (String name : names) {
            Matcher m = Pattern.compile("\"minecraft:" + name + "\"\\s*:\\s*(\\d{1,18})").matcher(json);
            if (m.find()) {
                return Long.parseLong(m.group(1));
            }
        }
        return 0;
    }
}
