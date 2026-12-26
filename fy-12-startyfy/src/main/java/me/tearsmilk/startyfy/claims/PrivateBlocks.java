package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.axe.ServerBlocks;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Blocks that protect the land around them when they are placed. */
final class PrivateBlocks implements Listener {

    static final class Kind {
        final String id;
        final Material block;
        final String look;
        /** Blocks to every side; height 0 = the whole height of the world. */
        final int radius;
        final int height;
        /** 0 = not for sale */
        final double price;

        Kind(String id, Material block, String look, int radius, int height, double price) {
            this.id = id;
            this.block = block;
            this.look = look;
            this.radius = radius;
            this.height = height;
            this.price = price;
        }

        String[] values(StartyFyPlugin plugin) {
            String w = String.valueOf(radius * 2 + 1);
            return new String[] {"width", w, "height", height == 0 ? plugin.messages().raw("claims.whole-height", "") : String.valueOf(height * 2 + 1),
                    "price", plugin.messages().number(price), "kind", id};
        }
    }

    private final StartyFyPlugin plugin;
    private final ClaimsModule claims;
    private final NamespacedKey key;
    private volatile Map<String, Kind> kinds = Collections.emptyMap();
    private volatile boolean plain;

    PrivateBlocks(StartyFyPlugin plugin, ClaimsModule claims) {
        this.plugin = plugin;
        this.claims = claims;
        this.key = Brand.key("private-block");
    }

    void reload(ConfigurationSection s, Problems problems) {
        Map<String, Kind> out = new LinkedHashMap<>();
        ConfigurationSection list = s == null ? null : s.getConfigurationSection("list");
        for (String id : list == null ? Collections.<String>emptySet() : list.getKeys(false)) {
            ConfigurationSection k = list.getConfigurationSection(id);
            String look = k == null ? null : k.getString("item");
            ItemStack item = look == null ? null : me.tearsmilk.startyfy.util.Items.parse(look);
            if (item == null || !item.getType().isBlock()) {
                problems.add("modules/claims.yml", "private-blocks.list." + id + ": no such block " + look);
                continue;
            }
            out.put(id.toLowerCase(Locale.ROOT), new Kind(id.toLowerCase(Locale.ROOT), item.getType(), look, Math.max(0, k.getInt("radius")), Math.max(0, k.getInt("height")), Math.max(0, k.getDouble("price"))));
        }
        kinds = out;
        plain = s != null && s.getBoolean("plain-blocks-too");
    }

    Collection<Kind> kinds() {
        return kinds.values();
    }

    Kind kind(String id) {
        return kinds.get(id.toLowerCase(Locale.ROOT));
    }

    ItemStack item(Kind k, Player p) {
        ItemStack i = plugin.icons().text(Icons.look(k.look, k.block), p, "claims", "private-block", k.values(plugin));
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, k.id);
        i.setItemMeta(m);
        return i;
    }

    /** Whether a claim hangs on this block. */
    boolean is(Block b) {
        return of(b) != null;
    }

    Claim of(Block b) {
        for (Claim c : claims.index().allAt(b.getWorld().getName(), b.getX(), b.getY(), b.getZ())) {
            if (c.block != null && c.block[0] == b.getX() && c.block[1] == b.getY() && c.block[2] == b.getZ()) {
                return c;
            }
        }
        return null;
    }

    private Kind placed(ItemStack hand) {
        if (hand.hasItemMeta()) {
            String id = hand.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (id != null) {
                return kinds.get(id);
            }
        }
        for (Kind k : plain ? kinds.values() : Collections.<Kind>emptyList()) {
            if (k.block == hand.getType()) {
                return k;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Kind k = placed(event.getItemInHand());
        Player p = event.getPlayer();
        if (k == null || !p.hasPermission("startyfy.claims.create")) {
            return;
        }
        Block b = event.getBlockPlaced();
        int low = k.height == 0 ? ServerBlocks.minY(b.getWorld()) : Math.max(ServerBlocks.minY(b.getWorld()), b.getY() - k.height);
        int high = k.height == 0 ? b.getWorld().getMaxHeight() - 1 : Math.min(b.getWorld().getMaxHeight() - 1, b.getY() + k.height);
        Box box = new Box(b.getX() - k.radius, low, b.getZ() - k.radius, b.getX() + k.radius, high, b.getZ() + k.radius);
        String name = p.getName().replaceAll("[^\\p{L}\\p{N}_-]", "");
        int n = 1;
        while (claims.index().byName(name + "-" + n) != null) {
            n++;
        }
        if (claims.make(p, name + "-" + n, b.getWorld(), box, new int[] {b.getX(), b.getY(), b.getZ()}, k.id) == null) {
            event.setCancelled(true);
        }
    }

    /** The claim goes with its block; only an owner or an admin may take it. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Claim c = of(event.getBlock());
        if (c == null) {
            return;
        }
        Player p = event.getPlayer();
        if (!c.owns(p.getUniqueId()) && !p.hasPermission(ClaimsModule.ADMIN)) {
            event.setCancelled(true);
            claims.refusals.later(event, () -> plugin.messages().send(p, "claims.block-owner"));
            return;
        }
        Kind k = c.kind == null ? null : kinds.get(c.kind);
        claims.drop(p, c);
        event.setDropItems(false);
        if (p.getGameMode() != GameMode.CREATIVE) {
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(), k == null || plain && k.price == 0 ? new ItemStack(event.getBlock().getType()) : item(k, p));
        }
    }
}
