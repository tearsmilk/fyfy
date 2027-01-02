package me.tearsmilk.totemsfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.economy.Economy;
import me.tearsmilk.totemsfy.totem.Totem;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final TotemsFyPlugin plugin;

    public PapiExpansion(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "totemsfy";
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
        int split = params.indexOf('_');
        String key = split < 0 ? params : params.substring(0, split);
        String rest = split < 0 ? "" : params.substring(split + 1);
        switch (key) {
            case "price": {
                Totem t = plugin.totems().get(rest);
                return t == null ? null : plugin.purchases().price(t);
            }
            case "name": {
                Totem t = plugin.totems().get(rest);
                return t == null ? null : plugin.items().displayName(t);
            }
            case "canbuy": {
                Totem t = plugin.totems().get(rest);
                Economy e = t == null ? null : plugin.economy().resolve(t.currency);
                return e == null || player == null ? "no" : e.balance(player) >= plugin.purchases().price(e, t) ? "yes" : "no";
            }
            case "balance": {
                Economy e = plugin.economy().resolve(rest);
                return e == null || player == null ? "" : plugin.purchases().money(e, e.balance(player));
            }
            case "charges": {
                if (!(player instanceof Player)) {
                    return "0";
                }
                ItemStack item = rest.equals("main") ? ((Player) player).getInventory().getItemInMainHand()
                        : ((Player) player).getInventory().getItemInOffHand();
                return plugin.items().read(item) == null ? "0" : String.valueOf(plugin.items().charges(item));
            }
            default:
                return null;
        }
    }
}
