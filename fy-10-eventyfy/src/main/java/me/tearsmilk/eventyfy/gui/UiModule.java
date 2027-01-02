package me.tearsmilk.eventyfy.gui;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.economy.Economy;
import me.tearsmilk.eventyfy.hook.PapiExpansion;
import me.tearsmilk.eventyfy.module.Module;
import me.tearsmilk.eventyfy.stats.Stats;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

/** Menus, shop, exports, placeholders; commands menu, buy, top, rewards, loot, export, eco. */
public final class UiModule implements Module {

    private final EventyFyPlugin plugin;
    private final Icons icons;
    private final MenuListener listener;
    private final Shop shop;
    private final Menus menus;

    public UiModule(EventyFyPlugin plugin) {
        this.plugin = plugin;
        this.icons = new Icons(plugin);
        this.listener = new MenuListener(plugin);
        this.shop = new Shop(plugin);
        this.menus = new Menus(plugin, icons, listener, shop);
    }

    @Override
    public void enable() {
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        Bukkit.getPluginManager().registerEvents(new KillListener(plugin), plugin);
        new UiCommands(plugin, menus, shop, new MenuExporter(plugin, icons, shop)).register();
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                new PapiExpansion(plugin, this, "eventyfy").register();
                new PapiExpansion(plugin, this, "volcanofy").register(); // texts made for VolcanoFy
            } catch (LinkageError | RuntimeException e) {
                plugin.trouble("PlaceholderAPI", e);
            }
        }
    }

    @Override
    public void reload() {
        plugin.saveMissing("menus.yml");
        org.bukkit.configuration.file.YamlConfiguration y = plugin.read("menus.yml");
        y.setDefaults(plugin.bundled("menus.yml"));
        icons.load(y);
        listener.closeAll(false);
    }

    @Override
    public void disable() {
        listener.closeAll(true);
    }

    public Shop shop() {
        return shop;
    }

    /** One line about what goes on now. Any thread. */
    public String state() {
        return menus.state();
    }

    /** A number of a counter as players read it. */
    public String value(Stats.Stat stat, double value) {
        return menus.value(stat, value);
    }

    public String balance(OfflinePlayer player) {
        Economy e = shop.economy("default");
        return e == null ? "" : shop.money(e, e.balance(player));
    }
}
