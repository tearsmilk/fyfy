package me.tearsmilk.enchantfy;

import me.tearsmilk.enchantfy.anvil.AnvilListener;
import me.tearsmilk.enchantfy.anvil.AnvilRules;
import me.tearsmilk.enchantfy.book.Books;
import me.tearsmilk.enchantfy.book.Names;
import me.tearsmilk.enchantfy.command.EnchantCommand;
import me.tearsmilk.enchantfy.effects.Effects;
import me.tearsmilk.enchantfy.enchant.Registry;
import me.tearsmilk.enchantfy.gui.MenuListener;
import me.tearsmilk.enchantfy.item.Gear;
import me.tearsmilk.enchantfy.loot.LootBooks;
import me.tearsmilk.enchantfy.util.Messages;
import me.tearsmilk.enchantfy.util.Palette;
import me.tearsmilk.enchantfy.util.SafeFile;
import me.tearsmilk.enchantfy.util.Sched;
import me.tearsmilk.enchantfy.util.Upgrade;
import me.tearsmilk.enchantfy.vanilla.MendingBan;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** EnchantFy (fy-19) by tearsmilk: cursed enchanted books with chances, our own enchantments, Mending only from books. */
public final class EnchantFyPlugin extends JavaPlugin implements Listener {

    private static final String[] LANGUAGES = {"ru_ru", "en_en"};
    private static volatile EnchantFyPlugin instance;

    private Sched sched;
    private volatile Messages messages = new Messages(new YamlConfiguration());
    private final Registry registry = new Registry();
    private final Names names = new Names(() -> messages);
    private final Books books = new Books(registry, names);
    private final Gear gear = new Gear(registry, names);
    private AnvilRules rules;
    private LootBooks loot;
    private MendingBan ban;
    private MenuListener menuListener;
    private EnchantCommand command;
    private volatile FileConfiguration settings;
    private boolean correct;

    /** Null while disabled. */
    public static EnchantFyPlugin instance() {
        return instance;
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        rules = new AnvilRules(books, gear, () -> getConfig().getBoolean("anvil.respect-conflicts", true));
        loot = new LootBooks(this);
        ban = new MendingBan(this);
        menuListener = new MenuListener(this);
        correct = true;
        loadFiles();
        var pm = getServer().getPluginManager();
        pm.registerEvents(new AnvilListener(this), this);
        pm.registerEvents(ban, this);
        pm.registerEvents(loot, this);
        pm.registerEvents(menuListener, this);
        pm.registerEvents(this, this);
        command = new EnchantCommand(this);
        new Effects(this).register();
        getCommand("enchant").setExecutor(command);
        getCommand("enchant").setTabCompleter(command);
        new me.tearsmilk.enchantfy.gui.Menus(this).install();
        instance = this;
        getLogger().info("EnchantFy " + getPluginMeta().getVersion() + ": " + registry.all().size() + " enchantments of the books");
    }

    @Override
    public void onDisable() {
        instance = null;
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
    }

    /** Books and our lines of items look as the texts say now. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        refresh(e.getPlayer());
    }

    public void refresh(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) {
            ItemStack item = all[i];
            if (item == null || !item.hasItemMeta()) {
                continue;
            }
            if (books.isPreview(item)) {
                inv.setItem(i, null); // it was never meant to leave the anvil
                continue;
            }
            ItemStack before = item.clone();
            if (books.isOurs(item)) {
                books.render(item);
            } else {
                gear.lore(item);
            }
            if (!before.equals(item)) {
                inv.setItem(i, item);
            }
        }
    }

    // ---------------------------------------------------------------- files

    /** @return whether all of them are correct */
    public boolean reloadAll() {
        menuListener.closeAll(false);
        correct = true;
        reloadConfig();
        loadFiles();
        for (Player p : getServer().getOnlinePlayers()) {
            refresh(p);
        }
        return correct;
    }

    private static List<String> files() {
        List<String> out = new ArrayList<>(List.of("config.yml"));
        for (String l : LANGUAGES) {
            out.add("messages_" + l + ".yml");
        }
        return out;
    }

    /** Files of an older version: the new ones with the changes of the owner in them. The jar has the old originals in old/VERSION/. */
    private void upgrade() {
        for (String name : files()) {
            boolean texts = name.startsWith("messages_");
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
            if (!(v instanceof ConfigurationSection)) {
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
        String file = "messages_" + code + ".yml";
        YamlConfiguration all = new YamlConfiguration();
        add(all, bundled(getResource(file) != null ? file : "messages_en_en.yml"));
        if (new File(getDataFolder(), file).exists()) {
            YamlConfiguration own = readFile(file);
            if (own != null) {
                add(all, own);
            }
        } else if (getResource(file) == null) {
            getLogger().warning(file + " not found, the English texts are used");
        }
        messages = new Messages(all);
        List<String> problems = new ArrayList<>();
        Palette.load(getConfig().getConfigurationSection("style.palette"), bundled("config.yml").getConfigurationSection("style.palette"), problems);
        registry.load(getConfig().getConfigurationSection("enchants"), problems);
        loot.load(getConfig().getConfigurationSection("loot"), registry, problems);
        for (String what : List.of("fuse", "apply")) {
            int cost = getConfig().getInt("anvil.cost." + what, 0);
            if (cost != anvilCost(what)) {
                problems.add("config.yml, anvil.cost." + what + ": " + cost + " is not from 0 to 39, " + anvilCost(what) + " is used");
            }
        }
        if (!problems.isEmpty()) {
            correct = false;
        }
        problems.forEach(p -> getLogger().warning(p));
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
        // enchants and loot come only from the owner's file: a section he has emptied stays empty
        YamlConfiguration jar = bundled("config.yml");
        if (now.isConfigurationSection("enchants")) {
            jar.set("enchants", null);
        }
        if (now.isConfigurationSection("loot.tables")) {
            jar.set("loot.tables", null);
        }
        if (now.isConfigurationSection("loot.books")) {
            jar.set("loot.books", null);
        }
        now.setDefaults(jar);
        settings = now;
    }

    @Override
    public FileConfiguration getConfig() {
        if (settings == null) {
            reloadConfig();
        }
        return settings;
    }

    /** Null when the file has a mistake (or is missing); it is reported and never written over. */
    private YamlConfiguration readFile(String name) {
        File f = new File(getDataFolder(), name);
        if (!f.exists()) {
            return null;
        }
        try {
            return SafeFile.parse(Files.readAllBytes(f.toPath()));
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

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public Registry registry() {
        return registry;
    }

    public Names names() {
        return names;
    }

    public Books books() {
        return books;
    }

    public Gear gear() {
        return gear;
    }

    /** Levels of experience for "fuse" or "apply". From 40 on the client would write "Too expensive" by itself. */
    public int anvilCost(String what) {
        return Math.clamp(getConfig().getInt("anvil.cost." + what, 0), 0, 39);
    }

    public AnvilRules rules() {
        return rules;
    }

    public LootBooks loot() {
        return loot;
    }

    public MendingBan mendingBan() {
        return ban;
    }

    public MenuListener menuListener() {
        return menuListener;
    }

    public EnchantCommand command() {
        return command;
    }
}
