package me.tearsmilk.auctionfy.gui;

import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.core.Store;
import me.tearsmilk.auctionfy.hook.Language;
import me.tearsmilk.auctionfy.hook.SystematicStones;
import me.tearsmilk.auctionfy.util.Hooks;
import me.tearsmilk.auctionfy.util.Messages;
import me.tearsmilk.auctionfy.util.Recent;
import me.tearsmilk.auctionfy.util.Texts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The things that are sold: their names, their kinds, and how they look in a menu. Main thread. */
public final class Goods {

    /** What is known about a thing, worked out once. */
    private record Facts(ItemStack one, Set<String> names, String shown, Set<String> categories, boolean readable) {}

    private final SystematicStones stones;
    private final Language language;
    private final Recent<List<Byte>, Facts> known = new Recent<>(20_000);
    private Map<String, List<String>> categories = new LinkedHashMap<>();
    private List<String> forbidden = List.of();

    public Goods(SystematicStones stones, Language language) {
        this.stones = stones;
        this.language = language;
    }

    /** @param all category: list of rules, in the order of the menu */
    public void load(ConfigurationSection all, List<String> forbidden, List<String> problems) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String key : all == null ? List.<String>of() : new ArrayList<>(all.getKeys(false))) {
            List<String> rules = all.getStringList(key);
            for (String r : rules) {
                if (r.matches("[A-Za-z0-9_]+") && !r.equalsIgnoreCase("edible") && !r.equalsIgnoreCase("enchanted") && Material.matchMaterial(r) == null) {
                    problems.add("categories.yml, " + key + ": there is no " + r + " in this version of the game");
                }
            }
            out.put(key, rules);
        }
        categories = out;
        this.forbidden = forbidden;
        forget();
    }

    /** Names or kinds are different now. */
    public void forget() {
        known.clear();
    }

    /** In the order of the menu. */
    public List<String> categories() {
        return new ArrayList<>(categories.keySet());
    }

    // ---------------------------------------------------------------- bytes

    /** One piece of it. */
    public static byte[] bytes(ItemStack item) {
        return item.asOne().serializeAsBytes();
    }

    /** One piece; a barrier when this version of the game cannot read it. */
    public ItemStack item(byte[] bytes) {
        return facts(bytes, false).one.clone();
    }

    /** Not when it is of another version of the game: the barrier in the menus must never become a real one. */
    public boolean readable(byte[] bytes) {
        return facts(bytes, false).readable;
    }

    private Facts facts(byte[] bytes, boolean pebble) {
        List<Byte> key = new java.util.AbstractList<>() {
            private final int hash = Arrays.hashCode(bytes);

            @Override
            public Byte get(int i) {
                return bytes[i];
            }

            @Override
            public int size() {
                return bytes.length;
            }

            @Override
            public int hashCode() {
                return hash;
            }
        };
        Facts f = known.get(key);
        if (f == null) {
            ItemStack one;
            try {
                one = pebble || bytes.length == 0 ? stones.icon(1) : ItemStack.deserializeBytes(bytes);
            } catch (RuntimeException e) {
                one = null;
            }
            boolean readable = one != null;
            one = one == null ? new ItemStack(Material.BARRIER) : one;
            Set<String> names = new LinkedHashSet<>();
            String own = own(one);
            String translated = pebble ? null : words(kind(one));
            String english = PlainTextComponentSerializer.plainText().serialize(kind(one));
            for (String n : new String[] {own, translated, english}) {
                if (n != null && !n.isBlank()) {
                    names.add(n.toLowerCase(Locale.ROOT).trim());
                }
            }
            f = new Facts(one, names, own != null ? own : translated != null ? translated : english, categoriesOf(one), readable);
            known.put(key, f);
        }
        return f;
    }

    // ---------------------------------------------------------------- looks

    public ItemStack icon(Lot lot) {
        return facts(lot.item(), lot.pebble()).one.asQuantity(Math.max(1, lot.amount()));
    }

    public ItemStack icon(Store.Box box) {
        return facts(box.item(), box.pebble()).one.asQuantity(Math.max(1, box.amount()));
    }

    /** With more lines below its own. @param raw with names of colours */
    public static ItemStack withLines(ItemStack item, Player viewer, List<String> raw) {
        ItemStack out = item.clone();
        ItemMeta meta = out.getItemMeta();
        if (meta == null) {
            return out;
        }
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        for (String line : raw) {
            lore.add(Texts.component(Messages.format(viewer, line)).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        meta.lore(lore.size() > 250 ? lore.subList(0, 250) : lore);
        out.setItemMeta(meta);
        return out;
    }

    // ---------------------------------------------------------------- names

    /** What this kind of thing is called, whatever somebody has written on it. */
    private static Component kind(ItemStack item) {
        ItemStack plain = item.asOne();
        plain.editMeta(m -> m.customName(null));
        return plain.effectiveName();
    }

    /** The name somebody or a plugin has given it; null when it has none. */
    private static String own(ItemStack item) {
        ItemMeta m = item.getItemMeta();
        Component c = m == null ? null : m.customName();
        String s = c == null ? null : PlainTextComponentSerializer.plainText().serialize(c).trim();
        return s == null || s.isEmpty() ? null : s;
    }

    /** In the language of the reader; its own name behind it. The mouse shows the thing itself. */
    public Component name(ItemStack item) {
        Component c = kind(item);
        ItemMeta m = item.getItemMeta();
        if (m != null && m.customName() != null) {
            Component own = m.customName().decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
            // a head with a name and a title are things of their own, and "Player Head" in front of it only confuses. Anything else says what it really is: names can lie
            c = item.getType() == Material.PLAYER_HEAD || stones.isTitle(item) ? own : Component.empty().append(c).append(Component.text(" (")).append(own).append(Component.text(")"));
        }
        return c.hoverEvent(item.asOne().asHoverEvent());
    }

    /** In the language of the server; null when it is not known. */
    private String words(Component c) {
        StringBuilder b = new StringBuilder();
        if (!words(c, b)) {
            return null;
        }
        return b.toString();
    }

    private boolean words(Component c, StringBuilder b) {
        if (c instanceof TranslatableComponent t) {
            String text = language.get(t.key());
            if (text == null) {
                return false;
            }
            for (var arg : t.arguments()) {
                StringBuilder a = new StringBuilder();
                if (!words(arg.asComponent(), a)) {
                    return false;
                }
                text = text.replaceFirst("%(\\d+\\$)?s", java.util.regex.Matcher.quoteReplacement(a.toString()));
            }
            b.append(text);
        } else if (c instanceof TextComponent t) {
            b.append(t.content());
        }
        for (Component child : c.children()) {
            if (!words(child, b)) {
                return false;
            }
        }
        return true;
    }

    /** Small letters: its own name, the one in the language of the server, the English one. */
    public Set<String> names(Lot lot) {
        return facts(lot.item(), lot.pebble()).names;
    }

    /** For TAB. */
    public String shown(Lot lot) {
        return facts(lot.item(), lot.pebble()).shown;
    }

    public ItemStack one(Lot lot) {
        return facts(lot.item(), lot.pebble()).one;
    }

    /** A title of Systematic on a tag. */
    public boolean isTitle(ItemStack item) {
        return stones.isTitle(item);
    }

    /** Null when it is no title. Two tags with the same title are never equal items: every copy has a mark of its own. */
    public String titleId(ItemStack item) {
        return stones.titleId(item);
    }

    public boolean isPebble(ItemStack item) {
        return item != null && stones.is(item);
    }

    /** The same material, the same own name and the same mark of another plugin; enchantments and wear do not count. */
    public boolean sameKind(ItemStack a, ItemStack b) {
        return a.getType() == b.getType() && String.valueOf(own(a)).equalsIgnoreCase(String.valueOf(own(b))) && String.valueOf(Hooks.id(a)).equals(String.valueOf(Hooks.id(b)))
                && kind(a).equals(kind(b));
    }

    // ---------------------------------------------------------------- kinds

    public Set<String> categories(Lot lot) {
        return facts(lot.item(), lot.pebble()).categories;
    }

    private Set<String> categoriesOf(ItemStack item) {
        Set<String> out = new HashSet<>();
        if (stones.isTitle(item) && categories.containsKey("titles")) {
            return Set.of("titles");
        }
        for (Map.Entry<String, List<String>> c : categories.entrySet()) {
            if (c.getValue().stream().anyMatch(r -> fits(r, item))) {
                out.add(c.getKey());
            }
        }
        if (out.isEmpty() && categories.containsKey("other")) {
            out.add("other");
        }
        return out;
    }

    /** Whether the owner does not want it on the auction. */
    public boolean forbidden(ItemStack item) {
        return forbidden.stream().anyMatch(r -> fits(r, item));
    }

    /**
     * MATERIAL, *_SWORD, #minecraft:logs, edible, enchanted, name:part of its own name, data:plugin:key or data:plugin:key=value
     * (a mark another plugin has put on it), nexo:id, oraxen:id, itemsadder:id.
     */
    static boolean fits(String rule, ItemStack item) {
        String r = rule.trim();
        String low = r.toLowerCase(Locale.ROOT);
        if (low.equals("edible")) {
            return item.getType().isEdible();
        }
        if (low.equals("enchanted")) {
            return !item.getEnchantments().isEmpty() || item.getType() == Material.ENCHANTED_BOOK;
        }
        if (low.startsWith("name:")) {
            String own = own(item);
            return own != null && own.toLowerCase(Locale.ROOT).contains(low.substring(5).trim());
        }
        if (low.startsWith("data:")) {
            String[] f = r.substring(5).split("=", 2);
            NamespacedKey key = NamespacedKey.fromString(f[0].trim().toLowerCase(Locale.ROOT));
            var data = item.getPersistentDataContainer();
            if (key == null || !data.has(key)) {
                return false;
            }
            return f.length == 1 || Marks.value(data, key).equalsIgnoreCase(f[1].trim());
        }
        if (Hooks.isCustomRef(low)) {
            return r.equalsIgnoreCase(Hooks.id(item));
        }
        if (low.startsWith("#")) {
            NamespacedKey key = NamespacedKey.fromString(low.substring(1));
            if (key == null) {
                return false;
            }
            Tag<Material> items = org.bukkit.Bukkit.getTag(Tag.REGISTRY_ITEMS, key, Material.class);
            Tag<Material> blocks = org.bukkit.Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material.class);
            return items != null && items.isTagged(item.getType()) || blocks != null && blocks.isTagged(item.getType());
        }
        String name = item.getType().name();
        return low.contains("*") ? Pattern.matches(Arrays.stream(low.split("\\*", -1)).map(Pattern::quote).reduce((a, b) -> a + ".*" + b).orElse(""), name.toLowerCase(Locale.ROOT)) : name.equalsIgnoreCase(r);
    }
}
