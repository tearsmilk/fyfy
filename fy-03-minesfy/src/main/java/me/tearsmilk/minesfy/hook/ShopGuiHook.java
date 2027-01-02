package me.tearsmilk.minesfy.hook;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.mine.Mine;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;

/**
 * EconomyShopGUI (free and premium) as a storefront. Its items cannot run commands
 * in the free version, so its transaction is cancelled for our items and the same
 * purchase is made by this plugin. That also means there is only one payment path.
 */
public final class ShopGuiHook implements Listener {

    private final MinesFyPlugin plugin;
    private volatile ConfigurationSection links;

    public ShopGuiHook(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    public File file() {
        return new File(plugin.getDataFolder(), "economyshopgui.yml");
    }

    public void load() {
        links = YamlConfiguration.loadConfiguration(file()).getConfigurationSection("links");
    }

    @SuppressWarnings("unchecked")
    public boolean register() {
        load();
        try {
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("me.gypopo.economyshopgui.api.events.PreTransactionEvent");
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.LOWEST, (listener, event) -> {
                if (type.isInstance(event)) {
                    handle(event);
                }
            }, plugin);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private void handle(Event event) {
        ConfigurationSection known = links;
        if (known == null) {
            return;
        }
        try {
            Object single = event.getClass().getMethod("getShopItem").invoke(event);
            Map<?, ?> many = (Map<?, ?>) event.getClass().getMethod("getItems").invoke(event);
            Collection<?> items = single != null ? Collections.singleton(single) : many == null ? Collections.emptySet() : many.keySet();
            String target = null;
            for (Object item : items) {
                String section = String.valueOf(item.getClass().getField("section").get(item));
                String place = String.valueOf(item.getClass().getField("itemLoc").get(item));
                String number = place.substring(place.lastIndexOf('.') + 1);
                if (known.isConfigurationSection(section)) {
                    target = section + "." + number;
                }
            }
            if (target == null) {
                return;
            }
            ((Cancellable) event).setCancelled(true); // never sells the display item itself
            String order = known.getString(target);
            String kind = String.valueOf(event.getClass().getMethod("getTransactionType").invoke(event));
            if (order == null || kind.toUpperCase().contains("SELL")) {
                return;
            }
            Player player = (Player) event.getClass().getMethod("getPlayer").invoke(event);
            String[] parts = order.split(" ", 2);
            Mine m = plugin.store().mine(parts[0]);
            if (m != null && parts.length == 2) {
                plugin.sched().entity(player, () -> {
                    player.closeInventory();
                    if (parts[1].equals("@reset")) {
                        plugin.shop().buyReset(player, m);
                    } else {
                        plugin.shop().buyType(player, m, plugin.store().type(parts[1]));
                    }
                });
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("EconomyShopGUI purchase could not be read: " + e);
        }
    }
}
