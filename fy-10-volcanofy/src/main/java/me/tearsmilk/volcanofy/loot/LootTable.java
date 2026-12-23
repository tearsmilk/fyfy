package me.tearsmilk.volcanofy.loot;

import me.tearsmilk.volcanofy.hook.Hooks;
import me.tearsmilk.volcanofy.util.Compat;
import me.tearsmilk.volcanofy.util.ItemCodec;
import me.tearsmilk.volcanofy.util.Items;
import me.tearsmilk.volcanofy.util.Messages;
import me.tearsmilk.volcanofy.util.Params;
import me.tearsmilk.volcanofy.util.Problems;
import me.tearsmilk.volcanofy.util.Weighted;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

/** One list of loot. Immutable, an edit makes a new one. */
public final class LootTable {

    /** One line: an item, money, a command, or another list. */
    public static final class Entry {
        /** Exactly one of these four is set. */
        public final String item;
        public final double[] money;
        public final String command;
        public final String table;

        public final String currency;
        public final int min;
        public final int max;
        public final double weight;
        /** 0..100 */
        public final double chance;
        /** Shown instead of the name, raw text. */
        public final String label;
        /** Everybody hears who got it, and it shines brighter. */
        public final boolean rare;
        /** The line as it is written in the file. */
        final Map<String, Object> source;

        private final String name;
        private final List<String> lore;
        private final Map<String, Integer> enchants;
        /** What lies on the ground for money and commands. */
        private final String icon;

        Entry(Map<String, Object> source, Params p) {
            this.source = source;
            item = p.string("item", null);
            String m = p.string("money", null);
            command = p.string("command", null);
            String t = p.string("table", null);
            table = t == null ? null : t.toLowerCase(Locale.ROOT);
            if ((item == null ? 0 : 1) + (m == null ? 0 : 1) + (command == null ? 0 : 1) + (table == null ? 0 : 1) != 1) {
                p.problem("needs exactly one of item, money, command, table");
            }
            money = m == null ? null : range(p, "money", m);
            currency = p.string("currency", "default");
            double[] amount = range(p, "amount", p.string("amount", "1"));
            min = (int) Math.max(1, Math.min(6400, amount[0]));
            max = (int) Math.max(min, Math.min(6400, amount[1]));
            weight = p.number("weight", 10, 0, 1e6);
            chance = p.number("chance", 100, 0, 100);
            label = p.text("label", "");
            rare = p.flag("rare", false);
            name = p.text("name", "");
            lore = p.lines("lore");
            icon = p.string("icon", m != null ? "SUNFLOWER" : "PAPER");
            enchants = new LinkedHashMap<>();
            p.child("enchants").values().forEach((k, v) -> enchants.put(k.toLowerCase(Locale.ROOT), v instanceof Number ? ((Number) v).intValue() : 1));
            p.finish();
        }

        static double[] range(Params p, String key, String text) {
            String[] parts = text.trim().split("\\s*-\\s*");
            try {
                double a = Double.parseDouble(parts[0]);
                double b = parts.length > 1 ? Double.parseDouble(parts[1]) : a;
                if (a >= 0 && b >= a && parts.length < 3 && b < 1e12) {
                    return new double[] {a, b};
                }
            } catch (NumberFormatException e) {
                // reported below
            }
            p.problem("'" + key + "' must be a number or a range like \"2-5\", found '" + text + "'");
            return new double[] {1, 1};
        }

        /**
         * One piece of the item, or null when the entry has none or the server does not know it.
         *
         * @param saved items stored in the game, for "saved:name"
         */
        public ItemStack item(Function<String, ItemStack> saved) {
            ItemStack out = null;
            if (item != null) {
                String low = item.toLowerCase(Locale.ROOT);
                out = low.startsWith("saved:") ? saved.apply(low.substring(6))
                        : low.startsWith("nbt:") || low.startsWith("bukkit:") ? ItemCodec.read(item) : Items.parse(item);
            }
            if (out == null || out.getType() == Material.AIR) {
                return null;
            }
            out.setAmount(1);
            if (name.isEmpty() && lore.isEmpty() && enchants.isEmpty()) {
                return out;
            }
            ItemMeta meta = out.getItemMeta();
            if (meta == null) {
                return out;
            }
            if (!name.isEmpty()) {
                meta.setDisplayName(Messages.format(null, name));
            }
            if (!lore.isEmpty()) {
                List<String> lines = new ArrayList<>();
                lore.forEach(l -> lines.add(Messages.format(null, l)));
                meta.setLore(lines);
            }
            enchants.forEach((k, level) -> {
                Enchantment e = enchantment(k);
                if (e != null && meta instanceof EnchantmentStorageMeta) {
                    ((EnchantmentStorageMeta) meta).addStoredEnchant(e, level, true);
                } else if (e != null) {
                    meta.addEnchant(e, level, true);
                }
            });
            out.setItemMeta(meta);
            return out;
        }

