package me.tearsmilk.yumi;

import me.tearsmilk.yumi.access.Access;
import me.tearsmilk.yumi.api.GroupChangeEvent;
import me.tearsmilk.yumi.api.YumiApi;
import me.tearsmilk.yumi.command.Actor;
import me.tearsmilk.yumi.command.YumiCommand;
import me.tearsmilk.yumi.core.Book;
import me.tearsmilk.yumi.core.GroupFile;
import me.tearsmilk.yumi.core.Groups;
import me.tearsmilk.yumi.core.Guard;
import me.tearsmilk.yumi.core.Rights;
import me.tearsmilk.yumi.core.Service;
import me.tearsmilk.yumi.gui.Icons;
import me.tearsmilk.yumi.gui.MenuListener;
import me.tearsmilk.yumi.gui.Menus;
import me.tearsmilk.yumi.hook.PapiExpansion;
import me.tearsmilk.yumi.hook.VaultHook;
import me.tearsmilk.yumi.util.Colors;
import me.tearsmilk.yumi.util.IdentityMoves;
import me.tearsmilk.yumi.util.Messages;
import me.tearsmilk.yumi.util.Palette;
import me.tearsmilk.yumi.util.SafeFile;
import me.tearsmilk.yumi.util.Sched;
import me.tearsmilk.yumi.util.Upgrade;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/** Yumi (fy-15) by tearsmilk. */
public final class YumiPlugin extends JavaPlugin implements Listener {

