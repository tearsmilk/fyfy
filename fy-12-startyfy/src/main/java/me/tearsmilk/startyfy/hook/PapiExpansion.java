package me.tearsmilk.startyfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.OfflinePlayer;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final StartyFyPlugin plugin;
    private final String id;

    public PapiExpansion(StartyFyPlugin plugin, String id) {
        this.plugin = plugin;
        this.id = id;
    }

    @Override
    public String getIdentifier() {
        return id;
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
        return plugin.placeholders().get(player, params);
    }
}