        /** What a menu or the ground shows, never null. */
        public ItemStack icon(Function<String, ItemStack> saved) {
            ItemStack out = item != null ? item(saved) : Items.parse(table != null ? "CHEST" : icon);
            return out == null ? new ItemStack(Compat.material("BARRIER")) : out;
        }

        private static Enchantment enchantment(String key) {
            return key.matches("[a-z0-9_]+") ? Enchantment.getByKey(NamespacedKey.minecraft(key)) : null;
        }

        /** Mistakes that only show when the item is made. */
        void check(Params p, Function<String, ItemStack> saved, Set<String> tables) {
            if (table != null && !tables.contains(table)) {
                p.problem("there is no list '" + table + "'");
            }
            if (item != null && !Hooks.isCustomRef(item)) {
                if (item(saved) == null) {
                    p.problem("this server has no item '" + (item.length() > 60 ? item.substring(0, 20) + "..." : item) + "'"
                            + (item.contains("|") || item.contains(":") ? "" : " (a fallback can be written: NEW_ITEM|OLD_ITEM)"));
                }
                for (String k : enchants.keySet()) {
                    if (enchantment(k) == null) {
                        p.problem("this server has no enchantment '" + k + "'");
                    }
                }
            }
        }
    }

    /** The result of one roll. */
    public static final class Prize {
        public final Entry entry;
        /** Pieces of the item, or money; 1 for a command. */
        public final double amount;

        Prize(Entry entry, double amount) {
            this.entry = entry;
            this.amount = amount;
        }
    }

    /** A part of what was rolled. */
    public static Prize prize(Entry entry, double amount) {
        return new Prize(entry, amount);
    }

    public final String id;
    /** Raw text for menus. */
    public final String title;
    public final List<Entry> entries;
    private final Weighted<Entry> weighted = new Weighted<>();

    LootTable(String id, String title, List<Entry> entries) {
        this.id = id;
        this.title = title;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        entries.forEach(e -> weighted.add(e, e.weight));
    }

    static LootTable read(String id, String title, List<Map<String, Object>> lines, String where, Problems problems) {
        List<Entry> out = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> line : lines) {
            i++;
            Entry e = new Entry(line, new Params(Params.section(line), where + ", line " + i, problems));
            out.add(e);
        }
        return new LootTable(id, title, out);
    }

    /** Part of the rolls of this list that land on the entry and pass its chance, 0..1. */
    public double share(Entry e) {
        return weighted.share(e) * e.chance / 100;
    }

    /** One roll. Null when the chance of the entry did not pass or the list is empty. */
    public Prize roll(Random random, Function<String, LootTable> others) {
        LootTable from = this;
        for (int depth = 0; from != null && depth < 8; depth++) {
            Entry e = from.weighted.pick(random);
            if (e == null || random.nextDouble() * 100 >= e.chance) {
                return null;
            }
            if (e.table == null) {
                double amount = e.money != null ? Math.floor((e.money[0] + random.nextDouble() * (e.money[1] - e.money[0])) * 100) / 100
                        : e.item != null ? e.min + random.nextInt(e.max - e.min + 1) : 1;
                return new Prize(e, amount);
            }
            from = others.apply(e.table);
        }
        return null;
    }

    /** All that can come out, with the lists inside opened: entry to its part of the rolls. */
    public Map<Entry, Double> all(Function<String, LootTable> others) {
        Map<Entry, Double> out = new LinkedHashMap<>();
        collect(out, 1, others, new HashSet<>());
        return out;
    }

    private void collect(Map<Entry, Double> out, double part, Function<String, LootTable> others, Set<String> path) {
        if (!path.add(id)) {
            return;
        }
        for (Entry e : entries) {
            double share = share(e) * part;
            LootTable inner = e.table == null ? null : others.apply(e.table);
            if (inner != null) {
                inner.collect(out, share, others, path);
            } else if (e.table == null && share > 0) {
                out.merge(e, share, Double::sum);
            }
        }
        path.remove(id);
    }
}
