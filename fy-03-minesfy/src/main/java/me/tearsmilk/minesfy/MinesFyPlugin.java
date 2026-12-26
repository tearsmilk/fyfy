package me.tearsmilk.minesfy;

import me.tearsmilk.minesfy.command.MinesCommand;
import me.tearsmilk.minesfy.economy.EconomyService;
import me.tearsmilk.minesfy.gui.Icons;
import me.tearsmilk.minesfy.gui.MenuListener;
import me.tearsmilk.minesfy.gui.Menus;
import me.tearsmilk.minesfy.hook.PapiExpansion;
import me.tearsmilk.minesfy.hook.ShopGuiHook;
import me.tearsmilk.minesfy.hook.WorldGuardHook;
import me.tearsmilk.minesfy.listener.ProtectionListener;
import me.tearsmilk.minesfy.listener.WandListener;
import me.tearsmilk.minesfy.mine.Cuboid;
import me.tearsmilk.minesfy.mine.Displays;
import me.tearsmilk.minesfy.mine.Info;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.mine.MineService;
import me.tearsmilk.minesfy.mine.MineType;
import me.tearsmilk.minesfy.mine.Store;
import me.tearsmilk.minesfy.shop.Buyer;
import me.tearsmilk.minesfy.shop.MenuExporter;
import me.tearsmilk.minesfy.shop.MineShop;
import me.tearsmilk.minesfy.util.Compat;
import me.tearsmilk.minesfy.util.FileUpdates;
import me.tearsmilk.minesfy.util.IdentityMoves;
import me.tearsmilk.minesfy.util.Messages;
import me.tearsmilk.minesfy.util.Panels;
import me.tearsmilk.minesfy.util.SafeFile;
import me.tearsmilk.minesfy.util.Sched;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** MinesFy (fy-03) by tearsmilk. */
public final class MinesFyPlugin extends JavaPlugin {

    private Sched sched;
    private volatile Messages messages;
    private EconomyService economy;
    private Store store;
    private MineService service;
    private Info info;
    private Displays displays;
    private MineShop shop;
    private Buyer buyer;
    private Icons icons;
    private Menus menus;
    private MenuListener menuListener;
    private WandListener wand;
    private WorldGuardHook worldGuard;
    private ShopGuiHook shopGui;
    private MenuExporter exporter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        economy = new EconomyService(getDataFolder(), getLogger());
        store = new Store(this);
        service = new MineService(this);
        info = new Info(this);
        displays = new Displays(this);
        shop = new MineShop(this);
        buyer = new Buyer(this);
        icons = new Icons(this);
        menus = new Menus(this, icons);
        menuListener = new MenuListener(this);
        wand = new WandListener(this);
        worldGuard = new WorldGuardHook(this);
        shopGui = new ShopGuiHook(this);
        exporter = new MenuExporter(this);
        loadFiles();
        store.loadMines();

