package me.tearsmilk.buyerfy;

import me.tearsmilk.buyerfy.api.BuyerRotateEvent;
import me.tearsmilk.buyerfy.api.BuyerSeasonRotateEvent;
import me.tearsmilk.buyerfy.command.Aliases;
import me.tearsmilk.buyerfy.command.BuyerCommand;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.core.SaleLog;
import me.tearsmilk.buyerfy.economy.BuiltInEconomy;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.economy.EconomyService;
import me.tearsmilk.buyerfy.gui.AdminMenu;
import me.tearsmilk.buyerfy.gui.Icons;
import me.tearsmilk.buyerfy.gui.MenuListener;
import me.tearsmilk.buyerfy.gui.Menus;
import me.tearsmilk.buyerfy.hook.MenuExporter;
import me.tearsmilk.buyerfy.hook.PapiExpansion;
import me.tearsmilk.buyerfy.npc.Spots;
import me.tearsmilk.buyerfy.sell.Catalog;
import me.tearsmilk.buyerfy.sell.Matcher;
import me.tearsmilk.buyerfy.sell.Places;
import me.tearsmilk.buyerfy.sell.Seller;
import me.tearsmilk.buyerfy.sell.Settler;
import me.tearsmilk.buyerfy.util.Edits;
import me.tearsmilk.buyerfy.util.IdentityMoves;
import me.tearsmilk.buyerfy.util.Messages;
import me.tearsmilk.buyerfy.util.OwnerFiles;
import me.tearsmilk.buyerfy.util.Palette;
import me.tearsmilk.buyerfy.util.SafeFile;
import me.tearsmilk.buyerfy.util.SavedItems;
import me.tearsmilk.buyerfy.util.Sched;
import me.tearsmilk.buyerfy.util.Upgrade;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.stream.Collectors;

