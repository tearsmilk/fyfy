package me.tearsmilk.rainfy.shop;

import me.tearsmilk.rainfy.RainFyPlugin;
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
import java.util.Locale;
import java.util.Map;

/**
 * EconomyShopGUI (free and premium) as a storefront. Its items cannot run commands in the free
 * version, so its transaction is cancelled for our items and the purchase is made by this plugin.
 * That also means there is only one payment path.
 */
final class ShopGuiHook implements Listener {

    private final RainFyPlugin plugin;
    private final Purchases purchases;
    /** section -> item number -> rain id */
    private volatile ConfigurationSection links;

    ShopGuiHook(RainFyPlugin plugin, Purchases purchases) {
        this.plugin = plugin;
        this.purchases = purchases;
    }

    File file() {
        return new File(plugin.getDataFolder(), "economyshopgui.yml");
    }

    void load() {
        links = YamlConfiguration.loadConfiguration(file()).getConfigurationSection("links");
    }

    @SuppressWarnings("unchecked")
    void register() {
        try {
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("me.gypopo.economyshopgui.api.events.PreTransactionEvent");
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.LOWEST, (listener, event) -> {
                if (type.isInstance(event)) {
                    handle(event);
                }
            }, plugin);
        } catch (ClassNotFoundException | LinkageError e) {
            // not installed
        }
    }

    private void handle(Event event) {
        ConfigurationSection known = links;
        if (known == null) {
            return;
        }
        try {
            Object single = event.getClass().getMethod("getShopItem").invoke(event);
            Map<?, ?> many = single != null ? null : (Map<?, ?>) event.getClass().getMethod("getItems").invoke(event);
            Collection<?> items = single != null ? Collections.singleton(single) : many == null ? Collections.emptySet() : many.keySet();
            String target = null;
            for (Object item : items) {
                String section = String.valueOf(item.getClass().getField("section").get(item));
                String place = String.valueOf(item.getClass().getField("itemLoc").get(item));
                if (known.isConfigurationSection(section)) {
                    target = section + "." + place.substring(place.lastIndexOf('.') + 1);
                }
            }
            if (target == null) {
                return;
            }
            ((Cancellable) event).setCancelled(true); // never sells the display item itself
            String rain = known.getString(target);
            String kind = String.valueOf(event.getClass().getMethod("getTransactionType").invoke(event));
            if (rain == null || kind.toUpperCase(Locale.ROOT).contains("SELL")) {
                return;
            }
            Player player = (Player) event.getClass().getMethod("getPlayer").invoke(event);
            plugin.sched().entity(player, () -> {
                player.closeInventory();
                purchases.buy(player, plugin.rains().get(rain), null);
            });
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("EconomyShopGUI purchase could not be read: " + e);
        }
    }
}
