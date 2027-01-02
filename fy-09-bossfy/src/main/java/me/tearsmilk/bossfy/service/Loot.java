package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Weighted;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;

/** What a boss leaves behind. Immutable. Knows nothing about players, only about parts of the damage. */
public final class Loot {

    /** One line of a list: an item, money, a command or a core. */
    public static final class Entry {
        /** Exactly one of these four is set. */
        public final String item;
        public final double[] money;
        public final String command;
        public final String core;

        public final String currency;
        public final int min;
        public final int max;
        public final double weight;
        /** 0..100 */
        public final double chance;
        /** Shown instead of the name, raw text; needed for commands. */
        public final String label;
        public final boolean broadcast;

        private final String name;
        private final List<String> lore;
        private final Map<String, Integer> enchants;

        Entry(Params p) {
            String i = p.string("item", null);
            String m = p.string("money", null);
            command = p.string("command", null);
            core = p.string("core", null);
            int kinds = (i == null ? 0 : 1) + (m == null ? 0 : 1) + (command == null ? 0 : 1) + (core == null ? 0 : 1);
            if (kinds != 1) {
                p.problem("needs exactly one of item, money, command, core");
            }
            item = i;
            double[] sum = m == null ? null : range(p, "money", m);
            money = sum;
            currency = p.string("currency", "default");
            double[] amount = range(p, "amount", p.string("amount", "1"));
            min = (int) Math.max(1, amount[0]);
            max = (int) Math.max(min, amount[1]);
            weight = p.number("weight", 10, 0, 1e6);
            chance = p.number("chance", 100, 0, 100);
            label = p.text("label", "");
            broadcast = p.flag("broadcast", false);
            name = p.text("name", "");
            lore = p.lines("lore");
            enchants = new LinkedHashMap<>();
            Params e = p.child("enchants");
            e.values().forEach((k, v) -> enchants.put(k.toLowerCase(Locale.ROOT), v instanceof Number ? ((Number) v).intValue() : 1));
            p.finish();
        }

        private static double[] range(Params p, String key, String text) {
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

        /** @param saved items stored in the game, for "saved:name". Null when the server does not know the item */
        ItemStack item(Function<String, ItemStack> saved) {
            ItemStack out = item == null ? null : item.toLowerCase(Locale.ROOT).startsWith("saved:")
                    ? saved.apply(item.substring(6).toLowerCase(Locale.ROOT)) : Items.parse(item);
            if (out == null || name.isEmpty() && lore.isEmpty() && enchants.isEmpty()) {
                return out;
            }
            ItemMeta meta = out.getItemMeta();
            if (!name.isEmpty()) {
                meta.setDisplayName(me.tearsmilk.bossfy.util.Messages.format(null, name));
            }
            if (!lore.isEmpty()) {
                List<String> lines = new ArrayList<>();
                lore.forEach(l -> lines.add(me.tearsmilk.bossfy.util.Messages.format(null, l)));
                meta.setLore(lines);
            }
            enchants.forEach((k, level) -> {
                Enchantment e = k.matches("[a-z0-9_]+") ? Enchantment.getByKey(NamespacedKey.minecraft(k)) : null;
                if (e != null && meta instanceof EnchantmentStorageMeta) {
                    ((EnchantmentStorageMeta) meta).addStoredEnchant(e, level, true);
                } else if (e != null) {
                    meta.addEnchant(e, level, true);
                }
            });
            out.setItemMeta(meta);
            return out;
        }

        /** Mistakes that only show when the item is made. */
        void check(Params p, Function<String, ItemStack> saved) {
            if (item != null && !me.tearsmilk.bossfy.hook.Hooks.isCustomRef(item)) {
                if (item(saved) == null) {
                    p.problem("this server has no item '" + item + "'" + (item.contains("|") ? "" : " (a fallback can be written: NEW_ITEM|OLD_ITEM)"));
                }
                for (String k : enchants.keySet()) {
                    if (!k.matches("[a-z0-9_]+") || Enchantment.getByKey(NamespacedKey.minecraft(k)) == null) {
                        p.problem("this server has no enchantment '" + k + "'");
                    }
                }
            }
        }
    }

    /** Something one player gets. */
    public static final class Prize {
        public final Entry entry;
        /** Pieces of an item or core, or money. */
        public final double amount;
        public final String currency;

        Prize(Entry entry, double amount, String currency) {
            this.entry = entry;
            this.amount = amount;
            this.currency = currency;
        }
    }

