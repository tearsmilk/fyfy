package me.tearsmilk.clanfy;

import me.tearsmilk.clanfy.api.ClanChangeEvent;
import me.tearsmilk.clanfy.api.ClanFyApi;
import me.tearsmilk.clanfy.command.ClanCommand;
import me.tearsmilk.clanfy.core.Book;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Clans;
import me.tearsmilk.clanfy.core.Clans.Answer;
import me.tearsmilk.clanfy.core.Money;
import me.tearsmilk.clanfy.core.Rules;
import me.tearsmilk.clanfy.core.Shown;
import me.tearsmilk.clanfy.gui.ClanMenus;
import me.tearsmilk.clanfy.gui.Icons;
import me.tearsmilk.clanfy.gui.MenuListener;
import me.tearsmilk.clanfy.money.Bank;
import me.tearsmilk.clanfy.money.StartyBank;
import me.tearsmilk.clanfy.money.VaultBank;
import me.tearsmilk.clanfy.play.Armor;
import me.tearsmilk.clanfy.play.Confirm;
import me.tearsmilk.clanfy.play.Peace;
import me.tearsmilk.clanfy.play.Talk;
import me.tearsmilk.clanfy.play.Travel;
import me.tearsmilk.clanfy.util.IdentityMoves;
import me.tearsmilk.clanfy.util.Login;
import me.tearsmilk.clanfy.util.Messages;
import me.tearsmilk.clanfy.util.Palette;
import me.tearsmilk.clanfy.util.PapiExpansion;
import me.tearsmilk.clanfy.util.SafeFile;
import me.tearsmilk.clanfy.util.Sched;
import me.tearsmilk.clanfy.util.Texts;
import me.tearsmilk.clanfy.util.Upgrade;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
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
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** ClanFy (fy-17) by tearsmilk. For other plugins: {@link ClanFyApi}. */
public final class ClanFyPlugin extends JavaPlugin implements Listener {

    private static final String[] FILES = {"config.yml", "menus.yml", "messages_ru_ru.yml", "messages_en_en.yml"};

