package me.tearsmilk.kitfy.importer;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.kit.Version;
import me.tearsmilk.kitfy.util.SafeFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Takes kits of other plugins over. Their files are only read. Off the server threads. */
public final class Importer {

    public enum Mode {
        /** Only the report. */
        DRY,
        /** Kits that are not here yet. */
        NEW,
        /** All of them; what was here is copied to backup-TIME before. */
        REPLACE
    }

    private final KitFyPlugin plugin;

    public Importer(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Folders of plugins with kits that can be read. */
    public List<String> sources() {
        List<String> out = new ArrayList<>();
        File[] all = plugin.getDataFolder().getAbsoluteFile().getParentFile().listFiles(File::isDirectory);
        for (File f : all == null ? new File[0] : all) {
            if (!f.getName().equals(plugin.getName()) && (EssentialsImport.fits(f) || FolderImport.fits(f))) {
                out.add(f.getName());
            }
        }
        Collections.sort(out);
        return out;
    }

    /** @return the report, line by line; the first one is the sum of it. Null when there is no such source */
    public synchronized List<String> run(String source, Mode mode) {
        String name = sources().stream().filter(s -> s.equalsIgnoreCase(source)).findFirst().orElse(null);
        if (name == null) {
            return null;
        }
        File folder = new File(plugin.getDataFolder().getAbsoluteFile().getParentFile(), name);
        Found found = EssentialsImport.fits(folder) ? EssentialsImport.read(folder) : FolderImport.read(folder);
        List<String> report = new ArrayList<>();
        File backup = new File(plugin.getDataFolder(), "backup-" + System.currentTimeMillis());
        int taken = 0;
        int there = 0;
        int problems = found.notes.size();
        for (Found.One k : found.kits) {
            boolean exists = plugin.kits().file(k.id).exists();
            List<String> said = new ArrayList<>(k.notes);
            Version version = Kits.make(Collections.singletonMap("items", raw(k)), said);
            problems += said.size();
            String line = k.id + ": " + version.entries.size() + " items, cooldown " + k.settings.get("cooldown") + (Boolean.TRUE.equals(k.settings.get("one-time")) ? ", one time" : "")
                    + (Boolean.TRUE.equals(k.settings.get("first-join")) ? ", first join" : "") + (k.settings.containsKey("permissions") ? ", permission " + k.settings.get("permissions") : "");
            if (exists && mode != Mode.REPLACE) {
                there++;
                line += " - exists here already, left as it is";
            } else if (mode != Mode.DRY) {
                try {
                    if (exists) {
                        copy(plugin.kits().file(k.id), new File(backup, "kits"));
                        copy(plugin.kits().itemsFile(k.id), new File(backup, "items"));
                    }
                    SafeFile.write(plugin.kits().itemsFile(k.id), Kits.text(k.items)); // first the items: a kit without them would be empty
                    SafeFile.write(plugin.kits().file(k.id), plugin.edits().kit(k.settings));
                    taken++;
                } catch (IOException e) {
                    line += " - NOT written: " + e.getMessage();
                    problems++;
                }
            } else {
                taken++;
            }
            report.add(line);
            said.forEach(s -> report.add("    " + s));
        }
        int cooldowns = mode == Mode.DRY ? 0 : cooldowns(found);
        found.notes.forEach(report::add);
        report.add(0, name + ": " + found.kits.size() + " kits found, " + taken + (mode == Mode.DRY ? " would be taken over, " : " taken over, ") + there + " exist here already, "
                + (mode == Mode.DRY ? found.used.size() + " cooldowns found, " : cooldowns + " cooldowns taken over, ") + problems + " remarks");
        if (mode != Mode.DRY) {
            plugin.kits().load();
            plugin.save();
            try {
                SafeFile.write(new File(plugin.getDataFolder(), "import-" + System.currentTimeMillis() + ".txt"), String.join("\n", report) + "\n");
            } catch (IOException e) {
                plugin.getLogger().warning("The report of the import could not be written: " + e.getMessage());
            }
        }
        return report;
    }

    private static List<Object> raw(Found.One k) {
        List<Object> out = new ArrayList<>();
        for (Kits.Slot s : k.items) {
            java.util.Map<String, Object> m = new java.util.HashMap<>();
            m.put("slot", s.slot);
            m.put("item", s.item);
            m.put("amount", s.amount);
            out.add(m);
        }
        return out;
    }

    private static void copy(File file, File to) throws IOException {
        if (file.exists()) {
            Files.createDirectories(to.toPath());
            Files.copy(file.toPath(), new File(to, file.getName()).toPath());
        }
    }

    /** @return how many are news */
    private int cooldowns(Found found) {
        int n = 0;
        long now = Clock.now();
        for (Found.Used u : found.used) {
            Found.One k = found.kits.stream().filter(x -> x.id.equals(u.kit)).findFirst().orElse(null);
            if (k == null) {
                continue;
            }
            long cooldown = Math.max(0, Span.seconds(k.settings.get("cooldown"))) * 1000;
            long last = u.time > now ? u.time - cooldown : u.time; // the end of the cooldown, or the claim itself
            boolean counts = Boolean.TRUE.equals(k.settings.get("one-time")) || last + cooldown > now;
            n += counts && last > 0 && plugin.desk().imported(u.player, u.kit.toLowerCase(Locale.ROOT), Math.min(last, now)) ? 1 : 0;
        }
        return n;
    }

}
