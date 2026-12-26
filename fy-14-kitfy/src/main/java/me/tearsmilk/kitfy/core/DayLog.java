package me.tearsmilk.kitfy.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * log/YYYY-MM-DD.log: every step of every claim, one line each. It is the history the admins see, and after a crash it
 * brings the last snapshot (data.yml) up to date. Lines are handed to the system at once, so they survive the end of the
 * server process whatever kills it; {@link #flush} makes them survive a power cut too. The data of the players, which
 * the game itself writes without that, is no safer, so a claim does not wait for the disk.
 */
public final class DayLog {

    private final File folder;
    private File file;
    private FileOutputStream out;

    public DayLog(File folder) {
        this.folder = folder;
    }

    public static String line(Object... fields) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            out.append(i == 0 ? "" : "\t").append(String.valueOf(fields[i]).replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));
        }
        return out.toString();
    }

    /** All days, the oldest first. */
    public synchronized List<File> files() {
        File[] all = folder.listFiles((d, name) -> name.matches("\\d{4}-\\d\\d-\\d\\d\\.log"));
        if (all == null) {
            return new ArrayList<>();
        }
        Arrays.sort(all);
        return new ArrayList<>(Arrays.asList(all));
    }

    private void open(long now) throws IOException {
        String name = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate() + ".log";
        if (file == null) {
            List<File> old = files();
            file = old.isEmpty() ? null : old.get(old.size() - 1);
        }
        if (file == null || name.compareTo(file.getName()) > 0) { // a clock that is set back does not go back to an older file
            close();
            file = new File(folder, name);
        }
        if (out == null) {
            Files.createDirectories(folder.toPath());
            long whole = whole(file);
            if (whole < file.length()) { // the machine may have died in the middle of a line, and half a number is a number too
                try (RandomAccessFile r = new RandomAccessFile(file, "rw")) {
                    r.setLength(whole);
                }
            }
            out = new FileOutputStream(file, true);
        }
    }

    /** Bytes up to the end of the last whole line. */
    private static long whole(File file) throws IOException {
        if (!file.exists()) {
            return 0;
        }
        try (RandomAccessFile r = new RandomAccessFile(file, "r")) {
            for (long at = r.length() - 1; at >= 0; at--) {
                r.seek(at);
                if (r.read() == '\n') {
                    return at + 1;
                }
            }
        }
        return 0;
    }

    public synchronized void append(String line, long now) throws IOException {
        open(now);
        long before = file.length();
        try {
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            try { // the disk is full: what got there of the line must not count
                out.getChannel().truncate(before);
            } catch (IOException ignored) {
                // then the next start cuts it off
            }
            close();
            throw e;
        }
    }

    public void flush() throws IOException {
        FileOutputStream now;
        synchronized (this) {
            now = out;
        }
        if (now != null && now.getChannel().isOpen()) {
            now.getFD().sync();
        }
    }

    public synchronized void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // every line was written before
            }
            out = null;
        }
    }

    /** Where the next line goes. */
    public synchronized String position(long now) throws IOException {
        open(now);
        return file.getName() + ":" + file.length();
    }

    /** Every whole line after this position, "" = from the beginning. */
    public void replay(String position, Consumer<String[]> line) throws IOException {
        int split = position.lastIndexOf(':');
        String first = split < 0 ? "" : position.substring(0, split);
        long skip = split < 0 ? 0 : Long.parseLong(position.substring(split + 1));
        for (File f : files()) {
            if (f.getName().compareTo(first) >= 0) {
                read(f, f.getName().equals(first) ? skip : 0, line);
            }
        }
    }

    /** A last line without its end was cut off and does not count. */
    public static void read(File f, long skip, Consumer<String[]> line) throws IOException {
        long left = whole(f) - skip;
        try (FileInputStream in = new FileInputStream(f)) {
            in.getChannel().position(Math.min(skip, f.length()));
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String s = left <= 0 ? null : r.readLine(); s != null && left > 0; s = r.readLine()) {
                left -= s.getBytes(StandardCharsets.UTF_8).length + 1;
                if (!s.isEmpty()) {
                    line.accept(s.split("\t", -1));
                }
            }
        }
    }

    /** Delete days older than so many, but never what a snapshot still needs. */
    public synchronized void forget(int days, long now, String position) {
        String oldest = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().minusDays(days) + ".log";
        String needed = position.substring(0, Math.max(0, position.lastIndexOf(':')));
        for (File f : files()) {
            if (f.getName().compareTo(oldest) < 0 && f.getName().compareTo(needed) < 0 && !f.equals(file)) {
                f.delete();
            }
        }
    }
}
