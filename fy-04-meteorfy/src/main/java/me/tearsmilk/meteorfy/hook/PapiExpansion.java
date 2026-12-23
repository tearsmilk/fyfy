package me.tearsmilk.meteorfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.economy.Economy;
import me.tearsmilk.meteorfy.meteor.Meteor;
import me.tearsmilk.meteorfy.meteor.MeteorType;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final MeteorFyPlugin plugin;

    public PapiExpansion(MeteorFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "meteorfy";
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
        Meteor m = plugin.meteors().current();
        MeteorType t = plugin.types().get(rest);
        switch (key) {
            case "price":
                return t == null ? null : plugin.purchases().price(t);
            case "name":
                return t == null ? null : Messages.format(null, t.name);
            case "canbuy": {
                Economy e = t == null ? null : plugin.economy().resolve(t.currency);
                return e == null || player == null ? "no" : e.balance(player) >= plugin.purchases().price(e, t) ? "yes" : "no";
            }
            case "balance": {
                Economy e = plugin.economy().resolve(rest);
                return e == null || player == null ? "" : plugin.purchases().money(e, e.balance(player));
            }
            case "queue":
                return String.valueOf(plugin.queue().list().size());
            case "next": {
                if (plugin.meteors().waitsForPlayers()) {
                    return plugin.messages().get("info.waiting-short");
                }
                long next = plugin.meteors().nextIn();
                return next < 0 ? "-" : plugin.meteors().time(next);
            }
            case "state":
                return plugin.messages().get("state." + (m == null ? "none" : m.state().name().toLowerCase(Locale.ROOT)));
            case "type":
            case "rarity":
            case "world":
            case "x":
            case "y":
            case "z":
            case "time":
            case "blocks":
            case "total":
                if (m == null || m.site == null) {
                    return "-";
                }
                String[] values = plugin.meteors().values(m);
                for (int i = 0; i < values.length; i += 2) {
                    if (values[i].equals(key)) {
                        return Messages.format(null, values[i + 1]);
                    }
                }
                return "-";
            default:
                return null;
        }
    }
}