        IdentityMoves.start(this, (from, to) -> CompletableFuture.completedFuture(IdentityMoves.what("money", economy.builtIn().move(from, to), "paid orders", store.move(from, to))));
        for (Listener l : new Listener[] {displays, menuListener, wand, new ProtectionListener(this)}) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        PluginCommand command = getCommand("mines");
        MinesCommand executor = new MinesCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(this).register();
        }
        if (getServer().getPluginManager().getPlugin("EconomyShopGUI") != null
                || getServer().getPluginManager().getPlugin("EconomyShopGUI-Premium") != null) {
            shopGui.register();
        }
        sched.globalTimer(service::tick, 20L);
        sched.globalTimer(displays::tick, 20L);
        if (Panels.supported()) {
            sched.globalTimer(displays::spin, Panels.STEP);
        }
        sched.globalTimer(() -> {
            economy.builtIn().save();
            store.saveState();
        }, 20L * 60);
        getLogger().info("MinesFy " + getDescription().getVersion() + ": " + store.mines().size() + " mines, " + store.types().size() + " types"
                + (sched.isFolia() ? ", Folia mode" : ""));
    }

    @Override
    public void onDisable() {
        if (menuListener != null) {
            menuListener.closeAll(true);
        }
        if (displays != null) {
            displays.clearAll();
        }
        if (store != null) {
            for (Mine m : store.mines()) {
                synchronized (m) {
                    if (m.resetting) { // half filled: fill it again after the start
                        m.current = null;
                        m.resetting = false;
                    }
                }
            }
            store.saveState();
        }
        if (economy != null) {
            economy.builtIn().save();
        }
    }

    public void reloadAll() {
        reloadConfig();
        menuListener.closeAll(false);
        store.saveState();
        economy.builtIn().reload();
        loadFiles();
        store.loadMines();
        shopGui.load();
        displays.clearAll();
        displays.tick();
    }

    private void loadFiles() {
        String language = getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT);
        saveMissing("messages_ru_ru.yml");
        saveMissing("messages_en_en.yml");
        saveMissing("buyer.yml");
        updateFiles();
        String file = "messages_" + language + ".yml";
        if (!new File(getDataFolder(), file).exists()) {
            getLogger().warning(file + " not found, using messages_ru_ru.yml");
            file = "messages_ru_ru.yml";
        }
        YamlConfiguration texts = read(file);
        String bundled = getResource(file) != null ? file : "messages_en_en.yml";
        try (InputStream in = getResource(bundled)) {
            texts.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            getLogger().warning("Could not read the bundled " + bundled + ": " + e.getMessage());
        }
        messages = new Messages(texts);
        economy.configure(getConfig().getString("economy.provider", "auto"), getConfig().getDouble("economy.builtin.start-balance", 0D));
        for (String name : new String[] {"rarities.yml", "buyer.yml", "menus.yml"}) {
            saveMissing(name);
        }
        store.loadRarities(read("rarities.yml"));
        store.loadTypes(getFile());
        buyer.load(read("buyer.yml"), bundled("buyer.yml"));
        icons.load(read("menus.yml"));
    }

    private void updateFiles() {
        try {
            for (String name : new String[] {"messages_ru_ru", "messages_en_en"}) {
                if (FileUpdates.texts(new File(getDataFolder(), name + ".yml"), getResource("updates/" + name + ".txt"))) {
                    getLogger().info(name + ".yml was brought up to date; lines you have changed yourself were kept");
                }
            }
            if (FileUpdates.section(new File(getDataFolder(), "buyer.yml"), "categories", getResource("buyer.yml"))) {
                getLogger().info("buyer.yml: added the categories");
            }
        } catch (IOException e) {
            getLogger().warning("Could not update the files of the previous version: " + e);
        }
    }

    private void saveMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    /** A file with a typo is reported and replaced by the bundled one in memory, never overwritten on disk. */
    private YamlConfiguration read(String name) {
        YamlConfiguration yaml = readFile(new File(getDataFolder(), name));
        if (yaml != null) {
            return yaml;
        }
        return bundled(name);
    }

    private YamlConfiguration bundled(String name) {
        InputStream in = getResource(name);
        return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    private YamlConfiguration readFile(File file) {
        try {
            return SafeFile.parse(Files.readAllBytes(file.toPath()));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(file.getName() + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    // ---- actions shared by commands and menus ------------------------------

    public void teleport(Player player, Mine m) {
        if (!player.hasPermission("minesfy.tp") || !service.mayMine(player, m)) {
            messages.send(player, "general.no-permission");
            return;
        }
        Location to = m.point(m.spawn);
        if (m.world() == null) {
            messages.send(player, "general.no-world");
        } else if (to != null) {
            arrive(player, m, to);
        } else { // look for a place next to the mine, on the thread that owns it
            Location corner = new Location(m.world(), m.box.minX, m.box.maxY, m.box.minZ);
            sched.regionLater(corner, () -> {
                m.world().getChunkAt(corner);
                Location found = service.beside(m, corner);
                sched.entity(player, () -> {
                    if (found == null) {
                        messages.send(player, "mine.no-spawn");
                    } else {
                        arrive(player, m, found);
                    }
                });
            }, 1L);
        }
    }

    private void arrive(Player player, Mine m, Location to) {
        Compat.teleport(player, to);
        messages.send(player, "mine.teleported", "mine", m.name);
    }

    public boolean createType(CommandSender sender, String id, Map<String, Double> blocks) {
        if (!Store.validId(id)) {
            messages.send(sender, "edit.bad-id");
            return false;
        }
        if (store.type(id) != null) {
            messages.send(sender, "edit.type-exists");
            return false;
        }
        store.saveType(new MineType(id, id, store.rarities().iterator().next().id, false, "", -1, 4, 7, 3, 70,
                blocks == null ? new LinkedHashMap<>() : blocks));
        return true;
    }

    /** Switch the protection of a mine; the caller saves it. */
    public void setRegion(CommandSender sender, Mine m, Mine.Region region) {
        if (region == Mine.Region.WORLDGUARD && !worldGuard.create(m)) {
            messages.send(sender, "edit.no-worldguard");
            region = Mine.Region.NONE;
        }
        if (m.region == Mine.Region.WORLDGUARD && region != Mine.Region.WORLDGUARD) {
            worldGuard.remove(m);
        }
        m.region = region;
    }

    public void redefine(CommandSender sender, Mine m, String world, Cuboid box) {
        if (!m.world.equals(world)) {
            m.spawn = null;
            m.hologram = null;
            m.buyer = null;
        }
        World before = m.world();
        Runnable change = () -> {
            m.world = world;
            m.box = box;
            m.generation++;
        };
        if (m.region == Mine.Region.WORLDGUARD) {
            worldGuard.move(m, before, change);
        } else {
            change.run();
        }
        store.saveMine(m);
        messages.send(sender, "edit.redefined", "mine", m.name);
        service.reset(m, null); // a running reset notices the change and starts over by itself
    }

    public void deleteMine(CommandSender sender, Mine m) {
        if (m.region == Mine.Region.WORLDGUARD) {
            worldGuard.remove(m);
        }
        m.generation++;
        store.deleteMine(m);
        boolean busy;
        synchronized (m) {
            busy = m.resetting; // then the reset stops and gives the money back itself
        }
        if (!busy) {
            service.refundAll(m);
        }
        displays.clear(m.id);
        messages.send(sender, "edit.deleted", "mine", m.name);
    }

    public Sched sched() {
        return sched;
    }

    public Messages messages() {
        return messages;
    }

    public EconomyService economy() {
        return economy;
    }

    public Store store() {
        return store;
    }

    public MineService service() {
        return service;
    }

    public Info info() {
        return info;
    }

    public Displays displays() {
        return displays;
    }

    public MineShop shop() {
        return shop;
    }

    public Buyer buyer() {
        return buyer;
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

    public WandListener wand() {
        return wand;
    }

    public ShopGuiHook shopGui() {
        return shopGui;
    }

    public MenuExporter exporter() {
        return exporter;
    }
}
