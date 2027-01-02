package me.tearsmilk.systematic;

import me.tearsmilk.systematic.api.Systematic;
import me.tearsmilk.systematic.chest.ChestBook;
import me.tearsmilk.systematic.command.PebblesCommand;
import me.tearsmilk.systematic.command.SystematicCommand;
import me.tearsmilk.systematic.command.TradeCommand;
import me.tearsmilk.systematic.exchange.Ledger;
import me.tearsmilk.systematic.exchange.Trades;
import me.tearsmilk.systematic.gui.Icons;
import me.tearsmilk.systematic.gui.MenuListener;
import me.tearsmilk.systematic.gui.PebbleMenus;
import me.tearsmilk.systematic.money.Bank;
import me.tearsmilk.systematic.money.OwnBank;
import me.tearsmilk.systematic.money.StartyBank;
import me.tearsmilk.systematic.money.VaultBank;
import me.tearsmilk.systematic.pebble.PebbleMechanic;
import me.tearsmilk.systematic.trade.Requests;
import me.tearsmilk.systematic.trade.TradeListener;
import me.tearsmilk.systematic.trade.TradeService;
import me.tearsmilk.systematic.util.IdentityMoves;
import me.tearsmilk.systematic.util.Messages;
import me.tearsmilk.systematic.util.Palette;
import me.tearsmilk.systematic.util.SafeFile;
import me.tearsmilk.systematic.util.PapiExpansion;
import me.tearsmilk.systematic.util.Sched;
import me.tearsmilk.systematic.util.Upgrade;
import org.bukkit.command.CommandExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Systematic (fy-16) by tearsmilk: the mechanics of the server, for other plugins through {@link Systematic}. */
public final class SystematicPlugin extends JavaPlugin {

