package me.tearsmilk.bowfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.bow.BowItems;
import me.tearsmilk.bowfy.bow.BowState;
import me.tearsmilk.bowfy.bow.BowType;
import me.tearsmilk.bowfy.bow.BowType.Stat;
import me.tearsmilk.bowfy.economy.Economy;
import me.tearsmilk.bowfy.mode.Mode;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Locale;

/** Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final BowFyPlugin plugin;

    public PapiExpansion(BowFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "bowfy";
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
        String key = params.toLowerCase(Locale.ROOT);
        for (String kind : new String[] {"price_", "name_", "canbuy_"}) {
            if (key.startsWith(kind)) {
                return offer(player, kind, key.substring(kind.length()));
            }
        }
        if (key.equals("balance") || key.startsWith("balance_")) {
            Economy e = plugin.economy().resolve(key.equals("balance") ? null : key.substring(8));
            return e == null || player == null ? "" : plugin.purchases().money(e, e.balance(player));
        }
        if (!(player instanceof Player)) {
            return "";
        }
        Player online = (Player) player;
        EquipmentSlot hand = plugin.bowHand(online);
        BowState bow = hand == null ? null : plugin.items().read(plugin.held(online, hand));
        if (key.startsWith("has_")) {
            return bow != null && bow.modes.contains(key.substring(4)) ? "yes" : "no";
        }
        if (key.startsWith("cooldown_")) {
            Mode m = plugin.modes().get(key.substring(9));
            return m == null ? null : seconds(plugin.shooter().cooldown(online, m));
        }
        if (bow == null) {
            return "";
        }
        Mode mode = plugin.modes().get(bow.mode);
        switch (key) {
            case "bow":
                return BowItems.text(bow.type.name);
            case "bow_id":
                return bow.type.id;
            case "mode":
                return mode == null ? "" : BowItems.text(mode.name);
            case "mode_id":
                return bow.mode;
            case "rarity":
                return mode == null ? "" : BowItems.text(mode.rarity.name);
            case "modes":
                return String.valueOf(bow.modes.size());
            case "left":
                return bow.type.wear == BowType.Wear.NONE ? "" : String.valueOf(bow.left);
            case "cooldown":
                return mode == null ? "" : seconds(plugin.shooter().cooldown(online, mode));
            case "level_damage":
                return String.valueOf(bow.level(Stat.DAMAGE));
            case "level_speed":
                return String.valueOf(bow.level(Stat.SPEED));
            case "level_cooldown":
                return String.valueOf(bow.level(Stat.COOLDOWN));
            default:
                return null;
        }
    }

    private static String seconds(double n) {
        return String.format(Locale.US, "%.1f", n);
    }

    private String offer(OfflinePlayer player, String kind, String ref) {
        BowType bow = ref.startsWith("bow_") ? plugin.bows().get(ref.substring(4)) : null;
        Mode mode = ref.startsWith("mode_") ? plugin.modes().get(ref.substring(5)) : null;
        if (bow == null && mode == null) {
            return null;
        }
        double price = bow != null ? bow.price : mode.price;
        String currency = bow != null ? bow.currency : mode.currency;
        switch (kind) {
            case "price_":
                return plugin.purchases().price(price, currency);
            case "name_":
                return BowItems.text(bow != null ? bow.name : mode.name);
            default:
                return player != null && (bow != null ? bow.sold : mode.sold) && plugin.purchases().affordable(player, price, currency) ? "yes" : "no";
        }
    }
}