    public final double pool;
    public final double poolPerFighter;
    public final double poolMax;
    public final String poolCurrency;
    public final double rolls;
    public final double rollsPerFighter;
    /** One roll: by weight, then by chance. */
    public final List<Entry> items;
    /** Everybody tries each of these by its chance. */
    public final List<Entry> everyone;
    /** Place to its extras. */
    public final Map<Integer, List<Entry>> top;
    public final List<Entry> lastHit;

    /** Each block is taken whole from the first source that has it: the boss, then its theme, then "default". */
    Loot(Function<String, ItemStack> saved, Params... sources) {
        Params m = first("money", sources).child("money");
        pool = m.number("pool", 0, 0, 1e12);
        poolPerFighter = m.number("per-fighter", 0, 0, 1e12);
        poolMax = m.number("max", 1e12, 0, 1e12);
        poolCurrency = m.string("currency", "default");
        m.finish();
        Params i = first("items", sources).child("items");
        rolls = i.number("rolls", 0, 0, 1000);
        rollsPerFighter = i.number("per-fighter", 0, 0, 100);
        items = list(i, "list", saved);
        i.finish();
        everyone = list(first("everyone", sources), "everyone", saved);
        lastHit = list(first("last-hit", sources), "last-hit", saved);
        Params t = first("top", sources).child("top");
        Map<Integer, List<Entry>> places = new TreeMap<>();
        for (String key : t.raw().getKeys(false)) {
            if (key.matches("[1-9]\\d?")) {
                places.put(Integer.parseInt(key), list(t, key, saved));
            }
        }
        t.finish();
        top = Collections.unmodifiableMap(places);
        for (Params p : sources) {
            for (String key : new String[] {"money", "items", "everyone", "last-hit", "top"}) {
                p.has(key);
            }
            p.finish();
        }
    }

    private static Params first(String key, Params... sources) {
        for (Params p : sources) {
            if (p.has(key)) {
                return p;
            }
        }
        return sources[sources.length - 1];
    }

    private static List<Entry> list(Params p, String key, Function<String, ItemStack> saved) {
        List<Entry> out = new ArrayList<>();
        for (Params line : p.children(key, key)) {
            Entry e = new Entry(line);
            if (e.item != null || e.money != null || e.command != null || e.core != null) {
                e.check(line, saved);
                out.add(e);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** Money for all of them together. */
    double pool(int fighters) {
        return Math.min(poolMax, pool + poolPerFighter * Math.max(0, fighters - 1));
    }

    /**
     * @param who those who take part, the best first; their parts need not add up to 1
     * @param last who dealt the last hit, or null
     */
    Map<UUID, List<Prize>> roll(Collection<DamageLedger.Share> who, UUID last, Random random) {
        Map<UUID, List<Prize>> out = new LinkedHashMap<>();
        double sum = 0;
        for (DamageLedger.Share s : who) {
            sum += s.damage;
        }
        double money = pool(who.size());
        double all = rolls + rollsPerFighter * Math.max(0, who.size() - 1);
        Weighted<Entry> table = new Weighted<>();
        items.forEach(e -> table.add(e, e.weight));
        int place = 0;
        for (DamageLedger.Share s : who) {
            place++;
            double part = sum <= 0 ? 0 : s.damage / sum;
            List<Prize> mine = new ArrayList<>();
            out.put(s.id, mine);
            double share = Math.floor(money * part * 100 + 1e-6) / 100;
            if (share > 0) {
                mine.add(new Prize(null, share, poolCurrency));
            }
            if (!table.isEmpty()) {
                double expected = all * part;
                int n = (int) expected + (random.nextDouble() < expected - Math.floor(expected) ? 1 : 0);
                for (int i = 0; i < n; i++) {
                    attempt(mine, table.pick(random), random);
                }
            }
            everyone.forEach(e -> attempt(mine, e, random));
            top.getOrDefault(place, Collections.emptyList()).forEach(e -> attempt(mine, e, random));
            if (s.id.equals(last)) {
                lastHit.forEach(e -> attempt(mine, e, random));
            }
        }
        return out;
    }

    private static void attempt(List<Prize> to, Entry e, Random random) {
        if (random.nextDouble() * 100 < e.chance) {
            double[] r = e.money != null ? e.money : new double[] {e.min, e.max};
            double n = r[0] + random.nextDouble() * (r[1] - r[0]);
            to.add(new Prize(e, e.money != null && (r[0] != Math.rint(r[0]) || r[1] != Math.rint(r[1])) ? Math.round(n * 100) / 100.0
                    : e.money != null ? Math.rint(n) : e.min + random.nextInt(e.max - e.min + 1), e.currency));
        }
    }

    /** Material for older code paths of the menu. */
    static ItemStack icon(String line, String fallback) {
        ItemStack i = Items.parse(line);
        return i != null ? i : new ItemStack(Compat.material(fallback));
    }
}
