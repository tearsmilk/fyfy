package me.tearsmilk.systematic.util;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.api.Systematic;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/** %systematic_...%, see {@link Systematic#value}. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final SystematicPlugin plugin;

    public PapiExpansion(SystematicPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "systematic";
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
        return Systematic.value(player == null ? null : player.getUniqueId(), params.toLowerCase(Locale.ROOT));
    }
}
