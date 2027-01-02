package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Menu;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * /ps upgrade: the strong claim blocks get more durability for netherite ingots. The price of a level counts from the
 * level the claim has: 3 to 5 costs what 5 costs less what 3 cost. The new durability is on the disk before the ingots
 * leave the inventory.
 */
final class ClaimStrength {

    private final ClaimsModule claims;
    private final StartyFyPlugin plugin;
    private volatile Set<String> tiers = Collections.emptySet();
    private volatile Material pay = Material.NETHERITE_INGOT;
    /** tier -> level -> ingots from the first level of the block to that level. */
    private volatile Map<String, TreeMap<Integer, Integer>> costs = Collections.emptyMap();

    ClaimStrength(ClaimsModule claims, StartyFyPlugin plugin) {
        this.claims = claims;
        this.plugin = plugin;
    }

    void reload(ConfigurationSection s, Problems problems) {
        Set<String> t = new HashSet<>();
        Map<String, TreeMap<Integer, Integer>> c = new HashMap<>();
        if (s != null) {
            s.getStringList("tiers").forEach(x -> t.add(x.toLowerCase(Locale.ROOT)));
            Material m = Compat.material(s.getString("item", "NETHERITE_INGOT"));
            pay = m == null ? Material.NETHERITE_INGOT : m;
            ConfigurationSection all = s.getConfigurationSection("costs");
            for (String tier : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
                TreeMap<Integer, Integer> table = new TreeMap<>();
                ConfigurationSection one = all.getConfigurationSection(tier);
                for (String level : one == null ? Collections.<String>emptySet() : one.getKeys(false)) {
                    try {
                        table.put(Integer.parseInt(level), Math.max(0, one.getInt(level)));
                    } catch (NumberFormatException e) {
                        problems.add("modules/claims.yml", "strength.costs." + tier + ": levels are numbers - " + level);
                    }
                }
                c.put(tier.toLowerCase(Locale.ROOT), table);
            }
        }
        tiers = t;
        costs = c;
    }

    /** Ingots from the level the claim has to the one wanted; -1 = that level cannot be bought. No Bukkit. */
    static int price(TreeMap<Integer, Integer> table, int now, int wanted, int most) {
        if (table == null || wanted <= now || wanted > most || !table.containsKey(wanted)) {
            return -1;
        }
        Integer had = table.get(now);
        return Math.max(0, table.get(wanted) - (had == null ? 0 : had));
    }

    boolean here(Claim c) {
        PrivateBlocks.Kind k = c.block == null ? null : claims.blocks.kind(c.kind);
        return k != null && k.durability > 0 && tiers.contains(k.id);
    }

