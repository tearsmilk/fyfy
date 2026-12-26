package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.command.RainCommand;
import me.tearsmilk.rainfy.command.ShopCommands;
import me.tearsmilk.rainfy.hook.PapiExpansion;
import me.tearsmilk.rainfy.util.Conf;
import org.bukkit.Bukkit;

/** Purchases, menus, exports and placeholders. The main class calls these four methods and nothing else. */
public final class ShopModule {

    private final RainFyPlugin plugin;
    private final Purchases purchases;
    private final ShopGui gui;
    private final ShopGuiHook shopGui;
    private final MenuExporter exporter;

    public ShopModule(RainFyPlugin plugin) {
        this.plugin = plugin;
        this.purchases = new Purchases(plugin);
        this.gui = new ShopGui(plugin, purchases);
        this.shopGui = new ShopGuiHook(plugin, purchases);
        this.exporter = new MenuExporter(plugin, purchases, gui, shopGui);
    }

    /** Once, after everything else is ready: listeners, placeholders. */
    public void enable() {
        Bukkit.getPluginManager().registerEvents(gui, plugin);
        shopGui.register();
        plugin.sched().globalTimer(purchases::retryRefunds, 20L * 60);
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PapiExpansion(plugin).register();
        }
    }

    /** After every load of the configs, the first one included (then it is called before enable). */
    public void load() {
        plugin.saveMissing("shop.yml");
        gui.closeAll(false); // prices and rains may be different now
        gui.load(Conf.of(plugin.readYaml("shop.yml"), text -> text));
        shopGui.load();
        plugin.sched().globalLater(purchases::reportStuck, 60L); // worlds and regions of other plugins are ready by then
    }

    /** Close menus. On Folia it may run on a thread that owns no player. */
    public void disable() {
        gui.closeAll(true);
    }

    /** Add the subcommands of this package. "shop" also becomes what /rain does without arguments. */
    public void commands(RainCommand command) {
        new ShopCommands(plugin).register(command);
    }

    public Purchases purchases() {
        return purchases;
    }

    public ShopGui gui() {
        return gui;
    }

    public MenuExporter exporter() {
        return exporter;
    }
}