    private static final String PEBBLES = "mechanics/pebbles.yml";
    private static final String TRADE = "mechanics/trade.yml";
    private static final String TITLES = "mechanics/titles.yml";
    private static final String EXCHANGE = "mechanics/exchange.yml";
    private static final String TRAPS = "traps/config.yml";
    private static final String TRAP_TEXTS = "traps/messages.yml";
    private static final String ITEMS = "items/config.yml";
    private static final String ITEM_TEXTS = "items/messages.yml";
    private final me.tearsmilk.systematic.combat.CombatItems combat = new me.tearsmilk.systematic.combat.CombatItems();
    private me.tearsmilk.systematic.combat.CombatListener combatListener;
    private me.tearsmilk.systematic.trap.TrapMechanic traps;
    private me.tearsmilk.systematic.trap.TrapListener trapListener;
    private me.tearsmilk.systematic.bourse.Bourse bourse;
    private YamlConfiguration exchangeSettings;
    private me.tearsmilk.systematic.title.TitleBook titleBook;
    private me.tearsmilk.systematic.title.TitleMechanic titles;
    private boolean titlesRead;
    private boolean trapsRead;
    private boolean itemsRead;
    private Sched sched;
    private volatile Messages messages;
    private Icons icons;
    private MenuListener menuListener;
    private Ledger ledger;
    private List<Bank> banks;
    private PebbleMechanic pebbles;
    private PebbleMenus pebbleMenus;
    /** The disk may be slow, the server does not wait for it. */
    private ExecutorService writer;
    private volatile FileConfiguration settings;
    /** The last one without a mistake. */
    private YamlConfiguration pebbleSettings;
    private YamlConfiguration tradeSettings;
    private TradeService trades;
    private me.tearsmilk.systematic.credits.CreditsService credits;
    private boolean correct;
    /** What was wrong at the last reading of the files, for the one who asked: "config.yml: ...". */
    private final List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            ledger = new Ledger(new File(getDataFolder(), "data/exchange.txt"), getLogger());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "data/exchange.txt cannot be read. Nothing works until that is solved, and nothing is written over", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            titleBook = new me.tearsmilk.systematic.title.TitleBook(new File(getDataFolder(), "data/titles.txt"), getLogger());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "data/titles.txt cannot be read. Nothing works until that is solved, and nothing is written over", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        titles = new me.tearsmilk.systematic.title.TitleMechanic(this, titleBook);
        traps = new me.tearsmilk.systematic.trap.TrapMechanic(this);
        sched = new Sched(this);
        icons = new Icons(this);
        menuListener = new MenuListener(this);
        banks = List.of(new StartyBank(), new VaultBank(), new OwnBank(ledger));
        loadChests();
        writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "Systematic files"));
        loadFiles();
        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("pebbles", ledger.move(from, to), "chests", book.move(from, to), "titles", titleBook.move(from, to)))); // before our own join
        Trades money = new Trades(ledger, this::bank, getLogger());
        Requests requests = new Requests();
        trades = new TradeService(this, ledger.trades(), money);
        trades.start();
        getServer().getPluginManager().registerEvents(new TradeListener(this, trades, requests), this); // first: things of a trade are back before the pebbles are counted
        pebbles = new PebbleMechanic(this, ledger, book, money);
        pebbles.load(pebbleSettings);
        pebbleMenus = new PebbleMenus(this);
        getServer().getPluginManager().registerEvents(menuListener, this);
        command("systematic", new SystematicCommand(this));
        command("shtuka", new PebblesCommand(this));
        command("trade", new TradeCommand(this, trades, ledger.trades(), requests));
        credits = new me.tearsmilk.systematic.credits.CreditsService(this, ledger);
        bourse = new me.tearsmilk.systematic.bourse.Bourse(this, ledger, money, credits);
        bourse.load(exchangeSettings);
        getServer().getPluginManager().registerEvents(bourse, this);
        sched.globalLater(() -> {
            bourse.recover();
            money.payAll();
        }, 1L);
        getServer().getPluginManager().registerEvents(titles, this);
        getServer().getPluginManager().registerEvents(new me.tearsmilk.systematic.title.TagPlaces(this, titles), this);
        command("tituls", new me.tearsmilk.systematic.command.TitlesCommand(this, titles, new me.tearsmilk.systematic.title.TitleMenu(this, titles)));
        command("credits", new me.tearsmilk.systematic.command.CreditsCommand(this, credits));
        traps.recover();
        trapListener = new me.tearsmilk.systematic.trap.TrapListener(this, traps);
        getServer().getPluginManager().registerEvents(trapListener, this);
        command("trap", new me.tearsmilk.systematic.trap.TrapCommand(traps, this::reloadAll));
        me.tearsmilk.systematic.trap.TrapRecipe.install(traps, getLogger());
        traps.ready(true);
        combatListener = new me.tearsmilk.systematic.combat.CombatListener(this, combat);
        getServer().getPluginManager().registerEvents(combatListener, this);
        combat.installRecipes(getLogger());
        Systematic.traps(traps);
        sched.globalTimer(trades::tick, 5L);
        Systematic.pebbles(pebbles);
        Systematic.credits(credits);
        Systematic.titles(titles);
        Values values = new Values(pebbles);
        values.titleRarity = id -> titles.rules().get(id) == null ? "" : titles.rules().get(id).rarity().name();
        values.titleCount = who -> titleBook.collection(who).size();
        values.bourse = () -> bourse;
        command("exchange", new me.tearsmilk.systematic.bourse.gui.BourseCommand(this, new me.tearsmilk.systematic.bourse.gui.BourseMenus(this)));
        Systematic.values(values::of);
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            sched.globalLater(() -> new PapiExpansion(this).register(), 1L);
        }
        sched.globalLater(pebbles::checkChests, 1L);
        sched.globalTimer(this::second, 20L);
        getLogger().info("Systematic " + getDescription().getVersion() + ": pebbles " + (pebbles.isReady() ? "on" : "off"));
    }

    private void command(String name, CommandExecutor how) {
        getCommand(name).setExecutor(how); // it completes as well
    }

    @Override
    public void onDisable() {
        Systematic.pebbles(null);
        Systematic.credits((me.tearsmilk.systematic.api.Credits) null);
        Systematic.titles(null);
        Systematic.values(null);
        Systematic.traps(null);
        if (traps != null) {
            traps.ready(false);
            traps.removeAll(); // the blocks go back at once, the journal is left empty
        }
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (pebbles != null) {
            trades.close(); // the players are saved after this
        }
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (pebbles != null) {
            saveChests();
        }
        if (titleBook != null) {
            try {
                titleBook.close();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "data/titles.txt could not be closed", e);
            }
        }
        if (ledger != null) {
            try {
                ledger.close();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "data/exchange.txt could not be closed", e);
            }
        }
    }

    private void second() {
        menuListener.refresh();
        pebbles.second();
        trapListener.second();
        trades.second();
        if (bourse != null) {
            bourse.second();
        }
        writer.execute(() -> {
            try {
                ledger.sync();
            } catch (IOException e) {
                getLogger().log(Level.WARNING, "data/exchange.txt is not on the disk yet", e);
            }
            saveChests();
        });
    }

    // ---------------------------------------------------------------- files

    /** @return whether all of them are correct */
    public boolean reloadAll() {
        menuListener.closeAll(false);
        correct = true; // before config.yml is read: its mistake counts too
        errors.clear();
        reloadConfig();
        loadFiles();
        pebbles.load(pebbleSettings);
        me.tearsmilk.systematic.trap.TrapRecipe.install(traps, getLogger());
        getServer().getOnlinePlayers().forEach(trapListener::refresh);
        combat.installRecipes(getLogger());
        getServer().getOnlinePlayers().forEach(combatListener::refresh);
        return correct;
    }

    private final ChestBook book = new ChestBook();

    private void loadChests() {
        try {
            byte[] text = SafeFile.read(new File(getDataFolder(), "data/chests.txt"));
            int bad = text == null ? 0 : book.load(List.of(new String(text, StandardCharsets.UTF_8).split("\n")));
            if (bad > 0) {
                getLogger().warning("data/chests.txt: " + bad + " lines cannot be read, those chests are counted again when somebody is near them");
            }
        } catch (IOException e) {
            getLogger().warning("data/chests.txt cannot be read, chests are counted again when somebody is near them: " + e);
        }
    }

    /** A second old at most; the blocks themselves know better after a crash. */
    private synchronized void saveChests() {
        String text = book.text();
        if (text != null) {
            try {
                SafeFile.write(new File(getDataFolder(), "data/chests.txt"), text);
            } catch (IOException e) {
                book.again();
                getLogger().warning("data/chests.txt cannot be written: " + e);
            }
        }
    }

    /** Files of an older version: the new ones with the changes of the owner in them. The jar has the old originals. */
    private void upgrade() {
        for (String name : new String[] {"config.yml", "menus.yml", PEBBLES, TRADE, TITLES, EXCHANGE, TRAPS, ITEMS, "messages_ru_ru.yml", "messages_en_en.yml", TRAP_TEXTS, ITEM_TEXTS}) {
            boolean texts = name.startsWith("messages") || name.endsWith("/messages.yml");
            List<String> lost = new ArrayList<>();
            String key = texts ? "texts-version" : "file-version";
            File file = new File(getDataFolder(), name);
            try {
                if (name.equals(PEBBLES) && file.exists()) { // before the merge, so that his list without them counts as his own
                    String text = Files.readString(file.toPath());
                    String next = Upgrade.unblockAuction(text);
                    if (next != text) {
                        me.tearsmilk.systematic.util.SafeFile.write(file, next);
                        getLogger().info(PEBBLES + ": /ah sell and /auction sell are not blocked any more, the auction takes pebbles itself");
                    }
                }
                Map<String, Object> moved = name.equals(TRAPS) || name.equals(TRAP_TEXTS) ? trapsMoved(file, name, key) : Map.of();
                File copy = Upgrade.file(file, key, v -> text("old/" + v + "/" + name), text(name), !texts, lost);
                if (copy != null && !moved.isEmpty()) { // version 1 had one trap: its settings go to types.trap1
                    String next = Files.readString(file.toPath());
                    for (Map.Entry<String, Object> m : moved.entrySet()) {
                        next = Upgrade.put(next, m.getKey(), m.getValue(), lost);
                    }
                    lost.removeIf(l -> moved.keySet().stream().anyMatch(k -> k.startsWith(l) || l.startsWith(trapsOld(k))));
                    SafeFile.write(file, next);
                }
                if (copy != null && name.equals(TRAPS) && !new File(getDataFolder(), "traps/trap_two.schem").exists()) {
                    saveResource("traps/trap_two.schem", false);
                }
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

    /** Where the keys of version 1 of traps/config.yml and traps/messages.yml live now. */
    private static String trapsNew(String old) {
        if (old.startsWith("item.") || old.startsWith("recipe.")) {
            return "types.trap1." + (old.startsWith("item.") ? old.substring(5) : old);
        }
        if (old.matches("trap\\.(width|height|block|shape|anchor|duration|cooldown)")) {
            return "types.trap1." + old.substring(5);
        }
        return null;
    }

    /** The key of version 1 for a key of today that {@link #trapsNew} made. */
    private static String trapsOld(String now) {
        String rest = now.substring("types.trap1.".length());
        return rest.startsWith("recipe.") ? rest : rest.matches("material|glow|model") ? "item." + rest : "trap." + rest;
    }

    /** What the owner changed in version 1 of a traps file, at the keys of today. */
    private Map<String, Object> trapsMoved(File file, String name, String key) {
        try {
            byte[] content = SafeFile.read(file);
            if (content == null || SafeFile.parse(content).getInt(key, 1) != 1) {
                return Map.of();
            }
            Map<String, Object> out = new java.util.LinkedHashMap<>();
            Upgrade.changed(SafeFile.text(content), text("old/1/" + name)).forEach((k, v) -> {
                String to = trapsNew(k);
                if (to != null) {
                    out.put(to, v);
                }
            });
            return out;
        } catch (IOException | InvalidConfigurationException e) {
            return Map.of();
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

    /** The mistakes found by the last {@link #reloadAll}. */
    public List<String> errors() {
        return new ArrayList<>(errors);
    }

    private void loadFiles() {
        upgrade();
        if (!new File(getDataFolder(), TRAPS).exists()) { // the shapes of the traps, only with the first config: a file he took out stays out
            for (String shape : new String[] {"traps/trap_one.schem", "traps/trap_two.schem"}) {
                if (!new File(getDataFolder(), shape).exists()) {
                    saveResource(shape, false);
                }
            }
        }
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml", "menus.yml", PEBBLES, TRADE, TITLES, EXCHANGE, TRAPS, TRAP_TEXTS, ITEMS, ITEM_TEXTS}) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        String file = "messages_" + getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT) + ".yml";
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
        YamlConfiguration look = readFile("menus.yml");
        icons.load(look == null ? bundled("menus.yml") : look);
        YamlConfiguration now = readFile(PEBBLES);
        if (now != null) {
            pebbleSettings = now;
        } else if (pebbleSettings == null) {
            getLogger().severe(PEBBLES + ": the settings of the jar are used until the file is correct.");
            pebbleSettings = bundled(PEBBLES);
        }
        YamlConfiguration trade = readFile(TRADE);
        if (trade != null || tradeSettings == null) {
            tradeSettings = trade != null ? trade : bundled(TRADE);
        }
        YamlConfiguration exchange = readFile(EXCHANGE);
        if (exchange != null || exchangeSettings == null) {
            exchangeSettings = exchange != null ? exchange : bundled(EXCHANGE);
        }
        if (bourse != null) {
            bourse.load(exchangeSettings);
        }
        YamlConfiguration titleSettings = readFile(TITLES);
        if (titleSettings != null || !titlesRead) {
            List<String> problems = new ArrayList<>();
            titles.load(titleSettings != null ? titleSettings : bundled(TITLES), problems);
            problems.forEach(p -> getLogger().warning(p));
            titlesRead = true;
        }
        YamlConfiguration itemSettings = readFile(ITEMS);
        YamlConfiguration itemTexts = readFile(ITEM_TEXTS);
        if (itemSettings != null || !itemsRead) {
            YamlConfiguration conf = itemSettings != null ? itemSettings : bundled(ITEMS);
            conf.setDefaults(bundled(ITEMS));
            YamlConfiguration words = itemTexts != null ? itemTexts : bundled(ITEM_TEXTS);
            words.setDefaults(bundled(ITEM_TEXTS));
            List<String> problems = new ArrayList<>();
            combat.load(conf, words, problems);
            problems.forEach(p -> {
                correct = false;
                errors.add(p);
                getLogger().warning(p);
            });
            itemsRead = true;
        }
        YamlConfiguration trapSettings = readFile(TRAPS);
        YamlConfiguration trapTexts = readFile(TRAP_TEXTS);
        if (trapSettings != null || !trapsRead) {
            YamlConfiguration conf = trapSettings != null ? trapSettings : bundled(TRAPS);
            conf.setDefaults(bundled(TRAPS));
            YamlConfiguration words = trapTexts != null ? trapTexts : bundled(TRAP_TEXTS);
            words.setDefaults(bundled(TRAP_TEXTS));
            List<String> problems = new ArrayList<>();
            traps.load(conf, words, problems);
            problems.forEach(p -> {
                correct = false;
                errors.add(p);
                getLogger().warning(p);
            });
            trapsRead = true;
        }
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
            String why = String.valueOf(e.getMessage()).replaceAll("\\s+", " ").trim();
            errors.add(name + ": " + (why.length() > 300 ? why.substring(0, 300) + "..." : why));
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
    public Bank bank(String id) {
        String want = id.isEmpty() ? getConfig().getString("economy.provider", "auto").toLowerCase(Locale.ROOT) : id;
        for (Bank b : banks) {
            if ((want.equals("auto") || want.equals(b.id())) && b.available()) {
                return b;
            }
        }
        return null;
    }

    /** 1234.5 -> 1 234.5 with the sign of the money. */
    public String money(double sum) {
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator(' ');
        return getConfig().getString("economy.format", "{amount}").replace("{amount}", new DecimalFormat("#,##0.##", s).format(sum));
    }

    /** The same for hundredths. */
    public String cents(long cents) {
        return money(cents / 100D);
    }

    public void sound(Player p, String what) {
        String key = getConfig().getString("sounds." + what);
        if (key != null && !key.isEmpty()) {
            p.playSound(p.getLocation(), key.toLowerCase(Locale.ROOT), 0.7f, 1f);
        }
    }

    public YamlConfiguration tradeSettings() {
        return tradeSettings;
    }

    /** Something with a file. */
    public interface Writing {
        void run() throws IOException;
    }

    /** On the thread of the files. While the plugin goes off, at once. */
    public void write(Writing what) {
        Runnable task = () -> {
            try {
                what.run();
            } catch (IOException e) {
                getLogger().log(Level.WARNING, "A file could not be written", e);
            }
        };
        if (writer.isShutdown()) {
            task.run();
        } else {
            writer.execute(task);
        }
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    /** The credits exchange (core); null before the start. */
    public me.tearsmilk.systematic.bourse.Bourse bourse() {
        return bourse;
    }

    public Icons icons() {
        return icons;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public PebbleMechanic pebbles() {
        return pebbles;
    }

    /** The combat items (Ком снега...). */
    public me.tearsmilk.systematic.combat.CombatItems combat() {
        return combat;
    }

    /** Traps (трапки); null before the start. */
    public me.tearsmilk.systematic.trap.TrapMechanic traps() {
        return traps;
    }

    public PebbleMenus pebbleMenus() {
        return pebbleMenus;
    }
}
