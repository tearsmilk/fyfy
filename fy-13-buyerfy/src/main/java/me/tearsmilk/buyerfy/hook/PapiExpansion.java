package me.tearsmilk.buyerfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.core.Market;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.util.Colors;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** %buyerfy_...%, see the README. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final BuyerFyPlugin plugin;

    public PapiExpansion(BuyerFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "buyerfy";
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
        String text = me.tearsmilk.buyerfy.util.Translate.plain(answer(player, params));
        return text == null ? null : Colors.parse(me.tearsmilk.buyerfy.util.Palette.apply(text));
    }

    private String answer(OfflinePlayer player, String params) {
        if (params.equalsIgnoreCase("stage")) {
            return plugin.stages() == null ? null : plugin.stages().placeholder(player, params);
        }
        if (params.toLowerCase(Locale.ROOT).startsWith("multipliers_")) {
            return plugin.multipliers() == null ? null : plugin.multipliers().placeholder(player, params.substring(12));
        }
        if (params.toLowerCase(Locale.ROOT).startsWith("trade_")) {
            return plugin.trade() == null ? null : plugin.trade().placeholder(player, params.substring(6));
        }
        if (params.toLowerCase(Locale.ROOT).startsWith("black_")) {
            return plugin.black() == null ? null : plugin.black().placeholder(player, params.substring(6));
        }
        if (params.toLowerCase(Locale.ROOT).startsWith("offers_")) {
            return plugin.offers() == null ? null : plugin.offers().placeholder(player, params.substring(7));
        }
        long now = Clock.now();
        Market market = plugin.market();
        Economy e = plugin.economy().resolve("");
        UUID id = player == null ? null : player.getUniqueId();
        String p = params.toLowerCase(Locale.ROOT);
        double rank = player != null && player.getPlayer() != null ? plugin.seller().rank(player.getPlayer()) : 1;
        switch (p) {
            case "time":
                return plugin.time(market.rotationTime(now));
            case "hot": {
                Goods g = market.goods(market.hot(), false);
                return g == null ? "" : plugin.name(g, false);
            }
            case "hot_time":
                return plugin.time(market.hotTime(now));
            case "season_time":
                return plugin.time(market.seasonTime(now));
            case "season_count":
                return String.valueOf(market.prices(true).size());
            case "multiplier":
                return id == null ? "" : BuyerFyPlugin.number(market.multiplier(id, rank, now));
            case "booster":
            case "booster_time": {
                Market.Booster b = id == null ? null : market.booster(id, now);
                b = b == null ? market.booster(Market.ALL, now) : b;
                return b == null ? "" : p.equals("booster") ? BuyerFyPlugin.number(b.multiplier) : plugin.time(b.until - now);
            }
            case "earned":
                return id == null || e == null ? "" : plugin.money(e, market.earned(id, e.id()));
            case "sold":
                return id == null ? "" : BuyerFyPlugin.number(market.sold(id, false));
            case "balance":
                return id == null || e == null || Double.isNaN(e.balance(player)) ? "" : plugin.money(e, e.balance(player));
            default:
        }
        if (p.startsWith("top_name_") || p.startsWith("top_earned_")) {
            try {
                int place = Integer.parseInt(p.substring(p.lastIndexOf('_') + 1));
                List<Map.Entry<String, Double>> top = e == null || place < 1 ? null : plugin.top();
                return top == null || top.size() < place ? "-" : p.startsWith("top_name_") ? top.get(place - 1).getKey() : plugin.money(e, top.get(place - 1).getValue());
            } catch (NumberFormatException x) {
                return null;
            }
        }
        boolean season = p.startsWith("season_");
        String rest = season ? params.substring(7) : params;
        int split = rest.indexOf('_');
        if (split < 0) {
            return null;
        }
        String key = rest.substring(split + 1);
        Market.Offer o = offer(key, season, id, now);
        switch (rest.substring(0, split).toLowerCase(Locale.ROOT)) {
            case "price":
                return o == null ? "-" : plugin.money(o.goods, o.price * (season || id == null ? 1 : market.multiplier(id, rank, now)));
            case "trend":
                return o == null || season ? "" : o.previous <= 0 || o.previous == o.base ? "=" : o.base > o.previous ? "+" : "-";
            case "demand":
                return o == null || season ? "" : BuyerFyPlugin.number(Math.floor(o.demand));
            case "limit":
                return o == null ? "-" : o.left < 0 ? "\u221e" : String.valueOf(o.left);
            default:
                return null;
        }
    }

    private Market.Offer offer(String key, boolean season, UUID id, long now) {
        Market.Offer o = plugin.market().offer(key, season, id, false, now);
        return o != null ? o : plugin.market().offer(key.toUpperCase(Locale.ROOT), season, id, false, now);
    }
}
