package me.tearsmilk.clanfy.play;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Shown;
import me.tearsmilk.clanfy.util.Colors;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import java.io.IOException;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who wants to sees the armour of his clan as leather in the colour of the clan, a full one also on somebody who wears
 * nothing. Only his game is told so, no item is ever
 * touched. The server tells the truth whenever somebody comes near or changes his armour, so at the end of that tick it is
 * told again as it should look.
 */
public final class Armor implements Listener {

    private record Look(UUID viewer, UUID wearer) {}

    private static final Map<EquipmentSlot, String> PARTS = new EnumMap<>(Map.of(EquipmentSlot.HEAD, "HELMET", EquipmentSlot.CHEST, "CHESTPLATE", EquipmentSlot.LEGS, "LEGGINGS",
            EquipmentSlot.FEET, "BOOTS"));

    private final ClanFyPlugin plugin;
    private final Set<Look> due = new LinkedHashSet<>();

    public Armor(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    public Shown mode(UUID who) {
        Shown chosen = plugin.book().glow(who);
        return chosen != null ? chosen : plugin.getConfig().getBoolean("armor.shown-at-first", true) ? Shown.ALWAYS : Shown.OFF;
    }

    public void mode(Player p, Shown mode) throws IOException {
        plugin.book().glow(p.getUniqueId(), mode);
        Clan c = plugin.book().of(p.getUniqueId());
        if (c != null) {
            refresh(c.everybody());
        }
    }

    /** Whether he sees the colour of this clan now. */
    private boolean sees(UUID who, Clan c) {
        Shown mode = mode(who);
        return mode == Shown.ALWAYS || mode == Shown.LEADER && Bukkit.getPlayer(c.leader()) != null;
    }

    /** Something about these is different: everybody of them is shown again to all others of them. */
    public void refresh(Collection<UUID> who) {
        for (UUID viewer : who) {
            for (UUID wearer : who) {
                if (!viewer.equals(wearer)) {
                    due.add(new Look(viewer, wearer));
                }
            }
        }
    }

    /** Everybody sees the truth again. */
    public void close() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Clan c = plugin.book().of(viewer.getUniqueId());
            for (UUID id : c == null ? Set.<UUID>of() : Set.copyOf(c.everybody())) {
                Player wearer = Bukkit.getPlayer(id);
                if (wearer != null && wearer.getTrackedBy().contains(viewer)) {
                    show(viewer, wearer, null);
                }
            }
        }
    }

    /** The colour this one shall see the armour of that one in; null = as it is. */
    private Color color(UUID viewer, UUID wearer) {
        Clan c = viewer.equals(wearer) ? null : plugin.book().of(viewer);
        if (c == null || !c.has(wearer) || !sees(viewer, c)) {
            return null;
        }
        int[] rgb = Colors.rgb(plugin.colors().get(plugin.color(c)));
        return Color.fromRGB(rgb[0], rgb[1], rgb[2]);
    }

    private static void show(Player viewer, Player wearer, Color color) {
        Map<EquipmentSlot, ItemStack> all = new EnumMap<>(EquipmentSlot.class);
        PARTS.forEach((slot, part) -> {
            ItemStack real = wearer.getInventory().getItem(slot);
            if (real.isEmpty() || real.getType().name().endsWith("_" + part)) { // wings, a pumpkin or a head stay what they are
                all.put(slot, color == null ? real : leather(part, color));
            }
        });
        if (!all.isEmpty()) {
            viewer.sendEquipmentChange(wearer, all);
        }
    }

    /** @param part HELMET, CHESTPLATE, LEGGINGS or BOOTS */
    public static ItemStack leather(String part, Color color) {
        ItemStack item = new ItemStack(Material.valueOf("LEATHER_" + part));
        item.editMeta(LeatherArmorMeta.class, m -> m.setColor(color));
        return item;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent e) {
        if (e.getEntity() instanceof Player wearer && color(e.getPlayer().getUniqueId(), wearer.getUniqueId()) != null) {
            due.add(new Look(e.getPlayer().getUniqueId(), wearer.getUniqueId()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChange(EntityEquipmentChangedEvent e) {
        Clan c = e.getEntity() instanceof Player wearer ? plugin.book().of(wearer.getUniqueId()) : null;
        if (c != null) {
            for (UUID viewer : c.everybody()) {
                if (color(viewer, e.getEntity().getUniqueId()) != null) {
                    due.add(new Look(viewer, e.getEntity().getUniqueId()));
                }
            }
        }
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent e) {
        if (due.isEmpty()) {
            return;
        }
        Set<Look> now = new LinkedHashSet<>(due);
        due.clear();
        for (Look l : now) {
            Player viewer = Bukkit.getPlayer(l.viewer);
            Player wearer = Bukkit.getPlayer(l.wearer);
            if (viewer != null && wearer != null && wearer.getTrackedBy().contains(viewer)) {
                show(viewer, wearer, color(l.viewer, l.wearer));
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        leader(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        leader(e.getPlayer());
    }

    /** With him the colour comes and goes for those who want it so. */
    private void leader(Player p) {
        Clan c = plugin.book().of(p.getUniqueId());
        if (c != null && c.leader().equals(p.getUniqueId())) {
            plugin.sched().globalLater(() -> refresh(c.everybody()), 1L); // while he goes he still counts as here
        }
    }
}
