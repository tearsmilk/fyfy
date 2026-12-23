package me.tearsmilk.startyfy.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Records that must not get lost: a file to which every change is added as one line and forced to the disk, so its cost
 * does not grow with the number of players. The last line of a key wins. A line ends with a mark; one cut off by a crash
 * is ignored. "-" before the key removes it. Fields are separated by tabs.
 */
public final class LineStore {

    private static final String END = "\t.";
    private final File file;

    public LineStore(File file) {
        this.file = file;
    }

    /** @return fields by key, the key itself is not among them. Fails when the file is there and cannot be read. */
    public synchronized Map<String, String[]> load() throws IOException {
        Map<String, String[]> out = new LinkedHashMap<>();
        Files.createDirectories(file.getParentFile().toPath());
        if (!file.exists()) {
            return out;
        }
        byte[] all = Files.readAllBytes(file.toPath());
        String text = new String(all, StandardCharsets.UTF_8);
        int bad = 0;
        int lines = 0;
        for (String line : text.split("\r?\n")) {
            if (line.trim().isEmpty() || line.startsWith("#")) {
                continue;
            }
            lines++;
            if (!line.endsWith(END)) {
                bad++;
                continue;
            }
            String[] parts = line.substring(0, line.length() - END.length()).split("\t", -1);
            if (parts[0].startsWith("-")) {
                out.remove(parts[0].substring(1));
            } else {
                String[] fields = new String[parts.length - 1];
                System.arraycopy(parts, 1, fields, 0, fields.length);
                out.put(parts[0], fields);
            }
        }
        if (bad > 0) { // keep what cannot be read for a human
            Files.copy(file.toPath(), new File(file.getPath() + ".broken").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (all.length > 0 && all[all.length - 1] != '\n') {
            write("\n");
        }
        if (lines > out.size() * 2 + 200) {
            StringBuilder next = new StringBuilder();
            out.forEach((key, fields) -> next.append(line(key, fields)));
            SafeFile.write(file, next.toString());
        }
        return out;
    }

    /** On the disk when this returns. */
    public synchronized void put(String key, String... fields) throws IOException {
        write(line(key, fields));
    }

    public synchronized void remove(String key) throws IOException {
        write("-" + clean(key) + END + "\n");
    }

    private static String line(String key, String... fields) {
        StringBuilder b = new StringBuilder(clean(key));
        for (String f : fields) {
            b.append('\t').append(clean(f));
        }
        return b.append(END).append('\n').toString();
    }

    private static String clean(String field) {
        return field.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private void write(String text) throws IOException {
        long before = file.length();
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            try (RandomAccessFile cut = new RandomAccessFile(file, "rw")) { // a full disk: take the half line away
                cut.setLength(before);
            }
            throw e;
        }
    }
}
