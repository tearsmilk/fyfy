package me.tearsmilk.kitfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.kitfy.KitFyPlugin;
import me.tearsmilk.kitfy.core.Clock;
import me.tearsmilk.kitfy.core.Desk;
import me.tearsmilk.kitfy.economy.Economy;
import me.tearsmilk.kitfy.kit.Kit;
import me.tearsmilk.kitfy.util.Colors;
import me.tearsmilk.kitfy.util.Palette;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;

/** %kitfy_...%, see the README. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final KitFyPlugin plugin;

    public PapiExpansion(KitFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "kitfy";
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
        String text = answer(player, params.toLowerCase(Locale.ROOT));
        return text == null ? null : Colors.parse(Palette.apply(text));
    }

    private String word(String path) {
        return plugin.messages().raw("placeholder." + path, path);
    }

    private String answer(OfflinePlayer player, String p) {
        Player online = player == null ? null : player.getPlayer();
        long now = Clock.now();
        switch (p) {
            case "count":
                return String.valueOf(plugin.menus().list(online).size());
            case "ready_count":
                return online == null ? "0" : String.valueOf(plugin.menus().list(online).stream()
                        .filter(k -> plugin.claims().why(online, k) == null && plugin.desk().look(online.getUniqueId(), k.rules, now).no == null).count());
            case "box":
                return player == null ? "0" : String.valueOf(plugin.desk().waiting(player.getUniqueId()));
            case "balance": {
                Economy e = plugin.economy().resolve("");
                return player == null || e == null || Double.isNaN(e.balance(player)) ? "" : plugin.money(e, e.balance(player));
            }
            default:
        }
        int split = p.indexOf('_');
        Kit k = split < 0 ? null : plugin.kits().get(p.substring(split + 1));
        if (k == null) {
            return null;
        }
        Desk.Answer a = player == null ? new Desk.Answer() : plugin.desk().look(player.getUniqueId(), k.rules, now);
        switch (p.substring(0, split)) {
            case "cooldown":
                return a.no == null ? word("ready") : a.no == Desk.No.ONCE ? word("once") : plugin.time(a.wait);
            case "ready":
                return word(a.no == null && (online == null || plugin.claims().why(online, k) == null) ? "yes" : "no-word");
            case "claimed":
                return word(player != null && plugin.desk().claimed(player.getUniqueId(), k.id) > 0 ? "yes" : "no-word");
            case "price":
                return plugin.money(plugin.economy().resolve(k.currency), k.price);
            case "name":
                return plugin.name(k);
            default:
                return null;
        }
    }
}