    void open(Player p, Claim c) {
        if (!here(c)) {
            plugin.messages().send(p, "claims.strength-not-here");
            return;
        }
        Messages m = plugin.messages();
        PrivateBlocks.Kind k = claims.blocks.kind(c.kind);
        int max = claims.blocks.max(c);
        int left = claims.blocks.shownLeft(c);
        String[] values = {"x", String.valueOf(c.block[0]), "y", String.valueOf(c.block[1]), "z", String.valueOf(c.block[2]), "left", String.valueOf(left),
                "max", String.valueOf(max), "members", String.valueOf(c.members().size()), "claim", c.name,
                "tax", m.raw(c.wear > 0 ? "claims.tax-due" : "claims.tax-none", c.wear > 0 ? "&cЕсть" : "&aНет")};
        Menu menu = plugin.icons().menu(p, "claim-strength", 3, values);
        menu.put(10, item(Icons.look(k.look, k.block), p, "info", values), null);
        ItemStack glass = Icons.look(plugin.icons().line("claim-strength", "glass", "LIGHT_BLUE_STAINED_GLASS_PANE"), Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        ItemMeta gm = glass.getItemMeta();
        gm.setDisplayName(" ");
        glass.setItemMeta(gm);
        for (int slot : new int[] {9, 11, 17}) {
            menu.put(slot, glass.clone(), null);
        }
        TreeMap<Integer, Integer> table = costs.get(k.id);
        int top = table == null || table.isEmpty() ? k.durability : table.lastKey();
        for (int i = 1; i <= 5; i++) {
            int level = k.durability + i;
            int slot = 11 + i;
            int cost = price(table, max, level, top);
            String[] v = ClaimsModule.with(values, "level", String.valueOf(level), "cost", String.valueOf(cost));
            String state = level <= max ? "done" : cost < 0 ? "closed" : "buy";
            ItemStack ingot = item(new ItemStack(pay, level), p, state, v);
            int wanted = level;
            menu.put(slot, ingot, !state.equals("buy") ? null : (pl, type) -> {
                buy(pl, c, wanted);
                if (claims.index().byName(c.name) == c) {
                    open(pl, c);
                } else {
                    pl.closeInventory();
                }
            });
        }
        plugin.menus().open(p, menu);
    }

    private ItemStack item(ItemStack item, Player p, String what, String... values) {
        Messages m = plugin.messages();
        String path = "gui.claim-strength." + what;
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(Messages.format(p, m.raw(path + ".name", what), values));
        List<String> lore = new ArrayList<>();
        for (String line : m.rawList(path + ".lore")) {
            lore.add(Messages.format(p, line, values));
        }
        meta.setLore(lore);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    private int count(Player p) {
        int n = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) {
            if (i != null && i.getType() == pay && !i.hasItemMeta()) {
                n += i.getAmount();
            }
        }
        return n;
    }

    /** One level, on the thread of the player; the menu gives one click per drawing. */
    void buy(Player p, Claim c, int level) {
        if (claims.index().byName(c.name) != c || !here(c) || !claims.manages(p, c)) {
            plugin.messages().send(p, "claims.not-yours", "claim", c.name);
            return;
        }
        PrivateBlocks.Kind k = claims.blocks.kind(c.kind);
        int before = claims.blocks.max(c);
        TreeMap<Integer, Integer> table = costs.get(k.id);
        int cost = price(table, before, level, table == null || table.isEmpty() ? k.durability : table.lastKey());
        if (cost < 0) {
            return;
        }
        if (count(p) < cost) {
            plugin.messages().send(p, "claims.strength-no-ingots", "cost", String.valueOf(cost), "have", String.valueOf(count(p)));
            return;
        }
        synchronized (claims) {
            if (claims.blocks.max(c) != before || claims.index().byName(c.name) != c) {
                return; // somebody else was faster, or the claim was replaced
            }
            c.bonus = level - k.durability;
        }
        if (!claims.writeNow()) { // on the disk before the ingots go
            synchronized (claims) {
                if (claims.blocks.max(c) == level) {
                    c.bonus = before - k.durability;
                }
            }
            plugin.messages().send(p, "command.error");
            return;
        }
        Map<Integer, ItemStack> missing = cost == 0 ? Collections.<Integer, ItemStack>emptyMap() : p.getInventory().removeItem(new ItemStack(pay, cost));
        if (!missing.isEmpty()) { // they went somewhere in the meantime: all back as it was
            int short_ = 0;
            for (ItemStack i : missing.values()) {
                short_ += i.getAmount();
            }
            if (cost - short_ > 0) {
                p.getInventory().addItem(new ItemStack(pay, cost - short_));
            }
            synchronized (claims) {
                if (claims.blocks.max(c) == level) {
                    c.bonus = before - k.durability;
                }
            }
            claims.save();
            plugin.messages().send(p, "claims.strength-no-ingots", "cost", String.valueOf(cost), "have", String.valueOf(count(p)));
            return;
        }
        plugin.messages().send(p, "claims.strength-done", "claim", c.name, "max", String.valueOf(level), "cost", String.valueOf(cost));
    }
}