/** BuyerFy (fy-13) by tearsmilk. */
public final class BuyerFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private SaleLog log;
    private Market market;
    private volatile Catalog catalog;
    private volatile Matcher matcher;
    private volatile Matcher seasonMatcher;
    private volatile Matcher allSeasonMatcher;
    private SavedItems saved;
    private Places places;
    private Seller seller;
    private Settler settler;
    private Spots spots;
    private Icons icons;
    private Menus menus;
    private me.tearsmilk.buyerfy.gui.Hub hub;
    private me.tearsmilk.buyerfy.sell.DailyDeal dailyDeal;
    private me.tearsmilk.buyerfy.offers.Offers offers;
    private me.tearsmilk.buyerfy.stages.Stages stages;
    private me.tearsmilk.buyerfy.trade.Trade trade;
    private me.tearsmilk.buyerfy.multipliers.Multipliers multipliers;
    private me.tearsmilk.buyerfy.black.Black black;
    private AdminMenu adminMenu;
    private MenuListener menuListener;
    private Aliases aliases;
    private Edits edits;
    private MenuExporter exporter;
    /** Everything that waits for the disk. */
    private ExecutorService writer;
    private volatile boolean lines;
    private long lastSave;
    private volatile String position = "";
    private boolean ready;
    /** Where the log was when the server started, and whether it is being stopped properly. */
    private String run = "";
    private boolean clean;
    private volatile List<Map.Entry<String, Double>> top = new ArrayList<>();
    private volatile long topTime;
    private volatile String topOf = "-";
    /** The last ones without a mistake. */
    private volatile FileConfiguration settings;
    private YamlConfiguration lastItems;
    private YamlConfiguration lastSeason;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "BuyerFy files"));
        sched = new Sched(this);
        log = new SaleLog(new File(getDataFolder(), "sales"));
        economy = new EconomyService(getDataFolder(), getLogger());
        OwnerFiles files = new OwnerFiles(getLogger());
        saved = new SavedItems(new File(getDataFolder(), "saved.yml"), files);
        places = new Places(this);
        seller = new Seller(this);
        settler = new Settler(this);
        spots = new Spots(this, files);
        icons = new Icons(this);
        menus = new Menus(this);
        hub = new me.tearsmilk.buyerfy.gui.Hub(this);
        try {
            dailyDeal = new me.tearsmilk.buyerfy.sell.DailyDeal(this, new me.tearsmilk.buyerfy.core.Daily(new File(getDataFolder(), "daily.log"), t -> getLogger().warning(t)));
        } catch (IOException e) {
            throw new IllegalStateException("daily.log cannot be read: " + e.getMessage(), e);
        }
        adminMenu = new AdminMenu(this);
        menuListener = new MenuListener(this);
        edits = new Edits(this);
        exporter = new MenuExporter(this);
        market = new Market(this::write, new Random());

        loadFiles();
        market.prepare(catalog.rules, catalog.goods);
        restore();
        economy.builtIn().log(this::balance);
        market.configure(catalog.rules, catalog.goods, catalog.season, Clock.now());
        index();
        market.tick(Clock.now()).forEach(this::changed);
        spots.load();
        ready = true;
        save();

        IdentityMoves.start(this, (from, to) -> {
            settler.settle(from); // only the balances as they are now can tell
            settler.settle(to);
            boolean sales = market.move(from, to);
            boolean money = economy.builtIn().move(from, to);
            boolean deal;
            try {
                deal = dailyDeal.daily().move(from, to);
            } catch (IOException e) {
                getLogger().warning("daily.log: the daily deal of " + from + " could not move to " + to + ": " + e.getMessage());
                deal = false;
            }
            boolean special = offers != null && offers.move(from, to); // the lambda may run before the offers have started
            boolean stage = stages != null && stages.move(from, to);
            boolean trading = trade != null && trade.move(from, to);
            boolean boosts = multipliers != null && multipliers.move(from, to);
            boolean market = black != null && black.move(from, to);
            return CompletableFuture.completedFuture(IdentityMoves.what("money", money, "sales and limits", sales, "daily deal", deal, "special offers", special, "trade stages", stage, "black market", market, "trade", trading, "multipliers", boosts));
        });
        stages = me.tearsmilk.buyerfy.stages.Stages.start(this);
        trade = me.tearsmilk.buyerfy.trade.Trade.start(this);
        offers = me.tearsmilk.buyerfy.offers.Offers.start(this); // after the moves: a UUID has moved before its join listener asks
        black = me.tearsmilk.buyerfy.black.Black.start(this);
        multipliers = me.tearsmilk.buyerfy.multipliers.Multipliers.start(this);
        for (Listener l : new Listener[] {settler, menuListener, spots}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        BuyerCommand executor = new BuyerCommand(this);
        getCommand("buyerfy").setExecutor(executor);
        getCommand("buyerfy").setTabCompleter(executor);
        aliases = new Aliases(this, getCommand("buyerfy"));
        sched.globalLater(aliases::apply, 1L); // other plugins have theirs by then
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(this).register();
        }
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            sched.entity(p, () -> settler.check(p));
        }
        settler.settle(BuiltInEconomy.class); // nobody has earned anything else yet; other economies may still be loading
        sched.globalLater(settler::settle, 60L);
        sched.globalTimer(this::second, 20L);
        getLogger().info("BuyerFy " + getDescription().getVersion() + ": " + catalog.goods.size() + " goods in " + catalog.categories.size() + " categories, "
                + (catalog.season == null ? 0 : catalog.season.size()) + " seasonal" + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (offers != null) {
            offers.close(); // before the writer and the economy are done
        }
        if (black != null) {
            black.close();
        }
        if (trade != null) {
            trade.close();
        }
        if (multipliers != null) {
            multipliers.close();
        }
        if (stages != null) {
            stages.close();
        }
        if (dailyDeal != null) {
            dailyDeal.daily().close();
        }
        if (aliases != null) {
            aliases.remove();
        }
        if (spots != null) {
            spots.clear();
        }
        if (writer != null) {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(20, TimeUnit.SECONDS)) {
                    getLogger().severe("The files were not written in time. Nothing is lost: the next start reads sales/*.log.");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (ready) {
            try {
                settler.saveAll();
                clean = true;
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "The players could not be saved here, the next start compares their inventories with their sales", e);
            }
            market.unsaved();
            store();
            log.close();
        }
    }

    // ---------------------------------------------------------------- time

    private void second() {
        long now = Clock.now();
        market.tick(now).forEach(this::changed);
        spots.tick();
        menuListener.refresh();
        if (lines) {
            lines = false;
            writer.execute(() -> {
                try {
                    log.flush();
                } catch (IOException e) {
                    getLogger().log(Level.WARNING, "sales/*.log is not on the disk yet", e);
                }
            });
        }
        if (System.nanoTime() - lastSave > 60_000_000_000L) {
            save();
            settler.settle();
            int days = getConfig().getInt("history.keep-days", 60);
            if (days > 0) {
                writer.execute(() -> log.forget(days, now, position));
            }
        }
    }

    private void changed(Market.Change change) {
        if (ready) {
            save();
        }
        if (change == Market.Change.ROTATION) {
            Bukkit.getPluginManager().callEvent(new BuyerRotateEvent(market.prices(false)));
            announce("rotation", "count", String.valueOf(market.prices(false).size()));
        } else if (change == Market.Change.HOT) {
            Goods g = market.goods(market.hot(), false);
            announce("hot", "item", g == null ? "" : name(g, false), "bonus", number(catalog.rules.hotBonus));
        } else {
            index();
            Bukkit.getPluginManager().callEvent(new BuyerSeasonRotateEvent(market.prices(true)));
            announce("season", "items", market.prices(true).keySet().stream().map(k -> name(market.goods(k, true), true)).collect(Collectors.joining("{#soft}, ")));
        }
    }

    /** config.yml, announce.KIND: all, nearby (a buyer stands near) or none. */
    private void announce(String kind, String... values) {
        String who = getConfig().getString("announce." + kind, "all").toLowerCase(Locale.ROOT);
        if (who.equals("none") || who.equals("false") || !ready) {
            return;
        }
        double radius = getConfig().getDouble("announce.radius", 48);
        for (Player p : Bukkit.getOnlinePlayers()) {
            sched.entity(p, () -> {
                if (!who.equals("nearby") || spots.near(p.getLocation(), radius)) {
                    messages.sendList(p, "announce." + kind, values);
                }
            });
        }
    }

    // ---------------------------------------------------------------- the disk

    /** One line of the journal. Called while the market or an account is locked. */
    private void write(String line) throws IOException {
        try {
            log.append(line, Clock.now());
            lines = true;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "sales/*.log could not be written, is the disk full? Until it works nobody can sell anything", e);
            throw e;
        }
    }

    private void balance(String[] change) {
        try {
            String[] f = new String[change.length + 1];
            f[0] = "B";
            System.arraycopy(change, 0, f, 1, change.length);
            write(SaleLog.line((Object[]) f));
        } catch (IOException e) {
            economy.builtIn().saveSoon(); // then the file itself has to know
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
            List<String> bad = market.load(y);
            from = y.getString("log", "");
            crashed = file.exists() && !y.getBoolean("stopped", false) ? y.getString("run", from) : null;
            if (!bad.isEmpty()) {
                getLogger().severe("data.yml: could not read " + bad + ". The old file is kept as " + SafeFile.copy(file, SafeFile.read(file), "broken").getName());
            }
        } catch (IOException | InvalidConfigurationException e) {
            crashed = "";
            getLogger().severe("data.yml cannot be read, what is known is taken from sales/*.log instead: " + e.getMessage());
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
                            economy.builtIn().restore(java.util.Arrays.copyOfRange(f, 1, f.length));
                        }
                    } else {
                        market.replay(f);
                    }
                    n[0]++;
                } catch (RuntimeException e) {
                    n[1]++; // cut off by the crash
                }
            });
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "sales/*.log could not be read", e);
        }
        if (crashed != null) {
            getLogger().info("The server was not stopped properly: " + n[0] + " lines of sales/*.log are taken over" + (n[1] > 0 ? ", " + n[1] + " cannot be read" : "") + ".");
            try {
                log.replay(crashed, f -> {
                    try {
                        market.doubt(f);
                    } catch (RuntimeException e) {
                        // counted above
                    }
                });
            } catch (IOException | RuntimeException e) {
                getLogger().log(Level.SEVERE, "sales/*.log could not be read", e);
            }
        }
        try {
            run = log.position(Clock.now());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "sales/*.log cannot be written, nobody can sell anything", e);
        }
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
        for (int i = 0; i < 50 && y == null; i++) { // sales take a moment, there is a gap between two of them
            y = market.snapshot(() -> {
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
        if (y == null || y.getString("log") == null) {
            market.unsaved();
            return;
        }
        if (!economy.builtIn().save()) { // before data.yml: from then on the older lines, with the balances in them, are not read any more
            market.unsaved();
            return;
        }
        y.set("run", run);
        y.set("stopped", clean);
        try {
            SafeFile.write(new File(getDataFolder(), "data.yml"), y.saveToString());
            position = y.getString("log");
        } catch (IOException e) {
            market.unsaved();
            getLogger().severe("data.yml could not be written, is the disk full? " + e);
        }
    }

    public void io(Runnable task) {
        writer.execute(task);
    }

    // ---------------------------------------------------------------- the files of the owner

    public void reloadAll() {
        menuListener.closeAll(false);
        economy.builtIn().reload();
        apply();
        spots.load();
        aliases.apply();
        if (offers != null) {
            offers.reload();
        }
        if (stages != null) {
            stages.reload();
        }
        if (black != null) {
            black.reload();
        }
        if (trade != null) {
            trade.reload();
        }
        if (multipliers != null) {
            multipliers.reload();
        }
    }

    /** After a change of a file: prices that still fit stay, the week goes on. */
    public void apply() {
        reloadConfig();
        loadFiles();
        market.configure(catalog.rules, catalog.goods, catalog.season, Clock.now());
        index();
        save();
    }

    private void index() {
        boolean onlyPlain = getConfig().getBoolean("sell.only-plain-items", true);
        matcher = new Matcher(catalog.goods, onlyPlain, saved::get);
        List<Goods> season = new ArrayList<>();
        for (String key : market.prices(true).keySet()) {
            season.add(market.goods(key, true));
        }
        seasonMatcher = new Matcher(season, onlyPlain, saved::get);
        List<Goods> all = new ArrayList<>(season);
        if (catalog.season != null) {
            catalog.season.stream().filter(g -> season.stream().noneMatch(s -> s.key.equals(g.key))).forEach(all::add);
        }
        allSeasonMatcher = new Matcher(all, onlyPlain, saved::get);
    }

    /** Files of the version before: the new look with the changes of the owner in it, the old file stays beside it. */
    private void upgrade() {
        for (String name : new String[] {"config.yml", "menus.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            boolean texts = name.startsWith("messages");
            List<String> lost = new ArrayList<>();
            try {
                String key = texts ? "texts-version" : "file-version";
                String before = text("old/" + Upgrade.version(new File(getDataFolder(), name), key) + "/" + name); // the original of the version he has
                File copy = Upgrade.file(new File(getDataFolder(), name), key, before, text(name), !texts, lost);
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

    /** A file of the jar as text, null when there is none. */
    private String text(String name) throws IOException {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n = in.read(part); n > 0; n = in.read(part)) {
                out.write(part, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void loadFiles() {
        upgrade();
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml", "items.yml", "season.yml", "menus.yml"}) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
        }
        YamlConfiguration texts = read(file);
        texts = texts == null ? bundled(file) : texts;
        texts.setDefaults(bundled(getResource(file) != null ? file : "messages_en_en.yml"));
        messages = new Messages(texts);
        List<String> colors = new ArrayList<>();
        Palette.load(getConfig().getConfigurationSection("style.palette"), bundled("config.yml").getConfigurationSection("style.palette"), colors);
        Palette.buyer(getConfig().getString("buyer-name", "Скупщик"));
        colors.forEach(p -> getLogger().warning(p));
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D));
        saved.load();
        YamlConfiguration items = read("items.yml");
        YamlConfiguration look = read("menus.yml");
        icons.load(look == null ? bundled("menus.yml") : look);
        YamlConfiguration season = read("season.yml");
        lastItems = items != null ? items : lastItems != null ? lastItems : bundled("items.yml");
        lastSeason = season != null ? season : lastSeason != null ? lastSeason : bundled("season.yml");
        Catalog next = new Catalog(getConfig(), lastItems, lastSeason, saved::get);
        if (season == null) {
            next.season = null; // the goods of this week go on, also over a restart
            getLogger().severe("season.yml: the seasonal goods of this week stay as they are until the file is correct.");
        }
        List<String> daily = new ArrayList<>();
        dailyDeal.daily().rules(me.tearsmilk.buyerfy.sell.DailyDeal.rules(getConfig().getConfigurationSection("daily"),
                me.tearsmilk.buyerfy.sell.DailyDeal.zone(getConfig().getString("time-zone", "")), daily));
        daily.forEach(p -> getLogger().warning(p));
        next.problems.forEach(p -> getLogger().warning(p));
        catalog = next;
    }

    /** With a mistake in it the settings from before go on; Bukkit alone would fall back to the bundled ones without a word. */
    @Override
    public void reloadConfig() {
        YamlConfiguration now = read("config.yml");
        if (now == null) {
            if (settings != null) {
                getLogger().severe("config.yml: the settings from before the mistake go on.");
                return;
            }
            getLogger().severe("config.yml: the settings of the jar are used until the file is correct, also the economy, limits and language of the jar.");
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
    public YamlConfiguration read(String name) {
        try {
            return SafeFile.parse(Files.readAllBytes(new File(getDataFolder(), name).toPath()));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    public YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    /** The best sellers of the usual currency. Holograms ask for every place alone and all the time, so it is a few seconds old. */
    public List<Map.Entry<String, Double>> top() {
        Economy e = economy.resolve("");
        String id = e == null ? "" : e.id();
        if (!id.equals(topOf) || System.nanoTime() - topTime > 5_000_000_000L) {
            top = market.top(id, 100);
            topTime = System.nanoTime();
            topOf = id;
        }
        return top;
    }

    // ---------------------------------------------------------------- texts everybody needs

    /** 1234.5 -> 1 234.5; a piece of dirt may cost so little that it needs a third digit. */
    public static String number(double n) {
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator(' ');
        return new DecimalFormat(Math.abs(n) < 0.01 ? "0.####" : Math.abs(n) < 0.1 ? "0.###" : "#,##0.##", s).format(n);
    }

    public String money(Economy e, double sum) {
        String format = getConfig().getString("economy.format." + (e == null ? "builtin" : e.id())); // an older file does not know all of them, the jar does
        return (format == null ? "{amount}" : format).replace("{amount}", number(sum));
    }

    /** A price in the currency of these goods. */
    public String money(Goods g, double sum) {
        return money(economy.resolve(g.currency), sum);
    }

    /** Raw, with colour codes. */
    public String name(Goods g, boolean season) {
        if (g == null) {
            return "?";
        }
        String text = messages.raw("items." + g.key, null);
        if (text != null) {
            return text;
        }
        ItemStack item = icons.goods(g);
        if (g.match != Goods.Match.PLAIN && item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        String id = (g.match == Goods.Match.PLAIN ? g.item : g.key).toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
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

    public void sound(Player p, String what) {
        String key = getConfig().getString("sounds." + what, "");
        if (!key.isEmpty()) {
            p.playSound(p.getLocation(), key, 0.7f, what.equals("refused") ? 0.8f : 1.2f);
        }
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

    public Market market() {
        return market;
    }

    public SaleLog log() {
        return log;
    }

    public Catalog catalog() {
        return catalog;
    }

    public Matcher matcher() {
        return matcher;
    }

    public Matcher seasonMatcher() {
        return seasonMatcher;
    }

    /** Also those of other weeks. */
    public Matcher allSeasonMatcher() {
        return allSeasonMatcher;
    }

    public SavedItems saved() {
        return saved;
    }

    public Places places() {
        return places;
    }

    public Seller seller() {
        return seller;
    }

    public Settler settler() {
        return settler;
    }

    public Spots spots() {
        return spots;
    }

    public Icons icons() {
        return icons;
    }

    public me.tearsmilk.buyerfy.gui.Hub hub() {
        return hub;
    }

    /** Goods keys (large letters, the form of till/Goods.item) of items.yml, season.yml and both pools of trade. */
    public java.util.Collection<String> goodsKeys() {
        if (trade != null) {
            return trade.keys();
        }
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (Goods g : catalog.goods) {
            out.add(g.match == Goods.Match.PLAIN ? g.item.toUpperCase(Locale.ROOT) : g.key);
        }
        return out;
    }

    public me.tearsmilk.buyerfy.multipliers.Multipliers multipliers() {
        return multipliers;
    }

    public me.tearsmilk.buyerfy.trade.Trade trade() {
        return trade;
    }

    public me.tearsmilk.buyerfy.black.Black black() {
        return black;
    }

    public me.tearsmilk.buyerfy.stages.Stages stages() {
        return stages;
    }

    public me.tearsmilk.buyerfy.offers.Offers offers() {
        return offers;
    }

    public me.tearsmilk.buyerfy.sell.DailyDeal dailyDeal() {
        return dailyDeal;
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

    public MenuExporter exporter() {
        return exporter;
    }
}
