package me.tearsmilk.startyfy.select;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.axe.ServerBlocks;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The two corners a player marks with the wand; used by the axe and by claims. The wand is an item with our mark,
 * so ordinary axes stay ordinary axes.
 */
public final class Selections implements Listener {

    /** Two corners in one world. Never changes. */
    public static final class Marks {
        public final World world;
        public final int[] one;
        public final int[] two;

        Marks(World world, int[] one, int[] two) {
            this.world = world;
            this.one = one;
            this.two = two;
        }

        /** The box, or null when a corner is missing. */
        public Box box() {
            return one == null || two == null ? null : new Box(one[0], one[1], one[2], two[0], two[1], two[2]);
        }
    }

    private static Selections shared;

    private final StartyFyPlugin plugin;
    private final NamespacedKey key;
    private final Set<Object> users = new HashSet<>();
    private final Map<UUID, Marks> marks = new ConcurrentHashMap<>();
    private Runnable timer;
    private final Particle dust = Compat.particle("dust");

    private Selections(StartyFyPlugin plugin) {
        this.plugin = plugin;
        this.key = Brand.key("wand");
    }

    /** Global thread. A module calls it in enable() and {@link #drop} in disable(). */
    public static Selections hold(StartyFyPlugin plugin, Object user) {
        if (shared == null || shared.plugin != plugin) {
            shared = new Selections(plugin);
        }
        if (shared.users.add(user) && shared.users.size() == 1) {
            Bukkit.getPluginManager().registerEvents(shared, plugin);
            shared.timer = plugin.sched().globalTimer(shared::draw, 10L);
        }
        return shared;
    }

    public void drop(Object user) {
        if (users.remove(user) && users.isEmpty()) {
            HandlerList.unregisterAll(this);
            timer.run();
            marks.clear();
        }
    }

    /** @param look an item line of the settings */
    public ItemStack wand(Player p, String look) {
        ItemStack item = Icons.look(look, Material.WOODEN_AXE);
        plugin.icons().text(item, p, "select", "wand");
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isWand(ItemStack item) {
        return item != null && item.getType() != Material.AIR && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** What the player has marked in this world, or null. */
    public Marks of(Player p, World world) {
        Marks m = marks.get(p.getUniqueId());
        return m != null && m.world.equals(world) ? m : null;
    }

    public Box box(Player p) {
        Marks m = of(p, p.getWorld());
        return m == null ? null : m.box();
    }

    public void clear(Player p) {
        marks.remove(p.getUniqueId());
    }

    public void set(Player p, World world, Box box) {
        marks.put(p.getUniqueId(), new Marks(world, new int[] {box.x1, box.y1, box.z1}, new int[] {box.x2, box.y2, box.z2}));
    }

    /** Sets a corner and tells the player about it. @param first the first or the second one */
    public void mark(Player p, World world, int x, int y, int z, boolean first) {
        Marks old = of(p, world);
        int[] at = {x, Math.max(ServerBlocks.minY(world), Math.min(world.getMaxHeight() - 1, y)), z};
        Marks now = new Marks(world, first ? at : old == null ? null : old.one, first ? old == null ? null : old.two : at);
        marks.put(p.getUniqueId(), now);
        Box box = now.box();
        String[] values = {"x", String.valueOf(at[0]), "y", String.valueOf(at[1]), "z", String.valueOf(at[2]),
                "size", box == null ? "" : plugin.messages().get("select.size", size(box))};
        plugin.messages().send(p, first ? "select.one" : "select.two", values);
        draw(p);
    }

    public String[] size(Box box) {
        return new String[] {"width", String.valueOf(box.width()), "height", String.valueOf(box.height()), "length", String.valueOf(box.length()),
                "count", plugin.messages().number(box.volume())};
    }

    // ---------------------------------------------------------------- the wand

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        Action a = event.getAction();
        if (event.getHand() != EquipmentSlot.HAND || a != Action.LEFT_CLICK_BLOCK && a != Action.RIGHT_CLICK_BLOCK || !isWand(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        Block b = event.getClickedBlock();
        if (plugin.logins().passed(p) && b != null) {
            Marks m = of(p, b.getWorld());
            int[] old = m == null ? null : a == Action.LEFT_CLICK_BLOCK ? m.one : m.two;
            if (old == null || old[0] != b.getX() || old[1] != b.getY() || old[2] != b.getZ()) { // holding the button repeats the click
                mark(p, b.getWorld(), b.getX(), b.getY(), b.getZ(), a == Action.LEFT_CLICK_BLOCK);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBreak(BlockBreakEvent event) {
        if (isWand(event.getPlayer().getInventory().getItemInMainHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        marks.remove(event.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- the outline

    private void draw() {
        for (UUID id : marks.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.sched().entity(p, () -> {
                    if (isWand(p.getInventory().getItemInMainHand())) {
                        draw(p);
                    }
                });
            }
        }
    }

    private void draw(Player p) {
        Marks m = of(p, p.getWorld());
        if (m == null) {
            return;
        }
        int[] a = m.one != null ? m.one : m.two;
        int[] b = m.two != null ? m.two : m.one;
        outline(p, new Box(a[0], a[1], a[2], b[0], b[1], b[2]), m.box() == null ? org.bukkit.Color.ORANGE : org.bukkit.Color.AQUA);
    }

    /** Edges of a box in sparks only this player sees, those near him. On his thread. */
    public void outline(Player p, Box box, org.bukkit.Color color) {
        Location eye = p.getEyeLocation();
        double[] lo = {box.x1, box.y1, box.z1};
        double[] hi = {box.x2 + 1, box.y2 + 1, box.z2 + 1};
        double[] me = {eye.getX(), eye.getY(), eye.getZ()};
        Particle.DustOptions look = new Particle.DustOptions(color, 1.2f);
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3;
            int v = (axis + 2) % 3;
            for (int corner = 0; corner < 4; corner++) {
                double[] at = new double[3];
                at[u] = (corner & 1) == 0 ? lo[u] : hi[u];
                at[v] = (corner & 2) == 0 ? lo[v] : hi[v];
                if (Math.abs(at[u] - me[u]) > 40 || Math.abs(at[v] - me[v]) > 40) {
                    continue;
                }
                double from = Math.max(lo[axis], me[axis] - 32);
                double to = Math.min(hi[axis], me[axis] + 32);
                double step = Math.max(.5, (to - from) / 40);
                for (double t = from; t <= to + 1e-6; t += step) {
                    at[axis] = t;
                    p.spawnParticle(dust, at[0], at[1], at[2], 1, 0, 0, 0, 0, look);
                }
            }
        }
    }
}
