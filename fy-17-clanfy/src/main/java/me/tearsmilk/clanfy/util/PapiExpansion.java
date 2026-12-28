package me.tearsmilk.clanfy.util;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.api.ClanFyApi;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/** %clanfy_...%, see {@link ClanFyApi#value}. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final ClanFyPlugin plugin;

    public PapiExpansion(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "clanfy";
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
        return player == null ? "" : ClanFyApi.value(player.getUniqueId(), params.toLowerCase(Locale.ROOT));
    }
}
