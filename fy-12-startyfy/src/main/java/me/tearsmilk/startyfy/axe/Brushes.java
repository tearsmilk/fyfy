package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Right click with a tool that has a brush. */
final class Brushes implements Listener {

    private final AxeModule axe;
    private final StartyFyPlugin plugin;
    private final Paint paint;
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();

    Brushes(AxeModule axe, StartyFyPlugin plugin) {
        this.axe = axe;
        this.plugin = plugin;
        this.paint = new Paint(axe);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        Action a = event.getAction();
        Player p = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Material hand = p.getInventory().getItemInMainHand().getType();
        Brush b = hand == Material.AIR ? null : axe.session(p).brushes.get(hand);
        if (b == null || axe.selections().isWand(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        Long before = last.put(p.getUniqueId(), now);
        if (before != null && now - before < 80 || !p.hasPermission("startyfy.axe.brush") || !plugin.logins().passed(p)) {
            return;
        }
        Location at = AxeModule.target(plugin, p, axe.range);
        if (at == null) {
            plugin.messages().send(p, "axe.no-target");
            return;
        }
        draw(p, b, at);
    }

    private void draw(Player p, Brush b, Location at) {
        World w = p.getWorld();
        int x = at.getBlockX();
        int y = at.getBlockY();
        int z = at.getBlockZ();
        int r = Math.min(b.size, axe.brushSize);
        Session s = axe.session(p);
        Mask mask = b.mask.and(s.mask);
        String name = "//brush " + b.kind.name().toLowerCase(java.util.Locale.ROOT);
        switch (b.kind) {
            case SPHERE:
                shape(p, name, w, Shape.ellipsoid(x, y, z, r, r, r, b.hollow), mask, b.pattern);
                break;
            case CYLINDER:
                shape(p, name, w, Shape.cylinder(x, y, z, r, r, b.height, b.hollow), mask, b.pattern);
                break;
            case SMOOTH: {
                Box box = new Box(x - r, y - r * 2, z - r, x + r, y + r * 2, z + r);
                int[][] now = new int[box.width()][box.length()];
                axe.act(p, name, (e, end) -> {
                    e.quiet = true;
                    e.run(paint.heights(box, now), () -> e.run(paint.level(box, now, Terrain.smooth(now, b.height), mask), end));
                });
                break;
            }
            default: {
                Clip c = s.clip;
                if (c == null) {
                    plugin.messages().send(p, "axe.empty-clip");
                    return;
                }
                boolean contents = p.hasPermission("startyfy.axe.contents");
                axe.act(p, name, (e, end) -> {
                    e.quiet = true;
                    e.run(paint.paste(w, c.boxAt(x, y + 1, z), c, mask, false, contents), end);
                });
            }
        }
    }

    private void shape(Player p, String name, World w, Shape shape, Mask mask, Pattern pattern) {
        axe.act(p, name, (e, end) -> {
            e.quiet = true;
            e.run(paint.fill(w, shape, mask, pattern), end);
        });
    }
}
