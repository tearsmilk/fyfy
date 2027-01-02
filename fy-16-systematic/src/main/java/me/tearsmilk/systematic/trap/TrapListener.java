package me.tearsmilk.systematic.trap;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import me.tearsmilk.systematic.util.Messages;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Crafter;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Using a trap, the cooldown, guarding the blocks of standing traps, no way out of one, and a trap is never an iron ingot. */
public final class TrapListener implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder().character('\u00a7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private final Plugin plugin;
    private final TrapMechanic traps;
    /** When each player may use the next one, milliseconds of the clock. */
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    /** The tick of the last use: one click fires for both hands. */
    private final Map<UUID, Integer> lastTick = new HashMap<>();
    /** The last "no way out" message, so that chorus tries do not flood the bar. */
    private final Map<UUID, Long> lastNo = new HashMap<>();

    public TrapListener(Plugin plugin, TrapMechanic traps) {
        this.plugin = plugin;
        this.traps = traps;
    }

    private Messages texts() {
        return traps.messages();
    }

    private void chat(Player p, String path, String... values) {
        texts().send(p, path, values);
    }

    private void bar(Player p, String path, String... values) {
        String raw = texts().raw(path, "");
        if (!raw.isEmpty()) {
            p.sendActionBar(LEGACY.deserialize(Messages.format(p, raw, values)));
        }
    }

    // ---------------------------------------------------------------- use

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = e.getItem();
        if (!TrapItem.is(hand)) {
            return;
        }
        Block clicked = e.getClickedBlock();
        if (clicked != null && !e.getPlayer().isSneaking() && opens(clicked.getType())) {
            return; // a chest, a table, a door: it opens as always; sneaking uses the trap there too
        }
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setCancelled(true);
        Player p = e.getPlayer();
        int tick = plugin.getServer().getCurrentTick();
        Integer last = lastTick.get(p.getUniqueId());
        if (last != null && last == tick) {
            return;
        }
        lastTick.put(p.getUniqueId(), tick);
        if (!p.hasPermission("systematic.trap")) {
            chat(p, "use.permission");
            return;
        }
        long now = System.currentTimeMillis();
        long until = cooldowns.getOrDefault(p.getUniqueId(), 0L);
        if (now < until) {
            bar(p, "bar.cooldown", "seconds", String.valueOf(seconds(until - now)));
            return;
        }
        TrapMechanic.Refusal no = traps.tryPlace(p);
        if (no != null) {
            if (no != TrapMechanic.Refusal.EVENT) {
                chat(p, "use." + no.name().toLowerCase(Locale.ROOT));
            }
            return;
        }
        EquipmentSlot slot = e.getHand() == null ? EquipmentSlot.HAND : e.getHand();
        if (p.getGameMode() != GameMode.CREATIVE) {
            ItemStack now2 = p.getInventory().getItem(slot);
            if (TrapItem.is(now2)) {
                now2.setAmount(now2.getAmount() - 1);
                p.getInventory().setItem(slot, now2.getAmount() <= 0 ? null : now2);
            }
        }
        int cd = traps.settings().cooldown();
        if (cd > 0) {
            cooldowns.put(p.getUniqueId(), now + cd * 1000L);
            p.setCooldown(TrapItem.GROUP, cd * 20);
        }
        bar(p, "bar.placed", "seconds", String.valueOf(traps.settings().duration()));
    }

    /** Blocks a right click opens or works; stairs, fences and walls do nothing of the kind. */
    private static boolean opens(Material m) {
        return m.isInteractable() && !org.bukkit.Tag.STAIRS.isTagged(m) && !org.bukkit.Tag.FENCES.isTagged(m) && !org.bukkit.Tag.WALLS.isTagged(m);
    }

    private static long seconds(long millis) {
        return Math.max(1, (millis + 999) / 1000);
    }

    /** Every second: the cooldown over the hot bar while a trap is in the hand. */
    public void second() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Long>> it = cooldowns.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Long> c = it.next();
            Player p = plugin.getServer().getPlayer(c.getKey());
            if (p == null) {
                if (now >= c.getValue()) {
                    it.remove();
                }
                continue;
            }
            boolean holds = TrapItem.is(p.getInventory().getItemInMainHand()) || TrapItem.is(p.getInventory().getItemInOffHand());
            if (now >= c.getValue()) {
                it.remove();
                if (holds) {
                    bar(p, "bar.ready");
                }
            } else if (holds) {
                bar(p, "bar.cooldown", "seconds", String.valueOf(seconds(c.getValue() - now)));
            }
        }
    }

    /** The cooldown picture in the hot bar is gone after a relog: it comes again. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        refresh(p);
        Long until = cooldowns.get(p.getUniqueId());
        long left = until == null ? 0 : until - System.currentTimeMillis();
        if (left > 0) {
            p.setCooldown(TrapItem.GROUP, (int) (left / 50));
        }
        if (traps.settings().recipe()) {
            p.discoverRecipe(TrapRecipe.KEY);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastTick.remove(e.getPlayer().getUniqueId());
        lastNo.remove(e.getPlayer().getUniqueId());
    }

    /** Traps in his inventory look as the files say now. */
    public void refresh(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) {
            if (TrapItem.is(all[i])) {
                ItemStack before = all[i].clone();
                ItemStack now = traps.item().render(all[i]);
                if (!before.equals(now)) {
                    inv.setItem(i, now);
                }
            }
        }
    }

    @EventHandler
    public void onWorld(WorldLoadEvent e) {
        traps.worldLoaded(e.getWorld());
    }

    // ---------------------------------------------------------------- the blocks of a standing trap

    private boolean locked(Block b) {
        return traps.lockedBy(b) != null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(this::locked);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(this::locked);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPiston(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(this::locked)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPiston(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(this::locked)) {
            e.setCancelled(true);
        }
    }

    /** Endermen, withers, ravagers, falling blocks, a mace. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChange(EntityChangeBlockEvent e) {
        if (locked(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlow(BlockFromToEvent e) {
        if (locked(e.getToBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBurn(BlockBurnEvent e) {
        if (locked(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFade(BlockFadeEvent e) {
        if (locked(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDecay(LeavesDecayEvent e) {
        if (locked(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGrow(StructureGrowEvent e) {
        e.getBlocks().removeIf(s -> locked(s.getBlock()));
    }

    // ---------------------------------------------------------------- no way out

    private void no(Player p, String path) {
        long now = System.currentTimeMillis();
        Long last = lastNo.get(p.getUniqueId());
        if (last == null || now - last > 1000) {
            lastNo.put(p.getUniqueId(), now);
            bar(p, path);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPearl(PlayerLaunchProjectileEvent e) {
        if (e.getProjectile() instanceof EnderPearl && traps.settings().blockPearls() && traps.inside(e.getPlayer().getLocation()) != null) {
            e.setShouldConsume(false);
            e.setCancelled(true);
            no(e.getPlayer(), "bar.pearl");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChorus(PlayerItemConsumeEvent e) {
        if (e.getItem().getType() == Material.CHORUS_FRUIT && traps.settings().blockChorus() && traps.inside(e.getPlayer().getLocation()) != null) {
            e.setCancelled(true);
            no(e.getPlayer(), "bar.chorus");
        }
    }

    /** A pearl thrown before the trap stood, or a chorus fruit of another plugin: out of the box it does not go. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onTeleport(PlayerTeleportEvent e) {
        boolean pearl = e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL;
        @SuppressWarnings("deprecation")
        boolean chorus = e.getCause() == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT || e.getCause() == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT;
        if (!(pearl && traps.settings().blockPearls() || chorus && traps.settings().blockChorus())) {
            return;
        }
        Trap in = traps.inside(e.getFrom());
        if (in != null && (e.getTo() == null || !e.getTo().getWorld().getName().equals(in.world())
                || !in.box().inside(e.getTo().getX(), e.getTo().getY(), e.getTo().getZ()))) {
            e.setCancelled(true);
            no(e.getPlayer(), pearl ? "bar.pearl" : "bar.chorus");
        }
    }

    // ---------------------------------------------------------------- a trap is no iron ingot

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix()) {
            if (TrapItem.is(i)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Crafter c) {
            for (ItemStack i : c.getInventory().getContents()) {
                if (TrapItem.is(i)) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent e) {
        if (TrapItem.is(e.getInventory().getItem(0)) || TrapItem.is(e.getInventory().getItem(1))) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(PrepareSmithingEvent e) {
        for (ItemStack i : e.getInventory().getContents()) {
            if (TrapItem.is(i)) {
                e.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBeacon(PlayerChangeBeaconEffectEvent e) {
        for (ItemStack i : e.getPlayer().getOpenInventory().getTopInventory().getContents()) {
            if (TrapItem.is(i)) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTrade(PlayerPurchaseEvent e) {
        if (e.getPlayer().getOpenInventory().getTopInventory() instanceof MerchantInventory m && (TrapItem.is(m.getItem(0)) || TrapItem.is(m.getItem(1)))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmelt(FurnaceSmeltEvent e) {
        if (TrapItem.is(e.getSource())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFuel(FurnaceBurnEvent e) {
        if (TrapItem.is(e.getFuel())) {
            e.setCancelled(true);
        }
    }

    /** No feeding an iron golem with it, no giving it to an allay or a piglin. */
    @EventHandler(priority = EventPriority.LOW)
    public void onEntity(PlayerInteractEntityEvent e) {
        if (TrapItem.is(e.getPlayer().getInventory().getItem(e.getHand()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player) && TrapItem.is(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    /** When the material is set to a block. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (TrapItem.is(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }
}
