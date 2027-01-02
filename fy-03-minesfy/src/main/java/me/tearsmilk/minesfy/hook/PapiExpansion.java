package me.tearsmilk.minesfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.mine.Mine;
import me.tearsmilk.minesfy.util.Colors;
import org.bukkit.OfflinePlayer;

/** %minesfy_<value>_<mine>% and %minesfy_balance%. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final MinesFyPlugin plugin;

    public PapiExpansion(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "minesfy";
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
        if (params.equalsIgnoreCase("balance")) {
            Economy e = plugin.shop().economy();
            return e == null || player == null ? "" : plugin.shop().money(e, e.balance(player));
        }
        int split = params.indexOf('_');
        Mine m = split < 0 ? null : plugin.store().mine(params.substring(split + 1));
        if (m == null) {
            return null;
        }
        String key = params.substring(0, split);
        if (key.equalsIgnoreCase("resetprice")) {
            return plugin.shop().money(plugin.shop().economy(), plugin.shop().resetPrice(m));
        }
        String[] values = plugin.info().values(m);
        for (int i = 0; i < values.length; i += 2) {
            if (values[i].equalsIgnoreCase(key)) {
                return Colors.parse(values[i + 1]);
            }
        }
        return null;
    }
}
