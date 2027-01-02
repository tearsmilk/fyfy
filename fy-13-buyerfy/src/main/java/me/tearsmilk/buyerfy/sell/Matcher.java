package me.tearsmilk.buyerfy.sell;

import me.tearsmilk.buyerfy.core.Goods;
import me.tearsmilk.buyerfy.hook.Hooks;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Says which goods an item in the inventory is. A treasure of a player or of another plugin is never mistaken for a plain resource. */
public final class Matcher {

    private static final class Saved {
        final Goods goods;
        final ItemStack item;

        Saved(Goods goods, ItemStack item) {
            this.goods = goods;
            this.item = item;
        }
    }

    private final boolean onlyPlain;
    private final Map<Material, List<Goods>> plain = new HashMap<>();
    private final Map<String, List<Goods>> ids = new HashMap<>();
    private final List<Saved> saved = new ArrayList<>();

    public Matcher(Collection<Goods> goods, boolean onlyPlain, Function<String, ItemStack> items) {
        this.onlyPlain = onlyPlain;
        for (Goods g : goods) {
            if (g.match == Goods.Match.PLAIN) {
                Material m = Material.matchMaterial(g.item);
                if (m != null) {
                    plain.computeIfAbsent(m, k -> new ArrayList<>()).add(g);
                }
            } else if (g.match == Goods.Match.ID) {
                ids.computeIfAbsent(g.item.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(g);
            } else {
                ItemStack item = items.apply(g.item.substring(6));
                if (item != null) {
                    saved.add(new Saved(g, item));
                }
            }
        }
    }

    /** The goods this item counts as, usually one or none. The most exact kind of match wins. */
    public List<Goods> find(ItemStack item) {
        List<Goods> out = new ArrayList<>();
        if (item == null || item.getType() == Material.AIR) {
            return out;
        }
        String id = item.hasItemMeta() ? Hooks.id(item) : null;
        if (id != null) {
            out.addAll(ids.getOrDefault(id.toLowerCase(Locale.ROOT), new ArrayList<>()));
        }
        for (Goods.Match how : new Goods.Match[] {Goods.Match.EXACT, Goods.Match.NAME}) {
            if (out.isEmpty()) {
                saved(item, how, out);
            }
        }
        if (out.isEmpty() && id == null && plain.containsKey(item.getType()) && plain(item)) {
            out.addAll(plain.get(item.getType()));
        }
        if (out.isEmpty()) {
            saved(item, Goods.Match.MATERIAL, out);
        }
        return out;
    }

    private void saved(ItemStack item, Goods.Match how, List<Goods> out) {
        for (Saved s : saved) {
            if (s.goods.match == how && s.item.getType() == item.getType() && (how == Goods.Match.MATERIAL || how == Goods.Match.EXACT && s.item.isSimilar(item)
                    || how == Goods.Match.NAME && item.hasItemMeta() && name(s.item).equals(name(item)))) {
                out.add(s.goods);
            }
        }
    }

    private static String name(ItemStack item) {
        ItemMeta m = item.getItemMeta();
        return m != null && m.hasDisplayName() ? m.getDisplayName() : "";
    }

    private boolean plain(ItemStack item) {
        if (!item.hasItemMeta()) {
            return true;
        }
        ItemMeta m = item.getItemMeta();
        if (onlyPlain || m == null) {
            return false;
        }
        // the owner allows data of other plugins; what somebody has worked on or put something into stays his all the same
        // a head with a face (a pebble of Systematic while it is off, a trophy) is not a plain head
        return !m.hasDisplayName() && !m.hasEnchants() && !(m instanceof BlockStateMeta) && !(m instanceof org.bukkit.inventory.meta.SkullMeta && ((org.bukkit.inventory.meta.SkullMeta) m).hasOwner()) && !m.getClass().getSimpleName().contains("Bundle")
                && !(m instanceof Damageable && ((Damageable) m).hasDamage());
    }
}
