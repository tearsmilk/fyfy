package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.bids.BidActions;
import me.tearsmilk.auctionfy.bids.Bids;
import me.tearsmilk.auctionfy.command.AuctionCommand;
import me.tearsmilk.auctionfy.core.Db;
import me.tearsmilk.auctionfy.core.Desk;
import me.tearsmilk.auctionfy.core.Purse;
import me.tearsmilk.auctionfy.core.Store;
import me.tearsmilk.auctionfy.gui.Browser;
import me.tearsmilk.auctionfy.gui.Goods;
import me.tearsmilk.auctionfy.gui.Icons;
import me.tearsmilk.auctionfy.gui.MenuListener;
import me.tearsmilk.auctionfy.hook.Language;
import me.tearsmilk.auctionfy.hook.SystematicStones;
import me.tearsmilk.auctionfy.market.Market;
import me.tearsmilk.auctionfy.market.MarketActions;
import me.tearsmilk.auctionfy.money.Bank;
import me.tearsmilk.auctionfy.money.StartyBank;
import me.tearsmilk.auctionfy.money.VaultBank;
import me.tearsmilk.auctionfy.util.IdentityMoves;
import me.tearsmilk.auctionfy.util.Login;
import me.tearsmilk.auctionfy.util.Messages;
import me.tearsmilk.auctionfy.util.Palette;
import me.tearsmilk.auctionfy.util.SafeFile;
import me.tearsmilk.auctionfy.util.Sched;
import me.tearsmilk.auctionfy.util.Texts;
import me.tearsmilk.auctionfy.util.Upgrade;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/** AuctionFy (fy-18) by tearsmilk: things for a price, and things for whoever bids most. */
public final class AuctionFyPlugin extends JavaPlugin implements Listener {

    /** Texts of all parts, NAME_LANGUAGE.yml. */
    private static final String[] TEXTS = {"messages", "market", "bids", "commands"};
    private static final String[] LANGUAGES = {"ru_ru", "en_en"};
    private static final String[] LOOKS = {"menus.yml", "menus_market.yml", "menus_bids.yml"};

    private Sched sched;
    private volatile Messages messages;
    private Icons icons;
    private MenuListener menuListener;
    private Desk desk;
    private Purse purse;
    private Db db;
    private Goods goods;
    private PlayerHands hands;
    private SystematicStones stones;
    private Limits limits;
    private Selling selling;
    private Browser browser;
    private Announcer announcer;
    private MarketActions market;
    private BidActions bids;
    private Store store;
    private String server = "local";
    private final Language language = new Language();
    private final List<Bank> banks = List.of(new StartyBank(), new VaultBank());
    /** Those who do not want to hear anything. */
    private final Set<UUID> silent = Collections.synchronizedSet(new HashSet<>());
    private final Queue<Runnable> main = new ConcurrentLinkedQueue<>();
    private final AtomicInteger running = new AtomicInteger();
    private ExecutorService database;
    private volatile FileConfiguration settings;
    private boolean correct;
    private int seconds;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        icons = new Icons(this);
        stones = new SystematicStones(getLogger());
        goods = new Goods(stones, language);
        loadFiles();
        db = storage();
        try {
            purse = new Purse(new File(getDataFolder(), "data/money.txt"), this::bank, getLogger());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "data/money.txt cannot be read or written. The auction stays closed until that is solved", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        store = new Store(db, server);
        limits = new Limits(this);
        selling = new Selling(this);
        hands = new PlayerHands(goods);
        announcer = new Announcer(this);
        menuListener = new MenuListener(this);
        browser = new Browser(this);
        database = Executors.newSingleThreadExecutor(r -> new Thread(r, "AuctionFy database"));
        desk = new Desk(store, purse, hands, stones, announcer, main::add, this::later, System::currentTimeMillis, this::options, getLogger(), token, lastToken);
        later(this::adopt); // before anything else is asked
        market = new Market(this);
        bids = new Bids(this);
        IdentityMoves.start(this, this::move);
        getServer().getPluginManager().registerEvents(menuListener, this);
        getServer().getPluginManager().registerEvents(this, this);
        AuctionCommand command = new AuctionCommand(this);
        getCommand("ah").setExecutor(command);
        getCommand("ah").setTabCompleter(command);
        sched.globalTimer(this::drain, 1L);
        sched.globalTimer(this::second, 20L);
        sched.globalLater(desk::tick, 1L);
        language();
        getLogger().info("AuctionFy " + getDescription().getVersion() + ": " + (db.lite() ? "lots lie on this server" : "lots are shared, this server is \"" + server + "\""));
    }

