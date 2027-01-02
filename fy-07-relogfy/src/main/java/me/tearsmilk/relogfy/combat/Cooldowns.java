package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.hook.Hooks;
import me.tearsmilk.relogfy.util.Compat;
import org.bukkit.Material;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Cooldowns of pearls, chorus, apples, totems and any other item, only while in combat. */
public final class Cooldowns implements Listener {

    private final RelogFyPlugin plugin;
    private final Map<UUID, Map<String, Long>> used = new ConcurrentHashMap<>();

    public Cooldowns(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    private Settings.Cooldown rule(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return null;
        }
        Settings s = plugin.settings();
        String custom = s.customCooldowns ? Hooks.customId(item) : null;
        if (custom != null) {
            for (Settings.Cooldown c : s.cooldowns) {
                if (custom.equalsIgnoreCase(c.custom)) {
                    return c;
                }
            }
        }
        return rule(item.getType());
    }

    private Settings.Cooldown rule(Material type) {
        for (Settings.Cooldown c : plugin.settings().cooldowns) {
            if (c.material == type) {
                return c;
            }
        }
        return null;
    }

    /** The totem that saves him; a rescue by another plugin, without an item, counts as a plain one. */
    private Settings.Cooldown totemRule(EntityResurrectEvent event) {
        ItemStack item = Compat.usedTotem((Player) event.getEntity(), event);
        return item == null ? rule(Material.TOTEM_OF_UNDYING) : rule(item);
    }

    private boolean applies(Player player) {
        return plugin.combat().get(player.getUniqueId()) != null && !player.hasPermission("relogfy.bypass.cooldowns");
    }

    /** @return true when the item may not be used now; the player is told why */
    private boolean refused(Player player, Settings.Cooldown rule) {
        if (rule == null || !applies(player)) {
            return false;
        }
        long left = left(player, rule);
        if (rule.seconds > 0 && left <= 0L) {
            return false;
        }
        if (plugin.throttle(player, "cooldown." + rule.id, 1000L)) {
            plugin.messages().send(player, rule.seconds < 0 ? "denied.item" : "denied.cooldown",
                    "time", String.valueOf((left + 999L) / 1000L));
            Compat.sound(player, plugin.settings().soundDenied);
        }
        return true;
    }

    private long left(Player player, Settings.Cooldown rule) {
        Map<String, Long> own = used.get(player.getUniqueId());
        Long until = own == null ? null : own.get(rule.id);
        return until == null ? 0L : until - Tag.now();
    }

    private void start(Player player, Settings.Cooldown rule) {
        if (rule == null || rule.seconds <= 0 || !applies(player)) {
            return;
        }
        used.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>()).put(rule.id, Tag.now() + rule.seconds * 1000L);
        if (rule.material != null) {
            // a tick later: the game sets its own short pearl cooldown after the throw
            plugin.sched().entityLater(player, () -> {
                long left = left(player, rule);
                if (left > 0L) {
                    player.setCooldown(rule.material, (int) (left / 50L));
                }
            }, 1L);
        }
    }

    /** Back in the same fight: the grey overlay is drawn again, a new connection starts without it. */
    public void show(Player player) {
        for (Settings.Cooldown c : plugin.settings().cooldowns) {
            long left = left(player, c);
            if (c.material != null && left > 0L) {
                player.setCooldown(c.material, (int) (left / 50L));
            }
        }
    }

    /** Called every second: those who left in combat may never come back. */
    public void tick() {
        long now = Tag.now();
        used.values().removeIf(own -> own.values().stream().allMatch(until -> until <= now));
    }

    /** The fight is over: the grey overlay must go too, the game blocks the item while it is there. */
    public void clear(Player player) {
        Map<String, Long> own = used.remove(player.getUniqueId());
        if (own == null) {
            return;
        }
        for (Settings.Cooldown c : plugin.settings().cooldowns) {
            if (c.material != null && own.containsKey(c.id)) {
                player.setCooldown(c.material, 0);
            }
        }
    }

    /** Things that count when they are eaten, thrown or triggered, not when the button is pressed. */
    private static boolean startsLater(Material type) {
        return type.isEdible() || type == Material.ENDER_PEARL || type == Material.TOTEM_OF_UNDYING || type == Material.POTION
                || type == Material.MILK_BUCKET;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        Settings.Cooldown rule = rule(event.getItem());
        if (rule == null || event.getItem().getType() == Material.TOTEM_OF_UNDYING) {
            return;
        }
        if (refused(event.getPlayer(), rule)) {
            event.setUseItemInHand(Event.Result.DENY);
            event.getPlayer().updateInventory();
        } else if (!startsLater(event.getItem().getType())) {
            start(event.getPlayer(), rule);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent event) {
        if (refused(event.getPlayer(), rule(event.getItem()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEaten(PlayerItemConsumeEvent event) {
        start(event.getPlayer(), rule(event.getItem()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onThrow(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof EnderPearl && event.getEntity().getShooter() instanceof Player
                && refused((Player) event.getEntity().getShooter(), rule(((EnderPearl) event.getEntity()).getItem()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onThrown(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof EnderPearl && event.getEntity().getShooter() instanceof Player) {
            start((Player) event.getEntity().getShooter(), rule(((EnderPearl) event.getEntity()).getItem()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player && refused((Player) event.getEntity(), totemRule(event))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotemUsed(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player) {
            start((Player) event.getEntity(), totemRule(event));
        }
    }
}
