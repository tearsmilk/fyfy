package me.tearsmilk.kitfy;

import me.tearsmilk.kitfy.command.Aliases;
import me.tearsmilk.kitfy.command.KitCommand;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.DayLog;
import me.tearsmilk.kitfy.core.Delivery;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.economy.BuiltInEconomy;
import me.tearsmilk.kitfy.economy.Economy;
import me.tearsmilk.kitfy.economy.EconomyService;
import me.tearsmilk.kitfy.gui.AdminMenu;
import me.tearsmilk.kitfy.gui.Icons;
import me.tearsmilk.kitfy.gui.MenuListener;
import me.tearsmilk.kitfy.gui.Menus;
import me.tearsmilk.kitfy.hook.PapiExpansion;
import me.tearsmilk.kitfy.importer.Importer;
import me.tearsmilk.kitfy.kit.BundleListener;
import me.tearsmilk.kitfy.kit.Bundles;
import me.tearsmilk.kitfy.kit.Claims;
import me.tearsmilk.kitfy.kit.Contents;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.kit.Kits;
import me.tearsmilk.kitfy.kit.Returns;
import me.tearsmilk.kitfy.util.Edits;
import me.tearsmilk.kitfy.util.IdentityMoves;
import me.tearsmilk.kitfy.util.Messages;
import me.tearsmilk.kitfy.util.Palette;
import me.tearsmilk.kitfy.util.SafeFile;
import me.tearsmilk.kitfy.util.Sched;
import me.tearsmilk.kitfy.util.Upgrade;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** KitFy (fy-14) by tearsmilk. */
public final class KitFyPlugin extends JavaPlugin {