    private Desk.Options options() {
        return new Desk.Options(getConfig().getDouble("tax", 0), getConfig().getLong("bids.most", 1_000_000_000), db.lite(), getConfig().getInt("history-days", 30));
    }

    /** What follows on the thread of the database. */
    private void later(Runnable task) {
        running.incrementAndGet();
        try {
            database.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException | Error e) {
                    getLogger().log(Level.SEVERE, "The auction could not finish something", e);
                } finally {
                    running.decrementAndGet();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            running.decrementAndGet(); // the server goes down; it is finished after the next start
        }
    }

    private void drain() {
        for (Runnable r = main.poll(); r != null; r = main.poll()) {
            try {
                r.run();
            } catch (RuntimeException e) {
                getLogger().log(Level.SEVERE, "The auction could not finish something", e);
            }
        }
    }

    @Override
    public void onDisable() {
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (database != null) { // what is on its way still gets there: the players are saved after this
            long end = System.currentTimeMillis() + 5000;
            while ((running.get() > 0 || !main.isEmpty()) && System.currentTimeMillis() < end) {
                drain();
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            boolean clean = running.get() == 0 && main.isEmpty() && desk != null && desk.idle();
            later(() -> {
                try {
                    store.clean(clean, token);
                } catch (IOException e) {
                    // it counts as a crash then, and that is made good
                }
            });
            database.shutdown();
            try {
                database.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (db != null) {
            db.close();
        }
        if (purse != null) {
            try {
                purse.close();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "data/money.txt could not be closed", e);
            }
        }
    }

    private void second() {
        menuListener.refresh();
        for (Player p : Bukkit.getOnlinePlayers()) { // his things may come only after his password
            if (!hands.came(p.getUniqueId()) && Login.passed(p)) {
                hands.come(p.getUniqueId());
                desk.name(p.getUniqueId(), p.getName());
                desk.enter(p.getUniqueId());
                hears(p.getUniqueId());
            }
        }
        UUID save = hands.next(System.currentTimeMillis());
        Player saved = save == null ? null : Bukkit.getPlayer(save);
        if (saved != null) {
            saved.saveData();
            desk.saved(save);
        }
        int every = Math.max(1, getConfig().getInt(db.lite() ? "storage.file.seconds" : "storage.mysql.seconds", 2));
        if (++seconds % every == 0) {
            desk.tick();
        }
        if (seconds % 3600 == 60) {
            desk.clean();
        }
    }

    /** He may have switched the sounds off on another server. */
    private void hears(UUID who) {
        later(() -> {
            try {
                boolean not = store.silent(who);
                main.add(() -> {
                    if (not) {
                        silent.add(who);
                    } else {
                        silent.remove(who);
                    }
                });
            } catch (IOException e) {
                // desk says that the database is away
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        hands.go(id);
        desk.leave(id);
        browser.forget(id);
        silent.remove(id);
    }

    /** StartyFy gives a player another id. The database is asked by its own thread, the journal of the coins by the main one. */
    private CompletableFuture<String> move(UUID from, UUID to) {
        CompletableFuture<String> out = new CompletableFuture<>();
        later(() -> {
            try {
                boolean moved = store.move(from, to);
                main.add(() -> {
                    try {
                        purse.move(from, to);
                        desk.poll();
                        out.complete(IdentityMoves.what("auction", moved));
                    } catch (IOException e) {
                        out.completeExceptionally(e);
                    }
                });
            } catch (IOException e) {
                out.completeExceptionally(e);
            }
        });
        return out;
    }

    // ---------------------------------------------------------------- where it lies

    private Db storage() {
        String type = getConfig().getString("storage.type", "file").toLowerCase(Locale.ROOT);
        if (type.equals("mysql") || type.equals("mariadb")) {
            String own = getConfig().getString("storage.server", "").replaceAll("[^A-Za-z0-9_-]", "");
            server = remember(own.substring(0, Math.min(32, own.length())));
            String url = "jdbc:mysql://" + getConfig().getString("storage.mysql.host", "127.0.0.1") + ":" + getConfig().getInt("storage.mysql.port", 3306) + "/" + getConfig().getString("storage.mysql.database", "")
                    + "?" + getConfig().getString("storage.mysql.options", "");
            String user = getConfig().getString("storage.mysql.user", "");
            String password = getConfig().getString("storage.mysql.password", "");
            String prefix = getConfig().getString("storage.mysql.prefix", "ah_").replaceAll("[^A-Za-z0-9_]", "");
            return new Db(() -> {
                driver("com.mysql.cj.jdbc.Driver");
                return DriverManager.getConnection(url, user, password);
            }, false, prefix);
        }
        if (!type.equals("file")) {
            getLogger().warning("config.yml, storage.type: \"" + type + "\" is neither file nor mysql, file is used");
        }
        File file = new File(getDataFolder(), "data/auction.db");
        file.getParentFile().mkdirs();
        return lite(file);
    }

    /** Of this run. The next one finds it in data/server.txt and knows that a name was its own. */
    private final String token = UUID.randomUUID().toString();
    private String lastToken = "";

    /** @param own the name from config.yml, "" = one is made up once and kept */
    private String remember(String own) {
        File file = new File(getDataFolder(), "data/server.txt");
        String name = own;
        try {
            byte[] text = SafeFile.read(file);
            String[] f = text == null ? new String[0] : new String(text, StandardCharsets.UTF_8).trim().split("\\s+");
            if (f.length == 2) {
                name = own.isEmpty() ? f[0] : own;
                lastToken = f[1];
            }
            name = name.isEmpty() ? "server-" + UUID.randomUUID().toString().substring(0, 8) : name;
            SafeFile.write(file, name + " " + token + "\n");
        } catch (IOException e) {
            getLogger().warning("data/server.txt cannot be written: " + e);
            name = name.isEmpty() ? "server-" + UUID.randomUUID().toString().substring(0, 8) : name;
        }
        return name;
    }

    /** This server had an auction for itself before: what is in it goes into the shared one. On the thread of the database. */
    private void adopt() {
        File file = new File(getDataFolder(), "data/auction.db");
        try {
            if (db.lite()) {
                store.clean(false, ""); // from now on there may be something open
                return;
            }
            if (!file.exists()) {
                return;
            }
            Db old = lite(file);
            int n;
            try {
                n = store.adopt(old);
            } finally {
                old.close();
            }
            if (n == -1) {
                getLogger().severe("This server has lots of its own in data/auction.db, and something in there is not finished. They are NOT in the shared auction. "
                        + "Start once more with storage.type: file, let the server run for a minute, stop it normally, and then switch to mysql again");
                return;
            }
            Files.move(file.toPath(), new File(file.getPath() + ".moved-" + System.currentTimeMillis()).toPath());
            if (n >= 0) {
                getLogger().info(n + " lots and waiting things of this server are in the shared auction now");
            }
        } catch (IOException e) {
            getLogger().severe("The lots of this server in data/auction.db could not go into the shared auction, the next start tries again: " + e.getMessage());
        }
    }

    private static Db lite(File file) {
        return new Db(() -> {
            driver("org.sqlite.JDBC");
            return DriverManager.getConnection("jdbc:sqlite:" + file.getPath());
        }, true, "ah_");
    }

    private static void driver(String type) throws SQLException {
        try {
            Class.forName(type);
        } catch (ClassNotFoundException e) {
            throw new SQLException("this server has no " + type, e);
        }
    }

    /** Which one of the linked servers this is. */
    public String server() {
        return server;
    }

    private void language() {
        String code = getConfig().getString("names.language", "ru_ru").toLowerCase(Locale.ROOT);
        if (code.isEmpty() || code.equals("en_us")) {
            return;
        }
        String version = Bukkit.getMinecraftVersion();
        boolean fetch = getConfig().getBoolean("names.fetch", true);
        Thread t = new Thread(() -> {
            language.load(new File(getDataFolder(), "data/names_" + code + ".json"), code, version, fetch, getLogger());
            main.add(goods::forget);
        }, "AuctionFy names");
        t.setDaemon(true);
        t.start();
    }

    // ---------------------------------------------------------------- files

    /** @return whether all of them are correct */
    public boolean reloadAll() {
        menuListener.closeAll(false);
        correct = true;
        reloadConfig();
        loadFiles();
        return correct;
    }

    private static List<String> files() {
        List<String> out = new ArrayList<>(List.of("config.yml", "categories.yml"));
        Collections.addAll(out, LOOKS);
        for (String t : TEXTS) {
            for (String l : LANGUAGES) {
                out.add(t + "_" + l + ".yml");
            }
        }
        return out;
    }

    /** Files of an older version: the new ones with the changes of the owner in them. The jar has the old originals. */
    private void upgrade() {
        for (String name : files()) {
            boolean texts = name.matches(".*_[a-z]{2}_[a-z]{2}\\.yml");
            List<String> lost = new ArrayList<>();
            File file = new File(getDataFolder(), name);
            try {
                File copy = Upgrade.file(file, texts ? "texts-version" : "file-version", v -> text("old/" + v + "/" + name), text(name), !texts, lost, t -> t);
                if (copy != null) {
                    getLogger().info(name + " is brought up to date, your own changes are in it. The old file is " + copy.getName());
                    if (!lost.isEmpty()) {
                        getLogger().warning(name + ": these changes of yours found no place in the new file, please set them again: " + String.join(", ", lost));
                    }
                    if (name.equals("config.yml")) {
                        reloadConfig();
                    }
                }
            } catch (InvalidConfigurationException e) {
                // reported when the file is read; it is brought up to date once it is correct
            } catch (IOException e) {
                getLogger().warning("Could not bring " + name + " up to date: " + e);
            }
        }
    }

    private String text(String name) throws IOException {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                throw new IOException(name + " is not in the jar");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void add(YamlConfiguration to, YamlConfiguration from) {
        from.getValues(true).forEach((k, v) -> {
            if (!(v instanceof org.bukkit.configuration.ConfigurationSection)) {
                to.set(k, v);
            }
        });
    }

    private void loadFiles() {
        upgrade();
        for (String name : files()) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String code = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        YamlConfiguration all = new YamlConfiguration();
        for (String t : TEXTS) {
            String file = t + "_" + code + ".yml";
            YamlConfiguration jar = bundled(getResource(file) != null ? file : t + "_en_en.yml");
            YamlConfiguration own = new File(getDataFolder(), file).exists() ? readFile(file) : null;
            if (own == null && getResource(file) == null) {
                getLogger().warning(file + " not found, the English texts are used for it");
            }
            add(all, jar);
            if (own != null) {
                add(all, own);
            }
        }
        messages = new Messages(all);
        List<String> problems = new ArrayList<>();
        Palette.load(getConfig().getConfigurationSection("style.palette"), bundled("config.yml").getConfigurationSection("style.palette"), problems);
        YamlConfiguration kinds = readFile("categories.yml");
        goods.load((kinds == null ? bundled("categories.yml") : kinds).getConfigurationSection("categories"), getConfig().getStringList("forbidden"), problems);
        problems.forEach(p -> getLogger().warning(p));
        YamlConfiguration look = new YamlConfiguration();
        for (String name : LOOKS) {
            YamlConfiguration own = readFile(name);
            add(look, own == null ? bundled(name) : own);
        }
        icons.load(look);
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
            getLogger().severe("config.yml: the settings of the jar are used until the file is correct.");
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

    /** Null when the file has a mistake; it is reported and never written over. */
    private YamlConfiguration readFile(String name) {
        try {
            return SafeFile.parse(Files.readAllBytes(new File(getDataFolder(), name).toPath()));
        } catch (IOException | InvalidConfigurationException e) {
            correct = false;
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

    // ---------------------------------------------------------------- what the parts need

    /** @param id "" = the one that is used now. @return null when it is not there */
    private Bank bank(String id) {
        String want = id.isEmpty() ? getConfig().getString("economy.provider", "auto").toLowerCase(Locale.ROOT) : id;
        for (Bank b : banks) {
            if ((want.equals("auto") || want.equals(b.id())) && b.available()) {
                return b;
            }
        }
        return null;
    }

    /** 1234567 -> 1 234 567 */
    public static String number(long n) {
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator(' ');
        return new DecimalFormat("#,##0", s).format(n);
    }

    /** The same with the sign of the money. */
    public String money(long coins) {
        return getConfig().getString("economy.format", "{amount}").replace("{amount}", number(coins));
    }

    /** How much time that is, two parts of it: "11 h 59 min". Raw, it goes into another text. */
    public String left(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        long[] parts = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        String[] names = {"days", "hours", "minutes", "seconds"};
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 4 && out.size() < 2; i++) {
            if (parts[i] > 0) {
                out.add(icons.line("time." + names[i], "n", String.valueOf(parts[i])));
            } else if (!out.isEmpty()) {
                break;
            }
        }
        return out.isEmpty() ? icons.line("time.seconds", "n", "0") : String.join(" ", out);
    }

    /** A line of the texts. @param item stands for {item}, may be null @param n stands for {n} */
    public void tell(CommandSender to, String path, ItemStack item, int n, String... values) {
        String raw = messages.raw(path, path);
        if (raw.isEmpty()) {
            return;
        }
        String[] all = java.util.Arrays.copyOf(values, values.length + 4);
        all[values.length] = "item";
        all[values.length + 1] = "\u0001";
        all[values.length + 2] = "n";
        all[values.length + 3] = String.valueOf(n);
        if (java.util.Arrays.asList(values).indexOf("n") % 2 == 0 && java.util.Arrays.asList(values).contains("n")) {
            all[values.length + 2] = "-";
        }
        OfflinePlayer viewer = to instanceof Player p ? p : null;
        Component line = Texts.component(Messages.format(viewer, raw.startsWith("{list}") ? "" : messages.raw("prefix", "")) + Messages.format(viewer, raw.replace("{list}", ""), all));
        to.sendMessage(item == null ? line : line.replaceText(b -> b.matchLiteral("\u0001").replacement(goods.name(item))));
    }

    /** A sound of config.yml: "entity.villager.yes 0.5 1.1" = the sound, how loud (0..1) and how high (0.5..2). */
    public record Tone(String key, float volume, float pitch) {

        /** Null when it is silent. Without numbers it is 0.5 loud at the usual height. */
        public static Tone of(String text) {
            String[] f = text == null ? new String[0] : text.trim().toLowerCase(Locale.ROOT).split("\\s+");
            if (f.length == 0 || f[0].isEmpty()) {
                return null;
            }
            return new Tone(f[0], number(f, 1, 0.5f, 0f, 1f), number(f, 2, 1f, 0.5f, 2f));
        }

        private static float number(String[] f, int i, float def, float min, float max) {
            try {
                return i < f.length ? Math.max(min, Math.min(max, Float.parseFloat(f[i].replace(',', '.')))) : def;
            } catch (NumberFormatException e) {
                return def;
            }
        }
    }

    @SuppressWarnings("deprecation")
    public void sound(Player p, String what) {
        Tone t = silent.contains(p.getUniqueId()) ? null : Tone.of(getConfig().getString("sounds." + what));
        if (t != null && t.volume() > 0) {
            p.playSound(p.getLocation(), t.key(), t.volume(), t.pitch());
        }
    }

    public boolean silent(UUID who) {
        return silent.contains(who);
    }

    public void silent(UUID who, boolean yes) {
        if (yes ? silent.add(who) : silent.remove(who)) {
            desk.sound(who, !yes);
        }
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public Icons icons() {
        return icons;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public Desk desk() {
        return desk;
    }

    public Browser browser() {
        return browser;
    }

    public Selling selling() {
        return selling;
    }

    public Goods goods() {
        return goods;
    }

    public Limits limits() {
        return limits;
    }

    public Announcer announcer() {
        return announcer;
    }

    public MarketActions market() {
        return market;
    }

    public BidActions bids() {
        return bids;
    }

    public SystematicStones stones() {
        return stones;
    }
}