    private Sched sched;
    private volatile Messages messages;
    private Icons icons;
    private MenuListener menuListener;
    private ClanMenus menus;
    private Book book;
    private Money money;
    private Clans clans;
    private Armor armor;
    private Talk talk;
    private Travel travel;
    private Confirm confirm;
    private ClanCommand command;
    private final List<Bank> banks = List.of(new StartyBank(), new VaultBank());
    private volatile Rules rules;
    private volatile Map<String, String> colors = Map.of();
    /** The disk may be slow, the server does not wait for it. */
    private ExecutorService writer;
    private volatile FileConfiguration settings;
    private boolean correct;
    private int seconds;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            book = new Book(new File(getDataFolder(), "data/clans.txt"), getLogger());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "data/clans.txt cannot be read. Nothing works until that is solved, and nothing is written over", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        sched = new Sched(this);
        icons = new Icons(this);
        loadFiles();
        menuListener = new MenuListener(this);
        menus = new ClanMenus(this);
        money = new Money(book, this::bank, getLogger());
        clans = new Clans(book, money, () -> rules);
        armor = new Armor(this);
        talk = new Talk(this);
        travel = new Travel(this);
        confirm = new Confirm(this);
        writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "ClanFy files"));
        IdentityMoves.start(this, (from, to) -> move(from, to)); // before our own join
        for (Listener l : new Listener[] {menuListener, armor, talk, travel, confirm, new Peace(this), this}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        command = new ClanCommand(this);
        getServer().getPluginManager().registerEvents(command, this);
        getCommand("clan").setExecutor(command); // it completes as well
        ClanFyApi.source(new Values(this));
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            sched.globalLater(() -> new PapiExpansion(this).register(), 1L);
        }
        sched.globalTimer(this::second, 20L);
        getLogger().info("ClanFy " + getDescription().getVersion() + ": " + book.all().size() + " clans");
    }

    @Override
    public void onDisable() {
        ClanFyApi.source(null);
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (armor != null) {
            armor.close();
        }
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (book != null) {
            try {
                book.savePlayed();
                book.close();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "data/clans.txt could not be closed", e);
            }
        }
    }

    private void second() {
        menuListener.refresh();
        money.payAll();
        long enough = rules.enough();
        boolean minute = ++seconds % 60 == 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Clan c = book.of(p.getUniqueId());
            if (c != null && Login.passed(p)) {
                if (c.leader().equals(p.getUniqueId())) {
                    book.second(c.id(), enough);
                }
                if (minute) {
                    seen(p);
                }
            }
        }
        try {
            if (minute) {
                book.savePlayed();
            }
        } catch (IOException e) {
            getLogger().warning("data/clans.txt cannot be written: " + e);
        }
        writer.execute(() -> {
            try {
                book.sync();
            } catch (IOException e) {
                getLogger().log(Level.WARNING, "data/clans.txt is not on the disk yet", e);
            }
        });
    }

    /** On the main thread like everything else that changes clans: never in the middle of a payment. */
    private CompletableFuture<String> move(UUID from, UUID to) {
        CompletableFuture<String> out = new CompletableFuture<>();
        Runnable task = () -> {
            try {
                out.complete(IdentityMoves.what("clan", book.move(from, to)));
            } catch (IOException | RuntimeException e) {
                out.completeExceptionally(e);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(this, task);
        }
        return out;
    }

    private void seen(Player p) {
        try {
            book.seen(p.getUniqueId(), p.getName(), Texts.skin(p));
        } catch (IOException e) {
            getLogger().warning("data/clans.txt cannot be written: " + e);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sched.entityLater(e.getPlayer(), () -> seen(e.getPlayer()), 40L); // his skin may come a little later
    }

    // ---------------------------------------------------------------- what players do

    /** @return whether it was done; if not he is told why */
    private boolean done(Player p, Answer a) {
        if (a != Answer.DONE) {
            messages.send(p, a.key(), "least", String.valueOf(rules.nameLeast()), "most", String.valueOf(rules.nameMost()), "n", String.valueOf(rules.deputies()));
            sound(p, "refused");
        }
        return a == Answer.DONE;
    }

    /** To everybody of a clan who is here. */
    public void tell(Clan c, String path, String... values) {
        c.everybody().forEach(id -> tell(id, path, values));
    }

    private void tell(UUID who, String path, String... values) {
        Player to = Bukkit.getPlayer(who);
        if (to != null && Login.passed(to)) {
            messages.send(to, path, values);
        }
    }

    /** Other plugins learn that something is different about them, and armour is drawn again. */
    private void changed(Collection<UUID> who) {
        armor.refresh(who);
        who.forEach(id -> getServer().getPluginManager().callEvent(new ClanChangeEvent(id)));
    }

    private Clan of(Player p) {
        return book.of(p.getUniqueId());
    }

    /** The next line in the chat is the name of his clan. */
    public void askName(Player p) {
        if (!p.hasPermission("clanfy.create")) {
            messages.send(p, "general.no-permission");
            return;
        }
        if (of(p) != null) {
            done(p, Answer.HAS_CLAN);
            return;
        }
        double has = balanceOf(p);
        if (Double.isNaN(has) || has < rules.price()) {
            done(p, Double.isNaN(has) ? Answer.NO_BANK : Answer.NOT_ENOUGH);
            return;
        }
        messages.sendList(p, "create.ask", "least", String.valueOf(rules.nameLeast()), "most", String.valueOf(rules.nameMost()));
        waitForName(p);
    }

    private void waitForName(Player p) {
        talk.ask(p, Math.max(10, getConfig().getInt("create.seconds", 60)), text -> {
            Answer a = clans.name(text);
            if (a == Answer.DONE) {
                askToCreate(p, text);
            } else { // he may try again
                done(p, a);
                waitForName(p);
            }
        });
    }

    /** Everything but the coins is checked before the question, and all of it again after it. */
    public void askToCreate(Player p, String name) {
        Answer a = of(p) != null ? Answer.HAS_CLAN : clans.name(name);
        double has = balanceOf(p);
        if (!p.hasPermission("clanfy.create")) {
            messages.send(p, "general.no-permission");
        } else if (done(p, a != Answer.DONE ? a : Double.isNaN(has) ? Answer.NO_BANK : has < rules.price() ? Answer.NOT_ENOUGH : Answer.DONE)) {
            long price = rules.price();
            confirm.ask(p, "confirm.create", () -> {
                if (rules.price() == price) {
                    create(p, name);
                } else { // it was changed meanwhile, he has said yes to another sum
                    askToCreate(p, name);
                }
            }, "clan", name, "sum", money(price));
        }
    }

    private void create(Player p, String name) {
        if (!p.hasPermission("clanfy.create")) {
            messages.send(p, "general.no-permission");
        } else if (done(p, clans.create(p.getUniqueId(), p.getName(), name))) {
            seen(p);
            messages.send(p, "create.done", "clan", name);
            sound(p, "level");
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.equals(p)) {
                    messages.send(other, "create.everybody", "player", p.getName(), "clan", name);
                }
            }
            changed(of(p).everybody());
            menus.open(p);
        }
    }

    public void invest(Player p, long coins) {
        if (done(p, clans.invest(p.getUniqueId(), p.getName(), coins))) {
            tell(of(p), "clan.invested", "player", p.getName(), "sum", money(coins));
            sound(p, "done");
            changed(of(p).everybody());
        }
    }

    public void withdraw(Player p, long coins) {
        if (done(p, clans.withdraw(p.getUniqueId(), p.getName(), coins))) {
            tell(of(p), "clan.withdrawn", "player", p.getName(), "sum", money(coins));
            if (book.due().containsKey(p.getUniqueId())) {
                messages.send(p, "clan.withdrawn-later");
            }
            sound(p, "done");
            changed(of(p).everybody());
        }
    }

    public void levelUp(Player p) {
        if (done(p, clans.level(p.getUniqueId()))) {
            Clan c = of(p);
            tell(c, "clan.level", "level", String.valueOf(c.level()));
            c.everybody().stream().map(Bukkit::getPlayer).filter(x -> x != null).forEach(x -> sound(x, "level"));
            changed(c.everybody());
        }
    }

    public void buyPoint(Player p) {
        if (done(p, clans.point(p.getUniqueId()))) {
            messages.send(p, "clan.point", "points", number(of(p).points()));
            sound(p, "done");
            changed(of(p).everybody());
        }
    }

    public void openSlot(Player p) {
        if (done(p, clans.slot(p.getUniqueId()))) {
            messages.send(p, "clan.slot", "places", String.valueOf(rules.places(of(p))));
            sound(p, "done");
            changed(of(p).everybody());
        }
    }

    public void chooseColor(Player p, String color) {
        if (done(p, clans.color(p.getUniqueId(), color))) {
            tell(of(p), "clan.color", "color", colorName(color));
            sound(p, "done");
            armor.refresh(of(p).everybody());
        }
    }

    public void nextMode(Player p) {
        Shown[] all = Shown.values();
        Shown next = all[(armor.mode(p.getUniqueId()).ordinal() + 1) % all.length];
        try {
            armor.mode(p, next);
            messages.send(p, "glow.mode-" + next.name().toLowerCase(Locale.ROOT));
        } catch (IOException e) {
            done(p, Answer.FAILED);
        }
    }

    public void join(Player p, long clan) {
        if (done(p, clans.join(clan, p.getUniqueId(), p.getName()))) {
            seen(p);
            Clan c = of(p);
            for (UUID id : c.everybody()) {
                tell(id, id.equals(p.getUniqueId()) ? "invite.joined" : "clan.came", "player", p.getName(), "clan", c.name());
            }
            sound(p, "level");
            changed(c.everybody());
        }
    }

    public void kick(Player p, UUID member) {
        if (done(p, clans.kick(p.getUniqueId(), member))) {
            Clan c = of(p);
            tell(c, "clan.kicked", "player", book.name(member));
            tell(member, "clan.kicked-self", "clan", c.name());
            gone(c, member);
        }
    }

    public void leave(Player p) {
        Clan c = of(p);
        if (done(p, clans.leave(p.getUniqueId()))) {
            messages.send(p, "clan.left-self", "clan", c.name());
            tell(book.clan(c.id()), "clan.left", "player", p.getName());
            gone(c, p.getUniqueId());
        }
    }

    private void gone(Clan c, UUID who) {
        talk.leave(who);
        List<UUID> all = new ArrayList<>(c.everybody());
        if (!all.contains(who)) {
            all.add(who);
        }
        changed(all);
    }

    /** Makes a member a deputy after a question in the chat, or a deputy a member at once. */
    public void toggleDeputy(Player p, UUID member) {
        Clan c = of(p);
        if (c != null && member != null && c.deputies().contains(member)) {
            deputy(p, member, false);
        } else if (done(p, clans.canDeputy(p.getUniqueId(), member))) {
            confirm.ask(p, "confirm.deputy", () -> deputy(p, member, true), "player", book.name(member));
        }
    }

    private void deputy(Player p, UUID member, boolean yes) {
        if (done(p, clans.deputy(p.getUniqueId(), member, yes))) {
            Clan c = of(p);
            tell(c, c.deputies().contains(member) ? "clan.deputy" : "clan.no-deputy", "player", book.name(member));
            sound(p, "done");
            changed(c.everybody());
        }
    }

    public void pass(Player p, UUID member) {
        if (done(p, clans.pass(p.getUniqueId(), member))) {
            tell(of(p), "clan.leader", "player", book.name(member), "old", p.getName());
            changed(of(p).everybody());
        }
    }

    public void delete(Player p) {
        Clan c = of(p);
        if (done(p, clans.delete(p.getUniqueId()))) {
            deleted(c);
        }
    }

    /** After it is gone. */
    public void deleted(Clan c) {
        tell(c, "clan.gone", "clan", c.name());
        if (c.treasury() > 0) {
            tell(c.leader(), "clan.gone-coins", "sum", money(c.treasury()));
        }
        c.everybody().forEach(talk::leave);
        changed(c.everybody());
    }

    /** An admin has set something. */
    public void changedByAdmin(long clan) {
        changed(book.clan(clan).everybody());
    }

    public void togglePeace(Player p) {
        if (done(p, clans.friendly(p.getUniqueId()))) {
            tell(of(p), of(p).friendly() ? "clan.fight" : "clan.peace");
        }
    }

    public void setSpot(Player p, int n) {
        Location l = p.getLocation();
        if (n < 1 || n > rules.spotHours().size()) {
            messages.send(p, "spot.no-such", "n", String.valueOf(rules.spotHours().size()));
        } else if (done(p, clans.spot(p.getUniqueId(), n, new Clan.Spot(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch())))) {
            messages.send(p, "spot.set", "n", String.valueOf(n));
            sound(p, "done");
        }
    }

    public void toSpot(Player p, int n) {
        Clan c = of(p);
        if (c == null) {
            done(p, Answer.NO_CLAN);
        } else if (n < 1 || n > rules.spotHours().size()) {
            messages.send(p, "spot.no-such", "n", String.valueOf(rules.spotHours().size()));
        } else if (c.spots().get(n) == null) {
            messages.send(p, clans.wait(c, n) > 0 ? Answer.SPOT_LOCKED.key() : "spot.not-set", "n", String.valueOf(n));
        } else {
            travel.go(p, c, n);
        }
    }

    // ---------------------------------------------------------------- files

    /** @return whether all of them are correct */
    public boolean reloadAll() {
        menuListener.closeAll(false);
        correct = true;
        reloadConfig();
        loadFiles();
        book.all().forEach(c -> armor.refresh(c.everybody()));
        return correct;
    }

    /** Files of an older version: the new ones with the changes of the owner in them. The jar has the old originals. */
    private void upgrade() {
        for (String name : FILES) {
            boolean texts = name.startsWith("messages");
            List<String> lost = new ArrayList<>();
            String key = texts ? "texts-version" : "file-version";
            File file = new File(getDataFolder(), name);
            try {
                File copy = Upgrade.file(file, key, v -> text("old/" + v + "/" + name), text(name), !texts, lost, ClanFyPlugin::renamed);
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

    /** Keys that have another name now: what the owner has written there goes with them. */
    public static String renamed(String text) {
        return text.replace("  mode-session:", "  mode-leader:"); // until texts-version 3
    }

    private String text(String name) throws IOException {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                throw new IOException(name + " is not in the jar");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void loadFiles() {
        upgrade();
        for (String name : FILES) {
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
        List<String> problems = new ArrayList<>();
        Palette.load(getConfig().getConfigurationSection("style.palette"), bundled("config.yml").getConfigurationSection("style.palette"), problems);
        colors = colors(getConfig(), problems);
        rules = rules(getConfig(), problems);
        problems.forEach(p -> getLogger().warning(p));
        YamlConfiguration look = readFile("menus.yml");
        icons.load(look == null ? bundled("menus.yml") : look);
    }

    /** The colours of armour in their order. */
    static Map<String, String> colors(ConfigurationSection config, List<String> problems) {
        Map<String, String> out = new LinkedHashMap<>();
        ConfigurationSection s = section(config, "armor.colors");
        for (String key : s == null ? List.<String>of() : new ArrayList<>(s.getKeys(false))) {
            String hex = String.valueOf(s.get(key));
            if (hex.matches("#[0-9A-Fa-f]{6}")) {
                out.put(key, hex);
            } else {
                problems.add("config.yml, armor.colors, " + key + ": \"" + hex + "\" is not a colour like \"#7CC7FF\" in quotes");
            }
        }
        if (out.isEmpty()) {
            out.put("white", "#F9FFFE");
        }
        return out;
    }

    /** That part of the file of the owner, without what the jar has on top of it. That of the jar when he has none. */
    private static ConfigurationSection section(ConfigurationSection c, String path) {
        Configuration jar = c.getRoot() == null ? null : c.getRoot().getDefaults();
        return c.contains(path, true) || jar == null ? c.getConfigurationSection(path) : jar.getConfigurationSection(path);
    }

    private static Set<Rules.Right> rights(ConfigurationSection c, String path, List<String> problems) {
        Set<Rules.Right> out = EnumSet.noneOf(Rules.Right.class);
        ConfigurationSection s = section(c, path);
        for (String key : s == null ? Set.<String>of() : s.getKeys(false)) {
            try {
                Rules.Right r = Rules.Right.valueOf(key.toUpperCase(Locale.ROOT));
                if (s.getBoolean(key)) {
                    out.add(r);
                }
            } catch (IllegalArgumentException e) {
                problems.add("config.yml, " + path + ": there is no right \"" + key + "\"");
            }
        }
        return out;
    }

    static Rules rules(ConfigurationSection c, List<String> problems) {
        List<Rules.Need> levels = new ArrayList<>();
        ConfigurationSection s = section(c, "levels");
        for (int n = 2; s != null && s.contains(String.valueOf(n), true); n++) { // only what stands there: the table may be shorter than that of the jar
            long[] need = new long[2];
            for (int i = 0; i < 2; i++) {
                String path = n + (i == 0 ? ".points" : ".coins");
                if (s.contains(path, true)) {
                    need[i] = Math.max(0, s.getLong(path));
                } else {
                    problems.add("config.yml, levels." + path + " is missing, so it costs none of them");
                }
            }
            levels.add(new Rules.Need(need[0], need[1]));
        }
        if (s != null && s.getKeys(false).size() > levels.size()) {
            problems.add("config.yml, levels: they must be numbered from 2 without a gap, " + (s.getKeys(false).size() - levels.size()) + " of them do not count");
        }
        int least = Math.max(1, c.getInt("create.shortest", 2));
        return new Rules(least, Math.max(least, c.getInt("create.longest", 12)), Math.max(0, c.getLong("create.price")), levels, Math.max(0, c.getLong("clan-points.price")),
                Math.max(0, c.getLong("clan-points.price-per-level")), Math.max(0, c.getInt("members.slots", 7)), Math.max(0, c.getInt("members.extra-slots", 14)),
                Math.max(0, c.getLong("members.slot-price")), c.getDoubleList("points.hours"),
                Math.max(0, c.getInt("roles.deputies", 2)), Map.of(Clan.Role.DEPUTY, rights(c, "roles.deputy", problems), Clan.Role.MEMBER, rights(c, "roles.member", problems)));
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

    private double balanceOf(Player p) {
        Bank b = bank("");
        return b == null ? Double.NaN : b.balance(p.getUniqueId());
    }

    public String balance(Player p) {
        double has = balanceOf(p);
        return Double.isNaN(has) ? "-" : money((long) Math.floor(has));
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

    /** Hours, and below two of them minutes. Rounded up. Raw, it goes into another text. */
    public String time(long seconds) {
        boolean hours = seconds > 3600;
        return icons.line(hours ? "time.hours" : "time.minutes", "n", String.valueOf((seconds + (hours ? 3599 : 59)) / (hours ? 3600 : 60)));
    }

    /** The colour of a clan; one that is not in config.yml any more, or none, is the first one. */
    public String color(Clan c) {
        return colors.containsKey(c.color()) ? c.color() : colors.keySet().iterator().next();
    }

    public String colorName(String color) {
        return messages.raw("colors." + color, color);
    }

    public Map<String, String> colors() {
        return colors;
    }

    @SuppressWarnings("deprecation")
    public void sound(Player p, String what) {
        String key = getConfig().getString("sounds." + what);
        if (key != null && !key.isEmpty()) {
            p.playSound(p.getLocation(), key.toLowerCase(Locale.ROOT), 0.7f, 1f);
        }
    }

    public void say(CommandSender to, Answer a) {
        messages.send(to, a.key(), "least", String.valueOf(rules.nameLeast()), "most", String.valueOf(rules.nameMost()), "n", String.valueOf(rules.deputies()));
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

    public ClanMenus menus() {
        return menus;
    }

    public Book book() {
        return book;
    }

    public Clans clans() {
        return clans;
    }

    public Rules rules() {
        return rules;
    }

    public Armor armor() {
        return armor;
    }

    public Confirm confirm() {
        return confirm;
    }

    /** How long an invitation or a question counts. */
    public long answerSeconds() {
        return Math.max(5, getConfig().getLong("answer-seconds", 60));
    }

    public ClanCommand command() {
        return command;
    }

    public Talk talk() {
        return talk;
    }
}
