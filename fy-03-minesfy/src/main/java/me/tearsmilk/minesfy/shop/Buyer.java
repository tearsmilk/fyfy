package me.tearsmilk.minesfy.shop;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.mine.Mine;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Buys resources from players. Prices are in buyer.yml, a mine can pay more or less. */
public final class Buyer {

    private final MinesFyPlugin plugin;
    private volatile Map<Material, Double> prices = Collections.emptyMap();
    private volatile Map<String, Double> bonuses = Collections.emptyMap();

    public Buyer(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(YamlConfiguration yaml) {
        Map<Material, Double> out = new LinkedHashMap<>();
        ConfigurationSection s = yaml.getConfigurationSection("prices");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                Material m = Material.matchMaterial(key); // unknown ones belong to newer versions
                if (m != null && m.isItem() && s.getDouble(key) > 0) {
                    out.put(m, s.getDouble(key));
                }
            }
        }
        prices = Collections.unmodifiableMap(out);
        Map<String, Double> extra = new LinkedHashMap<>();
        ConfigurationSection b = yaml.getConfigurationSection("bonuses");
        if (b != null) {
            for (String key : b.getKeys(false)) {
                extra.put(key, Math.max(0D, b.getDouble(key)));
            }
        }
        bonuses = extra;
    }

    public Map<Material, Double> prices() {
        return prices;
    }

    /** Best bonus the player has (minesfy.bonus.<name>) times the multiplier of the mine. */
    public double multiplier(Player player, Mine m) {
        double best = 1;
        for (Map.Entry<String, Double> e : bonuses.entrySet()) {
            // isPermissionSet keeps operators from getting every bonus by accident
            if (e.getValue() > best && player.isPermissionSet("minesfy.bonus." + e.getKey()) && player.hasPermission("minesfy.bonus." + e.getKey())) {
                best = e.getValue();
            }
        }
        // a mine that is closed for the player does not pay its better price either
        return best * (m == null || !plugin.store().registered(m) || !plugin.service().mayMine(player, m) ? 1 : m.buyerMultiplier);
    }

    public Economy economy() {
        return plugin.economy().resolve(plugin.getConfig().getString("buyer.currency", "default"));
    }

    /** Renamed, enchanted and custom-model items are never bought: they are somebody's treasure or another plugin's item. */
    private static boolean plain(ItemStack item) {
        return item != null && item.getType() != Material.AIR && !item.hasItemMeta();
    }

    public int count(Player player, Material material) {
        int n = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (plain(item) && item.getType() == material) {
                n += item.getAmount();
            }
        }
        return n;
    }

    /** @param only one material, or null for everything that has a price. Runs on the player's thread. */
    public boolean sell(Player player, Mine m, Material only) {
        return sell(player, m, only, -1);
    }

    /** @param slot only this inventory slot, or -1 for all */
    public boolean sell(Player player, Mine m, Material only, int slot) {
        if (!player.hasPermission("minesfy.sell")) {
            plugin.messages().send(player, "general.no-permission");
            return false;
        }
        Economy economy = economy();
        if (economy == null) {
            plugin.messages().send(player, "shop.no-economy");
            return false;
        }
        double multiplier = multiplier(player, m);
        ItemStack[] before = player.getInventory().getStorageContents();
        ItemStack[] after = before.clone();
        double sum = 0;
        int amount = 0;
        for (int i = 0; i < before.length; i++) {
            ItemStack item = before[i];
            Double price = (slot < 0 || slot == i) && plain(item) && (only == null || item.getType() == only) ? prices.get(item.getType()) : null;
            if (price != null) {
                sum += price * item.getAmount() * multiplier;
                amount += item.getAmount();
                after[i] = null;
            }
        }
        sum = economy.whole() ? Math.floor(sum) : Math.floor(sum * 100D) / 100D;
        if (amount == 0) {
            plugin.messages().send(player, "buyer.nothing");
            return false;
        }
        if (sum <= 0) {
            plugin.messages().send(player, "buyer.too-little");
            return false;
        }
        player.getInventory().setStorageContents(after);
        if (!economy.deposit(player, sum)) {
            player.getInventory().setStorageContents(before);
            plugin.messages().send(player, "buyer.failed");
            return false;
        }
        plugin.messages().send(player, "buyer.sold", "amount", String.valueOf(amount), "price", plugin.shop().money(economy, sum));
        return true;
    }
}
