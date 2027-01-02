package me.tearsmilk.bossfy.listener;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.arena.Cuboid;
import me.tearsmilk.bossfy.util.Colors;
import me.tearsmilk.bossfy.util.Compat;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The selection axe. */
public final class WandListener implements Listener {

    public static final class Selection {
        public String world;
        public int[] a;
        public int[] b;

        public Cuboid box() {
            return a == null || b == null ? null : new Cuboid(a[0], a[1], a[2], b[0], b[1], b[2]);
        }
    }

    private final BossFyPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();

    public WandListener(BossFyPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "wand");
    }

    public ItemStack wand() {
        Material material = Material.matchMaterial(plugin.getConfig().getString("wand"));
        ItemStack item = new ItemStack(material == null || !material.isItem() ? Material.GOLDEN_AXE : material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(plugin.messages().get("wand.name"));
        List<String> lore = new ArrayList<>();
        for (String line : plugin.messages().rawList("wand.lore")) {
            lore.add(Colors.parse(line));
        }
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean is(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** One corner without the wand. */
    public Selection corner(Player player, boolean first, Block block) {
        Selection s = selections.computeIfAbsent(player.getUniqueId(), k -> new Selection());
        if (!block.getWorld().getName().equals(s.world)) {
            s.world = block.getWorld().getName();
            s.a = null;
            s.b = null;
        }
        int[] point = {block.getX(), block.getY(), block.getZ()};
        if (first) {
            s.a = point;
        } else {
            s.b = point;
        }
        Cuboid box = s.box();
        plugin.messages().send(player, first ? "wand.first" : "wand.second", "x", String.valueOf(point[0]), "y", String.valueOf(point[1]),
                "z", String.valueOf(point[2]), "volume", box == null ? "?" : String.valueOf(box.volume()));
        if (box != null) {
            for (int i = 0; i < 6; i++) {
                plugin.sched().entityLater(player, () -> outline(player, box, s.world), 1 + i * 10L);
            }
        }
        return s;
    }

    public Selection selection(Player player) {
        return selections.get(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        Block block = event.getClickedBlock();
        if (block == null || item == null || !item.hasItemMeta() || event.getHand() != EquipmentSlot.HAND
                || !item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE)) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("bossfy.admin")) {
            return;
        }
        corner(player, event.getAction() == Action.LEFT_CLICK_BLOCK, block);
    }

    /** Edges of the box, shown only to this player. */
    public static void outline(Player player, Cuboid b, String world) {
        if (!player.getWorld().getName().equals(world)) {
            return;
        }
        Particle flame = Compat.particle("flame");
        double[][] c = {{b.minX, b.maxX + 1}, {b.minY, b.maxY + 1}, {b.minZ, b.maxZ + 1}};
        for (int axis = 0; axis < 3; axis++) {
            double from = c[axis][0];
            double to = c[axis][1];
            double step = Math.max(0.5, (to - from) / 40);
            for (int i = 0; i < 4; i++) {
                for (double v = from; v <= to; v += step) {
                    double[] p = new double[3];
                    p[axis] = v;
                    p[(axis + 1) % 3] = c[(axis + 1) % 3][i & 1];
                    p[(axis + 2) % 3] = c[(axis + 2) % 3][i >> 1];
                    player.spawnParticle(flame, new Location(player.getWorld(), p[0], p[1], p[2]), 1, 0, 0, 0, 0);
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        selections.remove(event.getPlayer().getUniqueId());
    }
}
