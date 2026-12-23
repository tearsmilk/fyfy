package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.util.SafeFile;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * A file that only grows. The lines of one {@link #append} are read back all together or, when the
 * server died in the middle of writing, not at all.
 */
final class Journal {

    private static final String COMMIT = ".";

    private final File file;
    /** Where the last finished write ends, -1 before the first look. */
    private long end = -1;

    Journal(File file) {
        this.file = file;
    }

    /** Lines of all finished writes, in order. */
    List<String> read() throws IOException {
        List<String> out = new ArrayList<>();
        if (!file.exists()) {
            return out;
        }
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        List<String> part = new ArrayList<>();
        int from = 0;
        for (int to = text.indexOf('\n'); to >= 0; to = text.indexOf('\n', from)) {
            String line = text.substring(from, to);
            from = to + 1;
            if (line.equals(COMMIT)) {
                out.addAll(part);
                part.clear();
            } else {
                part.add(line);
            }
        }
        return out;
    }

    /** Returns after the lines are on the disk. What an earlier write left unfinished is cut off first. */
    void append(List<String> lines) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        byte[] bytes = text(lines).getBytes(StandardCharsets.UTF_8);
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            if (end < 0 || out.length() < end) { // the first write, or the file was deleted
                end = finished();
            }
            out.setLength(end);
            out.seek(end);
            out.write(bytes);
            out.getFD().sync();
            end += bytes.length;
        }
    }

    private long finished() throws IOException {
        byte[] all = Files.readAllBytes(file.toPath());
        for (int i = all.length - 1; i > 0; i--) {
            if (all[i] == '\n' && all[i - 1] == '.' && (i == 1 || all[i - 2] == '\n')) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Replace everything. */
    void rewrite(List<String> lines) throws IOException {
        end = -1;
        SafeFile.write(file, text(lines));
    }

    private static String text(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) {
            b.append(l).append('\n');
        }
        return b.append(COMMIT).append('\n').toString();
    }

    // ---------------------------------------------------------------- fields of a line

    static String line(Object... fields) {
        StringBuilder b = new StringBuilder();
        for (Object f : fields) {
            b.append(b.length() == 0 ? "" : "\t").append(String.valueOf(f).replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", ""));
        }
        return b.toString();
    }

    static String[] fields(String line) {
        String[] out = line.split("\t", -1);
        for (int i = 0; i < out.length; i++) {
            if (out[i].indexOf('\\') >= 0) {
                StringBuilder b = new StringBuilder();
                for (int j = 0; j < out[i].length(); j++) {
                    char c = out[i].charAt(j);
                    if (c == '\\' && j + 1 < out[i].length()) {
                        char n = out[i].charAt(++j);
                        b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
                    } else {
                        b.append(c);
                    }
                }
                out[i] = b.toString();
            }
        }
        return out;
    }
}
