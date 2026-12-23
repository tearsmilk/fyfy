package me.tearsmilk.minesfy.shop;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.economy.Economy;
import me.tearsmilk.minesfy.mine.Mine;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Buys resources from players. Prices are in buyer.yml, a mine can pay more or less. */
public final class Buyer {

    /** A section of the menu. The last one collects everything that has a price but no section. */
    public static final class Category {
        public final String id;
        public final String name;
        public final String icon;
        public final String frame;
        public final Set<Material> items;

        Category(String id, String name, String icon, String frame, Set<Material> items) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.frame = frame;
            this.items = Collections.unmodifiableSet(items);
        }
    }

    private final MinesFyPlugin plugin;
    private volatile Map<Material, Double> prices = Collections.emptyMap();
    private volatile List<Category> categories = Collections.emptyList();
    private volatile Map<String, Double> bonuses = Collections.emptyMap();

    public Buyer(MinesFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param bundled the file from the jar, for looks an older file does not have */
    public void load(YamlConfiguration yaml, YamlConfiguration bundled) {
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
        categories = categories(yaml.getConfigurationSection("categories"), out.keySet(), bundled);
        Map<String, Double> extra = new LinkedHashMap<>();
        ConfigurationSection b = yaml.getConfigurationSection("bonuses");
        if (b != null) {
            for (String key : b.getKeys(false)) {
                extra.put(key, Math.max(0D, b.getDouble(key)));
            }
        }
        bonuses = extra;
    }

    private List<Category> categories(ConfigurationSection s, Set<Material> sold, YamlConfiguration bundled) {
        List<Category> out = new ArrayList<>();
        Set<Material> rest = new LinkedHashSet<>(sold);
        if (s != null) {
            for (String id : s.getKeys(false)) {
                Set<Material> items = new LinkedHashSet<>();
                for (String key : s.getStringList(id + ".items")) {
                    Material m = Material.matchMaterial(key);
                    if (m != null && rest.remove(m)) {
                        items.add(m);
                    }
                }
                if (!items.isEmpty()) {
                    out.add(new Category(id, s.getString(id + ".name", plugin.messages().raw("buyer.categories." + id, id)),
                            s.getString(id + ".icon", ""),
                            s.getString(id + ".frame", bundled.getString("categories." + id + ".frame", "")), items));
                }
            }
        }
        if (!rest.isEmpty()) {
            out.add(new Category("other", plugin.messages().raw("buyer.categories.other", "other"), "CHEST_MINECART", "", rest));
        }
        return Collections.unmodifiableList(out);
    }

    public List<Category> categories() {
        return categories;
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

    /** @param only these materials, or null for everything that has a price. Runs on the player's thread. */
    public boolean sell(Player player, Mine m, Set<Material> only) {
        return sell(player, m, only, -1);
    }

    /** @param slot only this inventory slot, or -1 for all */
    public boolean sell(Player player, Mine m, Set<Material> only, int slot) {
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
            Double price = (slot < 0 || slot == i) && plain(item) && (only == null || only.contains(item.getType())) ? prices.get(item.getType()) : null;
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
