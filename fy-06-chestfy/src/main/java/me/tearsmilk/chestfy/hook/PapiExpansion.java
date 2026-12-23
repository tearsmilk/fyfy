package me.tearsmilk.chestfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/**
 * %chestfy_slots%, _used%, _free%, _percent%, _pages%, _bought%, _next_price%, _price_&lt;n&gt;%.
 * Loaded only when PlaceholderAPI is installed.
 * Values exist while the storage is in memory, which is always so for online players.
 */
public final class PapiExpansion extends PlaceholderExpansion {

    private final ChestFyPlugin plugin;

    public PapiExpansion(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "chestfy";
    }

    @Override
    public String getAuthor() {
        return "tearsmilk";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        Storage storage = player == null ? null : plugin.storages().loaded(player.getUniqueId());
        if (storage == null) {
            return "";
        }
        int capacity = plugin.slots().capacity(storage);
        String key = params.toLowerCase(Locale.ROOT);
        if (key.startsWith("price_")) {
            try {
                int slots = Integer.parseInt(key.substring(6));
                return slots < 1 ? null : plugin.purchases().price(storage, slots);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        switch (key) {
            case "slots":
                return String.valueOf(capacity);
            case "used":
                return String.valueOf(storage.used());
            case "free":
                return String.valueOf(Math.max(0, capacity - storage.used()));
            case "percent":
                return String.valueOf(capacity == 0 ? 100L : Math.min(100L, 100L * storage.used() / capacity));
            case "pages":
                return String.valueOf(plugin.chestMenu().pages(storage));
            case "bought":
                return String.valueOf(storage.purchased());
            case "next_price":
                return plugin.purchases().price(storage, 1);
            default:
                return null;
        }
    }
}