    private Sched sched;
    private volatile Messages messages;
    private Book book;
    private Service service;
    private Access access;
    private GroupFile groupFile;
    private Icons icons;
    private Menus menus;
    private MenuListener menuListener;
    /** The disk may be slow, the server does not wait for it. */
    private ExecutorService writer;
    private volatile FileConfiguration settings;
    /** Another plugin already answers for permissions. */
    private boolean foreign;
    private boolean vault;
    private boolean papi;
    private final AtomicBoolean again = new AtomicBoolean();
    private volatile long complained;
    private int ticks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        icons = new Icons(this);
        menus = new Menus(this);
        menuListener = new MenuListener(this);
        groupFile = new GroupFile(new File(getDataFolder(), "groups.yml"));
        try {
            book = new Book(new File(getDataFolder(), "data/players.txt"), getLogger());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "data/players.txt cannot be read. Nobody has a group until that is solved, and nothing is written over", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        service = new Service(book, System::currentTimeMillis, YumiPlugin::children, YumiPlugin::look, new Told());
        access = new Access(this);
        loadFiles();
        upgradeGroups();
        if (!loadGroups()) {
            getLogger().severe("groups.yml: the groups of the jar are used until the file is correct. Everybody keeps what he was given.");
            try {
                service.groups(GroupFile.parse(text("groups.yml"), YumiPlugin::children).groups, adds());
            } catch (IOException | InvalidConfigurationException e) {
                getLogger().log(Level.SEVERE, "The jar is damaged", e);
            }
        }
        writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "Yumi files"));
        foreign = getServer().getPluginManager().getPlugin("LuckPerms") != null;
        if (foreign) {
            getLogger().warning("=====================================================================");
            getLogger().warning("LuckPerms is installed. Two plugins cannot both decide about permissions,");
            getLogger().warning("so Yumi changes NO permissions and does not answer Vault. Remove one of them.");
            getLogger().warning("=====================================================================");
        }

        // before our own join: the data of a player who has a new id must be in its place
        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("groups and permissions", service.move(from, to))));
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(menuListener, this);
        YumiCommand command = new YumiCommand(this);
        getCommand("yumi").setExecutor(command);
        getCommand("yumi").setTabCompleter(command);
        YumiApi.source(service);
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            service.here(p.getUniqueId(), true);
            sched.entity(p, () -> {
                enter(p);
                access.refresh(p);
            });
        }
        connect();
        sched.globalLater(this::later, 1L);
        sched.globalTimer(this::tick, 5L);
        getLogger().info("Yumi " + getDescription().getVersion() + ": " + (service.groups().all().size() - 1) + " groups, " + book.all().size() + " players" + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        YumiApi.source(null);
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (access != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                try {
                    access.restore(p);
                } catch (RuntimeException e) {
                    // Folia during shutdown: the player is being disconnected anyway
                }
            }
        }
        if (book != null) {
            try {
                book.close();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "data/players.txt could not be closed", e);
            }
        }
    }

    // ---------------------------------------------------------------- other plugins

    /** What the plugins have put below a permission. */
    private static Map<String, Boolean> children(String node) {
        Permission p = Bukkit.getPluginManager().getPermission(node);
        return p == null || p.getChildren().isEmpty() ? null : p.getChildren();
    }

    private void connect() {
        if (!vault && !foreign && getServer().getPluginManager().isPluginEnabled("Vault")) {
            try {
                VaultHook.register(this);
                vault = true;
                getLogger().info("Vault asks Yumi for groups, permissions and prefixes.");
            } catch (LinkageError | RuntimeException e) {
                getLogger().log(Level.WARNING, "This Vault is not known", e);
            }
        }
        if (!papi && getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                papi = new PapiExpansion(this).register();
            } catch (LinkageError | RuntimeException e) {
                getLogger().log(Level.WARNING, "This PlaceholderAPI is not known", e);
            }
        }
    }

    @EventHandler
    public void onPlugin(PluginEnableEvent e) {
        connect();
        if (again.compareAndSet(false, true)) {
            sched.globalLater(this::later, 1L);
        }
    }

    /** Plugins have registered permissions with others below them: the groups have to know. */
    private void later() {
        again.set(false);
        connect();
        loadGroups();
    }

    // ---------------------------------------------------------------- players

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        service.here(p.getUniqueId(), true);
        service.named(p.getUniqueId(), p.getName());
        enter(p);
        p.updateCommands();
    }

    private void enter(Player p) {
        if (!foreign) {
            access.enter(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        access.leave(e.getPlayer());
        service.here(e.getPlayer().getUniqueId(), false);
    }

    /** His permissions are already true, this is for the server and his client: the commands he sees. */
    private void refresh(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null && !foreign && isEnabled()) {
            sched.entity(p, () -> access.refresh(p));
        }
    }

    private final class Told implements Service.Listener {
        @Override
        public void changed(UUID player, Rights before, Rights after) {
            refresh(player);
            if (isEnabled()) {
                Bukkit.getPluginManager().callEvent(new GroupChangeEvent(player, before.primary.id, after.primary.id));
            }
        }

        @Override
        public void guarded(UUID player, String name, String by, String what) {
            getLogger().warning("FULL RIGHTS: " + by + " has changed " + (name.isEmpty() ? player : name + " (" + player + ")") + ": " + what);
        }

        @Override
        public void failed(IOException error) {
            if (System.currentTimeMillis() - complained > 60_000) {
                complained = System.currentTimeMillis();
                getLogger().log(Level.SEVERE, "data/players.txt cannot be written, is the disk full? Until it works no group and no permission can be changed", error);
            }
        }
    }

    private void tick() {
        service.tick((id, name, groups, nodes) -> {
            for (String g : groups) {
                getLogger().info(name + ": " + g + " has ended");
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    messages.send(p, "you.ended", "group", service.display(g));
                    sched.entity(p, () -> sound(p, "ended"));
                }
            }
            nodes.forEach(n -> getLogger().info(name + ": the permission " + n + " has ended"));
        });
        if (++ticks % 4 == 0) {
            menuListener.refresh();
            writer.execute(() -> {
                try {
                    book.sync();
                } catch (IOException e) {
                    getLogger().log(Level.WARNING, "data/players.txt is not on the disk yet", e);
                }
            });
        }
    }

    // ---------------------------------------------------------------- the groups

    private boolean adds() {
        return !"replace".equalsIgnoreCase(getConfig().getString("give-again", "add"));
    }

    /** The end keeps its colour: the name of the player comes behind it. */
    private static String look(String text) {
        String done = Colors.parse(Palette.apply(text) + "|");
        return done.substring(0, done.length() - 1);
    }

    /** groups.yml of an older jar gets the new groups once; his own lines and comments stay, the old file beside it. */
    private void upgradeGroups() {
        try {
            String text = groupFile.text();
            String next = GroupFile.upgrade(text);
            if (next != text) {
                File old = new File(getDataFolder(), "groups-before-update-" + System.currentTimeMillis() + ".yml");
                java.nio.file.Files.write(old.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                groupFile.write(next);
                getLogger().info("groups.yml is brought up to date (version " + GroupFile.VERSION + ", the groups chaos, wipe and qwerty unless you had them), your own lines are kept. The old file is " + old.getName());
            }
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning("groups.yml could not be brought up to date, it is used as it is: " + e.getMessage());
        }
    }

    /** @return false when the file has a mistake; then everything stays as it is */
    private boolean loadGroups() {
        try {
            use(groupFile.text());
            return true;
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("groups.yml has an error, the groups from before go on: " + e.getMessage());
            return false;
        }
    }

    private List<String> reported = Collections.emptyList();

    private void use(String text) throws InvalidConfigurationException {
        GroupFile.Read read = GroupFile.parse(text, YumiPlugin::children);
        service.groups(read.groups, adds());
        if (!read.problems.equals(reported)) {
            reported = read.problems;
            read.problems.forEach(p -> getLogger().warning("groups.yml, " + p));
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p.getUniqueId());
        }
    }

    /** Everybody who is here: his prefix or his permissions may be different. */
    private void tellAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String now = service.primaryGroup(p.getUniqueId());
            Bukkit.getPluginManager().callEvent(new GroupChangeEvent(p.getUniqueId(), now, now));
        }
    }

    /** @return the path of the message that says why not, null = done; the word behind a space is the permission or group it is about */
    public synchronized String edit(Guard.Actor who, String by, String what, GroupFile.Change... changes) {
        try {
            String text = groupFile.text();
            Groups before = GroupFile.parse(text, YumiPlugin::children).groups;
            String next = text;
            for (GroupFile.Change c : changes) {
                next = c.on(next);
                if (next == null) {
                    return "edit.by-hand";
                }
            }
            if (next.equals(text)) {
                return "edit.nothing";
            }
            Groups after = GroupFile.parse(next, YumiPlugin::children).groups;
            String node = Guard.refused(who, before, after);
            if (node != null) {
                getLogger().warning(by + " was not allowed to do this, he does not have " + node + " himself: " + what);
                return "deny.node " + node;
            }
            String hurt = Guard.hurt(who, before, after);
            if (hurt != null) {
                return "deny.hurts " + hurt;
            }
            groupFile.write(next);
            String guarded = Guard.changed(before, after);
            if (guarded != null) {
                getLogger().warning("FULL RIGHTS: " + by + " has changed the groups (" + guarded + "): " + what);
            } else {
                getLogger().info(by + " has changed the groups: " + what);
            }
            use(next);
            tellAll();
            return null;
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("groups.yml has an error or cannot be written, the change was not made: " + e.getMessage());
            return "edit.broken";
        }
    }

    // ---------------------------------------------------------------- files

    /** @return whether all of them are correct */
    public boolean reloadAll() {
        menuListener.closeAll(false);
        reloadConfig();
        loadFiles();
        boolean ok = loadGroups();
        tellAll();
        return ok && correct;
    }

    private boolean correct;

    private void loadFiles() {
        correct = true;
        for (String name : new String[] {"messages_ru_ru.yml", "messages_en_en.yml", "menus.yml", "groups.yml"}) {
            if (!new File(getDataFolder(), name).exists()) {
                saveResource(name, false);
            }
        }
        upgradeTexts();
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

    /** Files of an older jar (config.yml and the texts): the new ones with the changes of the owner in them, the old file beside it. The jar has the old originals. */
    private void upgradeTexts() {
        for (String name : new String[] {"config.yml", "messages_ru_ru.yml", "messages_en_en.yml"}) {
            File file = new File(getDataFolder(), name);
            List<String> lost = new ArrayList<>();
            boolean texts = name.startsWith("messages");
            String key = texts ? "texts-version" : "file-version";
            try {
                String before;
                try {
                    before = text("old/" + Upgrade.version(file, key) + "/" + name);
                } catch (IOException e) {
                    continue; // a version this jar does not know, or the newest one
                }
                File copy = Upgrade.file(file, key, before, text(name), !texts, lost);
                if (copy != null) {
                    getLogger().info(name + " is brought up to date, your own changes are in it. The old file is " + copy.getName());
                    if (!texts) {
                        reloadConfig();
                    }
                }
                if (!lost.isEmpty()) {
                    getLogger().warning(name + ": these changes of yours found no place in the new file, please set them again: " + String.join(", ", lost));
                }
            } catch (InvalidConfigurationException e) {
                // reported when the file is read; it is brought up to date once it is correct
            } catch (IOException e) {
                getLogger().warning("Could not bring " + name + " up to date: " + e);
            }
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    private String text(String name) throws IOException {
        try (InputStream in = getResource(name)) {
            if (in == null) {
                throw new IOException(name);
            }
            StringBuilder out = new StringBuilder();
            char[] part = new char[4096];
            InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8);
            for (int n = r.read(part); n > 0; n = r.read(part)) {
                out.append(part, 0, n);
            }
            return out.toString();
        }
    }

    // ---------------------------------------------------------------- what the parts need

    /** "2 д 3 ч", "5 мин", "12 с" in the language of the server. */
    public String time(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        String[] units = messages.raw("time.units", "d h min s").split(" ");
        long[] n = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (int i = 0; i < 4 && shown < 2; i++) {
            if (n[i] > 0) {
                out.append(out.length() == 0 ? "" : " ").append(n[i]).append(' ').append(units[Math.min(i, units.length - 1)]);
            }
            shown += shown > 0 || n[i] > 0 ? 1 : 0;
        }
        return out.length() == 0 ? "0 " + units[units.length - 1] : out.toString();
    }

    public String date(long millis) {
        return DateTimeFormatter.ofPattern(messages.raw("time.date", "dd.MM.yyyy HH:mm")).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    /** How long something lasts. @param end 0 = for ever */
    public String lasts(long end) {
        return end == 0 ? messages.raw("time.forever", "") : messages.raw("time.until", "{time}, {date}").replace("{time}", time(end - System.currentTimeMillis())).replace("{date}", date(end));
    }

    public void sound(Player p, String what) {
        String key = getConfig().getString("sounds." + what);
        if (key != null && !key.isEmpty()) {
            p.playSound(p.getLocation(), key.toLowerCase(Locale.ROOT), 0.7f, 1f);
        }
    }

    public Actor actor(CommandSender sender) {
        return new Actor(sender, service);
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public Service service() {
        return service;
    }

    public Icons icons() {
        return icons;
    }

    public Menus menus() {
        return menus;
    }

    public MenuListener menuListener() {
        return menuListener;
    }
}
