package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.hook.Hooks;
import me.tearsmilk.chestfy.util.Colors;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * What may be stored and where the storage may be opened. Asked for every item before it enters
 * a slot, under the storage lock and on the player's thread: answer fast and touch nothing.
 * Boxes and bundles are looked through, otherwise they would smuggle forbidden items in.
 */
public final class ItemRules {

    /** Deeper nesting does not exist in the game; a crafted item must not make us recurse forever. */
    private static final int DEPTH = 4;

    /** The lists of config.yml, replaced as a whole at every reload. */
    private static final class Lists {
        final Set<Material> materials = EnumSet.noneOf(Material.class);
        final List<String> custom = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<Pattern> worlds = new ArrayList<>();
        boolean shulkers = true;
        long cooldownNanos;
    }

    private static Method bundleItems;

    static {
        try {
            bundleItems = Class.forName("org.bukkit.inventory.meta.BundleMeta").getMethod("getItems");
        } catch (ReflectiveOperationException ignored) {
            // before 1.17 there are no bundles
        }
    }

    private final ChestFyPlugin plugin;
    private final Map<UUID, Long> opened = new ConcurrentHashMap<>();
    private volatile Lists lists = new Lists();

    public ItemRules(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** "SHULKER*" to a pattern; everything apart from the star is taken literally. */
    static Pattern wildcard(String text) {
        String regex = "\\Q" + text.trim().replace("\\E", "").replace("*", "\\E.*\\Q") + "\\E";
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Text as people see it: no colours, lower case. */
    static String plain(String text) {
        return ChatColor.stripColor(text == null ? "" : text).toLowerCase(Locale.ROOT);
    }

    /** Called at start and at every reload, after the config was read. */
    public void load() {
        ConfigurationSection c = plugin.getConfig();
        Lists next = new Lists();
        for (String raw : c.getStringList("rules.forbidden-items")) {
            String entry = raw.trim();
            if (Hooks.isCustomRef(entry)) {
                next.custom.add(entry.toLowerCase(Locale.ROOT));
                continue;
            }
            Pattern pattern = wildcard(entry.toLowerCase(Locale.ROOT).startsWith("minecraft:") ? entry.substring(10) : entry);
            boolean found = false;
            for (Material m : Material.values()) {
                if (!m.name().startsWith("LEGACY_") && pattern.matcher(m.name()).matches()) {
                    next.materials.add(m);
                    found = true;
                }
            }
            if (!found) {
                plugin.getLogger().warning("config.yml, rules.forbidden-items: this server has no item \"" + raw + "\"");
            }
        }
        for (String raw : c.getStringList("rules.forbidden-names")) {
            String name = plain(Colors.parse(raw)).trim();
            if (!name.isEmpty()) {
                next.names.add(name);
            }
        }
        for (String raw : c.getStringList("rules.forbidden-worlds")) {
            next.worlds.add(wildcard(raw));
        }
        next.shulkers = c.getBoolean("rules.shulker-boxes", true);
        next.cooldownNanos = (long) (Math.max(0D, c.getDouble("rules.cooldown", 0D)) * 1_000_000_000L);
        lists = next;
    }

    // ---- items ---------------------------------------------------------------------------

    /** @return the message path of the refusal, or null when the item may be stored */
    public String denyItem(Player player, ItemStack item) {
        Lists l = lists;
        if (l.shulkers && l.materials.isEmpty() && l.custom.isEmpty() && l.names.isEmpty()) {
            return null;
        }
        return deny(l, item, DEPTH);
    }

    private static String deny(Lists l, ItemStack item, int depth) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        if (!l.shulkers && item.getType().name().endsWith("SHULKER_BOX")) {
            return "rules.shulker-box";
        }
        if (l.materials.contains(item.getType())) {
            return "rules.item";
        }
        if (!item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (!l.names.isEmpty()) {
            String name = ItemNames.custom(meta);
            for (String bad : l.names) {
                if (name.contains(bad)) {
                    return "rules.item";
                }
            }
        }
        if (!l.custom.isEmpty() && Hooks.isOneOf(item, meta, l.custom)) {
            return "rules.item";
        }
        if (depth > 0) {
            for (ItemStack inside : contents(meta)) {
                if (deny(l, inside, depth - 1) != null) {
                    return "rules.inside";
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Collection<ItemStack> contents(ItemMeta meta) {
        if (meta instanceof BlockStateMeta && ((BlockStateMeta) meta).hasBlockState()) {
            BlockState state = ((BlockStateMeta) meta).getBlockState();
            if (state instanceof InventoryHolder) {
                return Arrays.asList(((InventoryHolder) state).getInventory().getContents());
            }
        }
        if (bundleItems != null && bundleItems.getDeclaringClass().isInstance(meta)) {
            try {
                return (Collection<ItemStack>) bundleItems.invoke(meta);
            } catch (ReflectiveOperationException ignored) {
                // cannot be looked into: treated like an empty one
            }
        }
        return Collections.emptyList();
    }

    // ---- opening -------------------------------------------------------------------------------

    /** The world alone, for coming back to a storage that was open a moment ago (search). */
    public String denyWorld(Player player) {
        for (Pattern world : lists.worlds) {
            if (world.matcher(player.getWorld().getName()).matches()) {
                return "rules.world";
            }
        }
        return null;
    }

    /** @return the message path of the refusal, or null when the player may open the storage here and now */
    public String denyOpen(Player player) {
        String world = denyWorld(player);
        if (world != null) {
            return world;
        }
        long wait = lists.cooldownNanos;
        if (wait > 0) {
            long now = System.nanoTime();
            Long last = opened.get(player.getUniqueId());
            if (last != null && now - last < wait) {
                return "rules.cooldown";
            }
            if (opened.size() > 500) {
                opened.values().removeIf(at -> now - at >= wait);
            }
            opened.put(player.getUniqueId(), now);
        }
        return null;
    }

    /** Whole seconds until the cooldown ends, for the message. */
    public String secondsLeft(Player player) {
        Long last = opened.get(player.getUniqueId());
        long left = last == null ? 0L : lists.cooldownNanos - (System.nanoTime() - last);
        return String.valueOf(Math.max(1L, (left + 999_999_999L) / 1_000_000_000L));
    }
}
