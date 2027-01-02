package me.tearsmilk.relogfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.economy.Economy;
import me.tearsmilk.relogfy.stats.Stats;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final RelogFyPlugin plugin;

    public PapiExpansion(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "relogfy";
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
    public String onRequest(OfflinePlayer player, String name) {
        String params = name.toLowerCase(Locale.ROOT);
        if (params.startsWith("top_")) {
            return top(params.split("_"));
        }
        if (player == null) {
            return "";
        }
        UUID id = player.getUniqueId();
        Tag tag = plugin.combat().get(id);
        switch (params) {
            case "tagged":
                return tag == null ? "no" : "yes";
            case "time":
                return tag == null ? "0" : String.valueOf(tag.secondsLeft());
            case "bar":
                return tag == null ? "" : format(plugin.display().bar(tag.progress()));
            case "opponent":
                return tag == null ? "" : plugin.combat().opponentName(tag);
            case "opponents":
                return tag == null ? "0" : String.valueOf(tag.opponents());
            case "cause":
                return tag == null ? "" : plugin.combat().causeName(tag.cause());
            case "opponent_health":
            case "opponent_ping": {
                if (tag == null || !(player instanceof Player)) {
                    return "";
                }
                String key = params.replace('_', '-');
                String[] v = plugin.display().values((Player) player, tag);
                for (int i = 0; i < v.length; i += 2) {
                    if (v[i].equals(key)) {
                        return v[i + 1];
                    }
                }
                return "";
            }
            case "newbie":
                return String.valueOf(plugin.newbies().minutesLeft(id));
            case "kd":
                return plugin.ratio(id);
            case "balance": {
                Economy e = plugin.economy().resolve(null);
                return e == null ? "" : plugin.money().format(e.balance(player), null);
            }
            default:
                Stats.Kind kind = Stats.Kind.of(params);
                return kind == null ? null : String.valueOf(plugin.stats().get(id, kind));
        }
    }

    private static String format(String text) {
        return me.tearsmilk.relogfy.util.Colors.parse(text);
    }

    /** top_kills_1_name, top_kills_1_value */
    private String top(String[] p) {
        Stats.Kind kind = p.length == 4 ? Stats.Kind.of(p[1]) : null;
        if (kind == null) {
            return null;
        }
        try {
            int place = Integer.parseInt(p[2]);
            List<Stats.Row> rows = plugin.stats().top(kind, Math.max(0, place));
            if (place < 1 || rows.size() < place) {
                return "-";
            }
            return p[3].equals("name") ? rows.get(place - 1).name : String.valueOf(rows.get(place - 1).value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
