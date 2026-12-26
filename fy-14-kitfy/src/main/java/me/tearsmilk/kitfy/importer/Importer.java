package me.tearsmilk.kitfy.importer;

import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Span;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.kit.Version;
import me.tearsmilk.kitfy.util.SafeFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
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

    /**
     * The folder an admin means: FakePlugin, plugins/FakePlugin, plugins/FakePlugin/Kits, the file kits.yml in it, or a whole path.
     *
     * @param plugins the folder plugins
     * @return with kits in it when there is one; otherwise the first place that was looked at
     */
    static File resolve(File plugins, String source) {
        String text = source.replace('\\', '/').replaceAll("^\"|\"$", "");
        File given = new File(text);
        File root = plugins.getAbsoluteFile();
        List<File> places = new ArrayList<>();
        if (given.isAbsolute()) {
            places.add(given);
        } else {
            boolean fromServer = text.replaceFirst("^(\\./)+", "").toLowerCase(Locale.ROOT).startsWith(root.getName().toLowerCase(Locale.ROOT) + "/");
            places.add(new File(fromServer ? root.getParentFile() : root, text));
            places.add(new File(fromServer ? root : root.getParentFile(), text));
            File[] all = root.listFiles((d, name) -> name.equalsIgnoreCase(text));
            places.addAll(Arrays.asList(all == null ? new File[0] : all));
        }
        for (File place : places) {
            File f = place.toPath().normalize().toFile();
            for (File one : new File[] {f, f.getParentFile()}) {
                boolean inside = one != f && (f.getName().equalsIgnoreCase("kits") || f.getName().equalsIgnoreCase("kits.yml"));
                if ((one == f || inside) && one != null && (EssentialsImport.fits(one) || FolderImport.fits(one))) {
                    return one;
                }
            }
        }
        return places.get(0).toPath().normalize().toFile();
    }

    /** What {@link #run} would read, as a whole path. */
    public File folder(String source) {
        return resolve(plugin.getDataFolder().getAbsoluteFile().getParentFile(), source);
    }

    private File marker() {
        return new File(plugin.getDataFolder(), "auto-import.txt");
    }

    private void mark(String state) {
        try {
            SafeFile.write(marker(), state + "\nWith this file here kits of other plugins are not taken over by themselves again. By hand: /kit import\n");
        } catch (IOException e) {
            plugin.getLogger().warning("auto-import.txt could not be written: " + e.getMessage());
        }
    }

    /** Whether nobody has made kits here yet, the examples do not count. */
    private boolean untouched() {
        File[] files = plugin.kits().file("x").getParentFile().listFiles((d, name) -> name.endsWith(".yml"));
        for (File f : files == null ? new File[0] : files) {
            if (!KitFyPlugin.EXAMPLES.contains(f.getName().substring(0, f.getName().length() - 4))) {
                return false;
            }
        }
        return true;
    }

    /** Once, at the first start: everything other plugins have. A kit that is deleted later does not come back. */
    public synchronized void auto() {
        String state = "";
        try {
            byte[] text = SafeFile.read(marker());
            state = text == null ? "" : SafeFile.text(text);
        } catch (IOException | InvalidConfigurationException e) {
            state = "done";
        }
        // "started": the server died in the middle of it, what is here already stays
        if (state.startsWith("done") || !plugin.getConfig().getBoolean("import.auto") || !state.startsWith("started") && !untouched()) {
            return;
        }
        List<String> all = sources();
        if (all.isEmpty()) {
            plugin.getLogger().info("No kits of other plugins were found in the folder plugins. If you have some: put the folder of that plugin there and restart, or use /kit import");
            return;
        }
        all.sort(Comparator.comparing(name -> EssentialsImport.fits(new File(plugin.getDataFolder().getAbsoluteFile().getParentFile(), name)))); // with two kits of one name the whole items win
        mark("started");
        for (String name : all) {
            run(name, Mode.NEW).forEach(line -> plugin.getLogger().info(line));
        }
        mark("done");
    }

    private ConfigurationSection table() {
        return plugin.getConfig().isSet("import.categories") || plugin.getConfig().getDefaults() == null
                ? plugin.getConfig().getConfigurationSection("import.categories") : plugin.getConfig().getDefaults().getConfigurationSection("import.categories");
    }

    /** Once, for kits the first version has taken over: it put all of them into "other" and showed its examples as tools. */
    public synchronized void sort() {
        File[] files = plugin.kits().file("x").getParentFile().listFiles((d, name) -> name.endsWith(".yml"));
        int n = 0;
        for (File f : files == null ? new File[0] : files) {
            String id = f.getName().substring(0, f.getName().length() - 4);
            try {
                YamlConfiguration y = SafeFile.parse(SafeFile.read(f));
                String category = category(table(), id);
                if (y.getString("category", "other").equals("other") && !category.equals("other")) {
                    n += plugin.edits().kit(id, "category", category) ? 1 : 0;
                }
                if (KitFyPlugin.EXAMPLES.contains(id) && Arrays.asList("STONE_SWORD", "COOKED_BEEF", "IRON_PICKAXE").contains(y.getString("icon"))) {
                    plugin.edits().kit(id, "icon", "");
                }
            } catch (IOException | InvalidConfigurationException e) {
                // named when the kits are read
            }
        }
        plugin.getLogger().info(n + " kits are sorted into the categories of the menu (config.yml, import.categories)");
    }

    /** The category of import.categories that names this kit. */
    static String category(ConfigurationSection table, String kit) {
        for (String id : table == null ? Collections.<String>emptySet() : table.getKeys(false)) {
            if (table.getStringList(id).stream().anyMatch(kit::equalsIgnoreCase)) {
                return id;
            }
        }
        return "other";
    }

    /** @return the report, line by line; the first one is the sum of it. Null when there is no such source */
    public synchronized List<String> run(String source, Mode mode) {
        File folder = folder(source);
        if (!EssentialsImport.fits(folder) && !FolderImport.fits(folder)) {
            return null;
        }
        String name = folder.getName();
        Found found = EssentialsImport.fits(folder) ? EssentialsImport.read(folder) : FolderImport.read(folder);
        List<String> report = new ArrayList<>();
        File backup = new File(plugin.getDataFolder(), "backup-" + System.currentTimeMillis());
        int taken = 0;
        int there = 0;
        int problems = found.notes.size();
        ConfigurationSection table = table();
        for (Found.One k : found.kits) {
            k.settings.put("category", category(table, k.id));
            boolean exists = plugin.kits().file(k.id).exists();
            List<String> said = new ArrayList<>(k.notes);
            Version version = Kits.make(Collections.singletonMap("items", raw(k)), said);
            problems += said.size();
            String line = k.id + ": " + version.entries.size() + " items, cooldown " + k.settings.get("cooldown") + (Boolean.TRUE.equals(k.settings.get("one-time")) ? ", one time" : "")
                    + (Boolean.TRUE.equals(k.settings.get("first-join")) ? ", first join" : "") + (k.settings.containsKey("permissions") ? ", permission " + k.settings.get("permissions") : "") + ", category " + k.settings.get("category");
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
                    line = "imported kit " + line;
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
            if (!marker().exists()) {
                mark("done");
            }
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
