package me.tearsmilk.totemsfy.listener;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.totem.Statuses;
import me.tearsmilk.totemsfy.totem.Totem;
import me.tearsmilk.totemsfy.totem.TotemService;
import me.tearsmilk.totemsfy.util.Compat;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Turns lethal damage into a rescue. */
public final class RescueListener implements Listener {

    private final TotemsFyPlugin plugin;
    private final Map<UUID, Long> leavingVoid = new ConcurrentHashMap<>();

    public RescueListener(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * The server fires this for every lethal hit: not cancelled when a vanilla
     * totem item is in a hand, cancelled when there is none. After the event it
     * takes one item from the stack it found (main hand first). Replacing the stack
     * in the slot therefore protects it from being taken.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        PlayerInventory inv = player.getInventory();
        ItemStack main = inv.getItemInMainHand();
        ItemStack off = inv.getItemInOffHand();
        Totem mainTotem = plugin.items().read(main);
        Totem offTotem = plugin.items().read(off);
        if (mainTotem == null && offTotem == null) {
            return;
        }
        boolean mainVanilla = main.getType() == Material.TOTEM_OF_UNDYING;
        boolean offVanilla = off.getType() == Material.TOTEM_OF_UNDYING;
        if ((mainVanilla || offVanilla) && event.isCancelled()) {
            return; // another plugin forbade totems here
        }

        TotemService service = plugin.service();
        boolean useMain = mainTotem != null && service.handAllowed(true) && service.usable(player, mainTotem);
        boolean useOff = !useMain && offTotem != null && service.handAllowed(false) && service.usable(player, offTotem);
        if (useMain || useOff) {
            Totem totem = useMain ? mainTotem : offTotem;
            if (useOff && mainVanilla) {
                inv.setItemInMainHand(main.clone()); // not this one's turn
            }
            int left = service.spend(player, totem, useMain);
            event.setCancelled(false);
            service.activateLater(player, totem, lastAttacker(player), left);
            return;
        }

        // Ours cannot be used now. An ordinary totem in the other hand still works as usual.
        boolean plainMain = mainTotem == null && mainVanilla;
        boolean plainOff = offTotem == null && offVanilla;
        if (plainMain) {
            return;
        }
        if (plainOff) {
            if (mainVanilla) {
                inv.setItemInMainHand(main.clone());
                ItemStack less = off.clone();
                less.setAmount(off.getAmount() - 1);
                inv.setItemInOffHand(less);
            }
            return;
        }
        Totem blocked = mainTotem != null ? mainTotem : offTotem;
        long wait = service.cooldownLeft(player, blocked);
        if (wait > 0) {
            plugin.messages().send(player, "use.cooldown", "totem", plugin.items().displayName(blocked), "time", String.valueOf(wait));
        }
        event.setCancelled(true);
    }

    private static LivingEntity lastAttacker(Player player) {
        EntityDamageEvent last = player.getLastDamageCause();
        return last instanceof EntityDamageByEntityEvent
                ? Statuses.attacker(((EntityDamageByEntityEvent) last).getDamager()) : null;
    }

    /** The void ignores totems in vanilla; totems with "void-save: true" bring the player back. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVoid(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.VOID || !(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        Long until = leavingVoid.get(player.getUniqueId());
        if (until != null && until > System.currentTimeMillis()) {
            event.setCancelled(true); // already saved, the teleport is still on its way
            return;
        }
        if (player.getHealth() + player.getAbsorptionAmount() - event.getFinalDamage() > 0) {
            return;
        }
        for (boolean main : new boolean[] {true, false}) {
            ItemStack stack = main ? player.getInventory().getItemInMainHand() : player.getInventory().getItemInOffHand();
            Totem totem = plugin.items().read(stack);
            if (totem == null || !totem.voidSave || !plugin.service().handAllowed(main) || !plugin.service().usable(player, totem)) {
                continue;
            }
            Location back = plugin.tracker().before(player, 1);
            if (back == null) {
                back = player.getWorld().getSpawnLocation().add(0.5, 0, 0.5);
            }
            event.setCancelled(true);
            leavingVoid.put(player.getUniqueId(), System.currentTimeMillis() + 2000L);
            player.playEffect(EntityEffect.TOTEM_RESURRECT); // while the item is still in the hand
            int left = plugin.service().spend(player, totem, main);
            player.setHealth(Math.min(Compat.maxHealth(player), 6D));
            player.setFallDistance(0f);
            player.setVelocity(player.getVelocity().zero());
            Compat.teleport(player, back);
            plugin.service().activateLater(player, totem, null, left);
            return;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        leavingVoid.remove(event.getPlayer().getUniqueId());
        plugin.service().forget(event.getPlayer().getUniqueId());
    }
}