    /** Kits that come with the plugin. */
    public static final List<String> EXAMPLES = Collections.unmodifiableList(Arrays.asList("start", "miner", "food"));

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private DayLog log;
    private Desk desk;
    private Contents contents;
    private Kits kits;
    private Bundles bundles;
    private Claims claims;
    private Returns returns;
    private Importer importer;
    private Icons icons;
    private Menus menus;
    private AdminMenu adminMenu;
    private MenuListener menuListener;
    private Aliases aliases;
    private Edits edits;
    /** Everything that waits for the disk. */
    private ExecutorService writer;
    /** Everything that makes items out of files: a player head may ask the internet. */
    private ExecutorService reader;
    private volatile boolean lines;
    private long lastSave;
    private volatile String position = "";
    private boolean ready;
    /** Where the log was when the server started, and whether it is being stopped properly. */
    private String run = "";
    private boolean clean;
    /** The last one without a mistake. */
    private volatile FileConfiguration settings;
    /** The kits here were made by the first version, see {@link Importer#sort}. */
    private boolean firstJar;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "KitFy files"));
        reader = Executors.newSingleThreadExecutor(r -> new Thread(r, "KitFy kits"));
        sched = new Sched(this);
        log = new DayLog(new File(getDataFolder(), "log"));
        economy = new EconomyService(getDataFolder(), getLogger());
        desk = new Desk(this::write);
        contents = new Contents(new File(getDataFolder(), "contents"));
        kits = new Kits(this, contents);
        bundles = new Bundles(this);
        claims = new Claims(this);
        returns = new Returns(this);
        importer = new Importer(this);
        edits = new Edits(this);
        icons = new Icons(this);
        menus = new Menus(this);
        adminMenu = new AdminMenu(this);
        menuListener = new MenuListener(this);

        loadFiles();
        examples();
        loadUsed();
        restore();
        bundles.load(desk.usedCount());
        economy.builtIn().log(this::balance);
        ready = true;
        save();

        IdentityMoves.start(this, (from, to) -> {
            returns.settle(null); // only the balances as they are now can tell
            boolean claimed = desk.move(from, to);
            boolean money = economy.builtIn().move(from, to);
            return CompletableFuture.completedFuture(IdentityMoves.what("money", money, "kits", claimed));
        });
        for (Listener l : new Listener[] {returns, menuListener, new BundleListener(this)}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        KitCommand executor = new KitCommand(this);
        getCommand("kitfy").setExecutor(executor);
        getCommand("kitfy").setTabCompleter(executor);
        aliases = new Aliases(this, getCommand("kitfy"));
        sched.globalLater(aliases::apply, 1L); // other plugins have theirs by then
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(this).register();
        }
        read(() -> {
            try {
                importer.auto();
                if (firstJar) {
                    importer.sort();
                }
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.SEVERE, "The kits of other plugins could not be taken over, try /kit import", e);
            }
            kits.load();
            getLogger().info("KitFy " + getDescription().getVersion() + ": " + kits.all().size() + " kits" + (sched.isFolia() ? ", Folia mode" : ""));
            returns.settle(BuiltInEconomy.class); // nobody has earned anything else yet; other economies may still be loading
        });
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            sched.entity(p, () -> returns.check(p));
        }
        sched.globalLater(() -> returns.settle(null), 60L);
        sched.globalTimer(this::second, 20L);
    }

    @Override
    public void onDisable() {
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (aliases != null) {
            aliases.remove();
        }
        if (reader != null) {
            reader.shutdownNow();
        }
        if (writer != null) {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(20, TimeUnit.SECONDS)) {
                    getLogger().severe("The files were not written in time. Nothing is lost: the next start reads log/*.log.");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (ready) {
            try {
                returns.saveAll();
                clean = true;
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "The players could not be saved here, the next start compares their inventories with the log", e);
            }
            desk.unsaved();
            store();
            log.close();
        }
    }

    private void second() {
        menuListener.refresh();
        if (lines) {
            lines = false;
            writer.execute(() -> {
                try {
                    log.flush();
                } catch (IOException e) {
                    getLogger().log(Level.WARNING, "log/*.log is not on the disk yet", e);
                }
            });
        }
        if (System.nanoTime() - lastSave > 60_000_000_000L) {
            save();
            returns.settle(null);
            int days = getConfig().getInt("log-keep-days", 60);
            if (days > 0) {
                writer.execute(() -> log.forget(days, Clock.now(), position));
            }
        }
    }

    // ---------------------------------------------------------------- the disk

    /** One line of the journal. Called while the desk or an account is locked. */
    private void write(String line) throws IOException {
        try {
            log.append(line, Clock.now());
            lines = true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "log/*.log could not be written, is the disk full? Until it works nobody gets a kit", e);
            throw e;
        }
    }

    private void balance(String[] change) {
        try {
            String[] f = new String[change.length + 1];
            f[0] = "B";
            System.arraycopy(change, 0, f, 1, change.length);
            write(DayLog.line((Object[]) f));
        } catch (IOException e) {
            economy.builtIn().saveSoon(); // then the file itself has to know
        }
    }

    /** used.txt: bundles that were opened. The log has those that came after the last snapshot. */
    private void loadUsed() {
        try {
            byte[] text = SafeFile.read(new File(getDataFolder(), "used.txt"));
            if (text != null) {
                List<String> ids = new ArrayList<>();
                for (String line : new String(text, StandardCharsets.UTF_8).split("\n")) {
                    if (!line.trim().isEmpty()) {
                        ids.add(line.trim());
                    }
                }
                desk.loadUsed(ids);
            }
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "used.txt cannot be read: bundles that were opened before could be opened again", e);
        }
    }

    /** @return whether the file has all of them */
    private boolean storeUsed() {
        List<String> ids = desk.usedFresh();
        if (ids.isEmpty()) {
            return true;
        }
        try (FileOutputStream out = new FileOutputStream(new File(getDataFolder(), "used.txt"), true)) {
            out.write(("\n" + String.join("\n", ids) + "\n").getBytes(StandardCharsets.UTF_8)); // the empty line ends one that was cut off
            out.getFD().sync();
            desk.usedSaved(ids);
            return true;
        } catch (IOException e) {
            getLogger().severe("used.txt could not be written, is the disk full? " + e);
            return false;
        }
    }

    /** The last snapshot, and whatever happened behind it. */
    private void restore() {
        File file = new File(getDataFolder(), "data.yml");
        String from = "";
        String crashed = null;
        boolean balances = file.exists(); // without a snapshot balances.yml is the only one that knows
        try {
            YamlConfiguration y = SafeFile.parse(SafeFile.read(file));
            List<String> bad = desk.load(y);
            from = y.getString("log", "");
            crashed = file.exists() && !y.getBoolean("stopped", false) ? y.getString("run", from) : null;
            if (!bad.isEmpty()) {
                getLogger().severe("data.yml: could not read " + bad + ". The old file is kept as " + SafeFile.copy(file, SafeFile.read(file), "broken").getName());
            }
        } catch (IOException | InvalidConfigurationException e) {
            crashed = "";
            getLogger().severe("data.yml cannot be read, what is known is taken from log/*.log instead: " + e.getMessage());
            try {
                byte[] old = SafeFile.read(file);
                if (old != null) {
                    getLogger().severe("The old file is kept as " + SafeFile.copy(file, old, "broken").getName());
                }
            } catch (IOException x) {
                getLogger().severe("It could not be copied: " + x);
            }
        }
        int[] n = new int[2];
        try {
            log.replay(from, f -> {
                try {
                    if (f[0].equals("B")) {
                        if (balances) {
                            economy.builtIn().restore(Arrays.copyOfRange(f, 1, f.length));
                        }
                    } else {
                        desk.replay(f);
                    }
                    n[0]++;
                } catch (RuntimeException e) {
                    n[1]++;
                }
            });
            if (crashed != null) {
                getLogger().info("The server was not stopped properly: " + n[0] + " lines of log/*.log are taken over" + (n[1] > 0 ? ", " + n[1] + " cannot be read" : "") + ".");
                log.replay(crashed, f -> {
                    try {
                        desk.doubt(f);
                    } catch (RuntimeException e) {
                        // counted above
                    }
                });
            }
            run = log.position(Clock.now());
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "log/*.log could not be read or written, nobody gets a kit", e);
        }
        desk.lostCommands().forEach(what -> getLogger().warning("The server died before it was known whether the commands of a kit have run, please look yourself: " + what));
    }

    /** Soon and not on this thread. */
    public void save() {
        lastSave = System.nanoTime();
        if (!writer.isShutdown()) {
            writer.execute(this::store);
        }
    }

    private synchronized void store() {
        YamlConfiguration y = null;
        for (int i = 0; i < 50 && y == null; i++) { // claims take a moment, there is a gap between two of them
            y = desk.snapshot(() -> {
                try {
                    return log.position(Clock.now());
                } catch (IOException e) {
                    return null;
                }
            });
            if (y == null) {
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        // balances.yml and used.txt before data.yml: from then on the older lines, with their changes in them, are not read any more
        if (y == null || y.getString("log") == null || !storeUsed() || !economy.builtIn().save()) {
            desk.unsaved();
            return;
        }
        y.set("run", run);
        y.set("stopped", clean);
        try {
            SafeFile.write(new File(getDataFolder(), "data.yml"), y.saveToString());
            position = y.getString("log");
        } catch (IOException e) {
            desk.unsaved();
            getLogger().severe("data.yml could not be written, is the disk full? " + e);
        }
    }

    /** Off the server threads, one after another. */
    public void read(Runnable task) {
        if (!reader.isShutdown()) {
            reader.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException | LinkageError e) {
                    getLogger().log(Level.SEVERE, "Reading the kits", e);
                }
            });
        }
    }

    /** The kits are read again, then this happens on the thread of the player. */
    public void reread(Player p, Runnable then) {
        read(() -> {
            kits.load();
            if (then != null) {
                sched.entity(p, then);
            }
        });
    }

    // ---------------------------------------------------------------- the files of the owner

    /** @param done told on the global thread once the kits are read */
    public void reloadAll(Runnable done) {
        menuListener.closeAll(false);
        economy.builtIn().reload();
        apply();
        aliases.apply();
        read(() -> {
            kits.load();
            sched.global(done);
        });
    }

    /** config.yml, menus.yml and the texts. */
    public void apply() {
        reloadConfig();
        loadFiles();
    }

    /** With a mistake in it the settings from before go on; Bukkit alone would fall back to the bundled ones without a word. */
    @Override
    public void reloadConfig() {
        YamlConfiguration now = readFile("config.yml");
        if (now == null) {
            if (settings != null) {
                getLogger().severe("config.yml: the settings from before the mistake go on.");
                return;
            }
            getLogger().severe("config.yml: the settings of the jar are used until the file is correct, also the economy and language of the jar.");
            now = new YamlConfiguration();
        }
        now.setDefaults(bundled("config.yml"));
        settings = now;
    }

    @Override
    public FileConfiguration getConfig() {
        if (settings == null) {
            reloadConfig();
        }
        return settings;
    }

    /** Files of an older version: the new ones with the changes of the owner in them. The jar has the old originals. */
    private void upgrade() {
        for (String name : new String[] {"config.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            boolean texts = name.startsWith("messages");
            List<String> lost = new ArrayList<>();
            try {
                String key = texts ? "texts-version" : "file-version";
                File own = new File(getDataFolder(), name);
                File copy = Upgrade.file(own, key, text("old/" + Upgrade.version(own, key) + "/" + name), text(name), !texts, lost); // the original of the version he has
                if (copy != null) {
                    getLogger().info(name + " is brought up to date, your own changes are in it. The old file is " + copy.getName());
                    if (!lost.isEmpty()) {
                        getLogger().warning(name + ": these changes of yours found no place in the new file, please set them again: " + String.join(", ", lost));
                    }
                    if (!texts) {
                        reloadConfig();
                        firstJar = true;
                    }
                }
            } catch (InvalidConfigurationException e) {
                // reported when the file is read; it is brought up to date once it is correct
            } catch (IOException e) {
                getLogger().warning("Could not bring " + name + " up to date: " + e);
            }
        }
    }

    private void loadFiles() {
        upgrade();
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml", "menus.yml"}) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
        }
        YamlConfiguration texts = readFile(file);
        texts = texts == null ? bundled(file) : texts;
        texts.setDefaults(bundled(getResource(file) != null ? file : "messages_en_en.yml"));
        messages = new Messages(texts);
        List<String> colors = new ArrayList<>();
        Palette.load(getConfig().getConfigurationSection("style.palette"), bundled("config.yml").getConfigurationSection("style.palette"), colors);
        colors.forEach(p -> getLogger().warning(p));
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D));
        YamlConfiguration look = readFile("menus.yml");
        icons.load(look == null ? bundled("menus.yml") : look);
    }

    /** Three small kits to start with, only when there is no folder yet and nothing to take over from other plugins. */
    private void examples() {
        if (new File(getDataFolder(), "kits").exists() || getConfig().getBoolean("import.auto") && !importer.sources().isEmpty()) {
            return;
        }
        for (String id : EXAMPLES) {
            saveResource("items/" + id + ".yml", false);
            saveResource("kits/" + id + ".yml", false);
        }
    }

    /** Null when the file has a mistake; it is reported and never written over. */
    private YamlConfiguration readFile(String name) {
        try {
            return SafeFile.parse(Files.readAllBytes(new File(getDataFolder(), name).toPath()));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    /** A file of the jar as text, null when there is none. */
    public String text(String name) throws IOException {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                out.write(part, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---------------------------------------------------------------- texts everybody needs

    /** 1234.5 -> 1 234.5 */
    public static String number(double n) {
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator(' ');
        return new DecimalFormat("#,##0.##", s).format(n);
    }

    public String money(Economy e, double sum) {
        String format = getConfig().getString("economy.format." + (e == null ? "builtin" : e.id())); // an older file does not know all of them, the jar does
        if ("&#FF4D6D{amount} ♦".equals(format)) {
            format = "&#B57EDC{amount} ✦"; // the untouched old look of rubies: they are amethysts now
        }
        return (format == null ? "{amount}" : format).replace("{amount}", number(sum));
    }

    /** Raw, with colour codes. */
    public String name(Kit k) {
        if (k == null) {
            return "?";
        }
        return k.name.isEmpty() ? k.id.substring(0, 1).toUpperCase(Locale.ROOT) + k.id.substring(1) : k.name;
    }

    /** "2 д 3 ч", "5 мин", "12 с" in the language of the server. */
    public String time(long millis) {
        long s = (millis + 999) / 1000;
        String[] units = messages.raw("time.units", "d h min s").split(" ");
        long[] n = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (int i = 0; i < 4 && shown < 2; i++) {
            if (n[i] > 0 || shown > 0 || i == 3) {
                if (n[i] > 0 || shown == 0) {
                    out.append(out.length() == 0 ? "" : " ").append(n[i]).append(' ').append(units[Math.min(i, units.length - 1)]);
                }
                shown++;
            }
        }
        return out.toString();
    }

    public String date(long millis) {
        return DateTimeFormatter.ofPattern(messages.raw("time.date", "dd.MM.yyyy HH:mm")).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    public void sound(Player p, String what) {
        play(p, getConfig().getString("sounds." + what, ""));
    }

    private void play(Player p, String key) {
        if (!key.isEmpty()) {
            p.playSound(p.getLocation(), key.toLowerCase(Locale.ROOT), 0.7f, 1f);
        }
    }

    /** What the player hears and reads after he got something. @param k null for a bundle nobody chose a kit for */
    public void told(Player p, Kit k, Delivery d, String path, String price) {
        boolean opened = d.kind.equals("bundle"); // before that he has only the bundle
        boolean own = opened && !k.message.isEmpty();
        String[] values = {"kit", k == null ? "" : name(k), "price", price, "player", p.getName()};
        if (own) {
            p.sendMessage(Messages.format(p, k.message, values));
        } else {
            messages.send(p, price.isEmpty() ? path : path + "-paid", values);
        }
        if (!d.box.isEmpty()) {
            messages.send(p, "box.rest", "count", String.valueOf(desk.waiting(p.getUniqueId())));
        }
        if (opened && !(k.title.isEmpty() && k.subtitle.isEmpty())) {
            p.sendTitle(Messages.format(p, k.title, values), Messages.format(p, k.subtitle, values), 10, 50, 10);
        }
        play(p, !opened || k.sound.isEmpty() ? getConfig().getString("sounds.claimed", "") : k.sound);
    }

    // ---------------------------------------------------------------- parts

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public EconomyService economy() {
        return economy;
    }

    public Desk desk() {
        return desk;
    }

    public Contents contents() {
        return contents;
    }

    public Kits kits() {
        return kits;
    }

    public Bundles bundles() {
        return bundles;
    }

    public Claims claims() {
        return claims;
    }

    public Returns returns() {
        return returns;
    }

    public Importer importer() {
        return importer;
    }

    public Icons icons() {
        return icons;
    }

    public Menus menus() {
        return menus;
    }

    public AdminMenu adminMenu() {
        return adminMenu;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public Edits edits() {
        return edits;
    }
}
