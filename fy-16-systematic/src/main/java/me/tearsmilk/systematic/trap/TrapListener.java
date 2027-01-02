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
    /** Player, then "trap" (shared), "trap_ID" or "livalka": when he may use the next one, milliseconds of the clock. */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    /** The tick of the last use: one click fires for both hands. */
    private final Map<UUID, Integer> lastTick = new HashMap<>();
    /** The last "no way out" message, so that chorus tries do not flood the bar. */
    private final Map<UUID, Long> lastNo = new HashMap<>();
    private final java.util.Random random = new java.util.Random();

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

    private String cooldownKey(TrapType t) {
        return traps.settings().sharedCooldown() ? "trap" : "trap_" + t.id();
    }

    private long left(Player p, String key) {
        Map<String, Long> mine = cooldowns.get(p.getUniqueId());
        Long until = mine == null ? null : mine.get(key);
        return until == null ? 0 : Math.max(0, until - System.currentTimeMillis());
    }

    private void start(Player p, String key, int seconds, org.bukkit.NamespacedKey group) {
        if (seconds > 0) {
            cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(key, System.currentTimeMillis() + seconds * 1000L);
            p.setCooldown(group, seconds * 20);
        }
    }

    /** Whether this click is the second one of the same tick (both hands): then it is nothing. */
    private boolean again(Player p) {
        int tick = plugin.getServer().getCurrentTick();
        Integer last = lastTick.put(p.getUniqueId(), tick);
        return last != null && last == tick;
    }

    /** Takes one out of the hand the click came from. Nothing in creative. */
    private static void takeOne(Player p, EquipmentSlot slot, java.util.function.Predicate<ItemStack> what) {
        if (p.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        ItemStack now = p.getInventory().getItem(slot);
        if (what.test(now)) {
            now.setAmount(now.getAmount() - 1);
            p.getInventory().setItem(slot, now.getAmount() <= 0 ? null : now);
        }
    }

    // ---------------------------------------------------------------- use

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = e.getItem();
        boolean trap = TrapItem.is(hand);
        boolean escape = !trap && TrapItem.isEscape(hand);
        if (!trap && !escape) {
            return;
        }
        Block clicked = e.getClickedBlock();
        if (clicked != null && !e.getPlayer().isSneaking() && opens(clicked.getType())) {
            return; // a chest, a table, a door: it opens as always; sneaking uses the item there too
        }
        e.setUseItemInHand(Event.Result.DENY); // a rocket does not fly, not even with elytra
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (again(p)) {
            return;
        }
        EquipmentSlot slot = e.getHand() == null ? EquipmentSlot.HAND : e.getHand();
        if (escape) {
            escape(p, slot);
            return;
        }
        if (!p.hasPermission("systematic.trap")) {
            chat(p, "use.permission");
            return;
        }
        TrapType type = traps.item().type(hand);
        String key = cooldownKey(type);
        long left = left(p, key);
        if (left > 0) {
            bar(p, "bar.cooldown", "seconds", String.valueOf(seconds(left)));
            return;
        }
        TrapMechanic.Refusal no = traps.tryPlace(p, type);
        if (no != null) {
            if (no != TrapMechanic.Refusal.EVENT) {
                chat(p, "use." + no.name().toLowerCase(Locale.ROOT));
            }
            return;
        }
        takeOne(p, slot, TrapItem::is);
        start(p, key, type.cooldown(), traps.item().group(type));
        bar(p, "bar.placed", "seconds", String.valueOf(type.duration()));
    }

    /** Ливалка: out of an escapable trap or a claim of somebody else, with a chance, up to the surface. */
    private void escape(Player p, EquipmentSlot slot) {
        Settings.Escape e = traps.settings().escape();
        long left = left(p, "livalka");
        if (left > 0) {
            bar(p, "livalka.cooldown", "seconds", String.valueOf(seconds(left)));
            return;
        }
        Trap in = traps.inside(p.getLocation());
        if (in != null) {
            TrapType t = traps.settings().type(in.type());
            if (t == null || !t.escapable()) {
                bar(p, "livalka.not-this-trap");
                return;
            }
        } else if (!Claims.foreign(p, p.getLocation())) {
            bar(p, "livalka.not-here");
            return;
        }
        takeOne(p, slot, TrapItem::isEscape);
        start(p, "livalka", e.cooldown(), TrapItem.ESCAPE_GROUP);
        if (random.nextInt(100) >= e.chance()) {
            bar(p, "livalka.unlucky");
            return;
        }
        org.bukkit.Location to = in != null ? TrapMechanic.surface(p.getLocation(), in.box().maxY() + 1) : TrapMechanic.surface(p.getLocation());
        if (to == null) {
            bar(p, "livalka.no-surface");
            return;
        }
        org.bukkit.Location from = p.getLocation();
        p.teleport(to, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
        TrapMechanic.effect(to.getWorld(), from, traps.settings().escaped());
        TrapMechanic.effect(to.getWorld(), to, traps.settings().escaped());
        bar(p, "livalka.done");
    }

    /** Blocks a right click opens or works; stairs, fences and walls do nothing of the kind. */
    private static boolean opens(Material m) {
        return m.isInteractable() && !org.bukkit.Tag.STAIRS.isTagged(m) && !org.bukkit.Tag.FENCES.isTagged(m) && !org.bukkit.Tag.WALLS.isTagged(m);
    }

    private static long seconds(long millis) {
        return Math.max(1, (millis + 999) / 1000);
    }

    /** Every second: the cooldown over the hot bar while such an item is in the hand. */
    public void second() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Map<String, Long>>> it = cooldowns.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Map<String, Long>> c = it.next();
            Player p = plugin.getServer().getPlayer(c.getKey());
            ItemStack main = p == null ? null : p.getInventory().getItemInMainHand();
            String held = null;
            if (TrapItem.is(main)) {
                held = cooldownKey(traps.item().type(main));
            } else if (TrapItem.isEscape(main)) {
                held = "livalka";
            }
            for (Iterator<Map.Entry<String, Long>> k = c.getValue().entrySet().iterator(); k.hasNext(); ) {
                Map.Entry<String, Long> one = k.next();
                boolean holds = one.getKey().equals(held);
                if (now >= one.getValue()) {
                    k.remove();
                    if (holds && !one.getKey().equals("livalka")) {
                        bar(p, "bar.ready");
                    }
                } else if (holds) {
                    bar(p, one.getKey().equals("livalka") ? "livalka.cooldown" : "bar.cooldown", "seconds", String.valueOf(seconds(one.getValue() - now)));
                }
            }
            if (c.getValue().isEmpty()) {
                it.remove();
            }
        }
    }

    /** The cooldown picture in the hot bar is gone after a relog: it comes again. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        refresh(p);
        Map<String, Long> mine = cooldowns.get(p.getUniqueId());
        if (mine != null) {
            long now = System.currentTimeMillis();
            mine.forEach((k, until) -> {
                if (until > now) {
                    p.setCooldown(k.equals("livalka") ? TrapItem.ESCAPE_GROUP : new org.bukkit.NamespacedKey("systematic", k), (int) ((until - now) / 50));
                }
            });
        }
        for (org.bukkit.NamespacedKey k : TrapRecipe.installed()) {
            p.discoverRecipe(k);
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
            if (TrapItem.ours(all[i])) {
                ItemStack before = all[i].clone();
                ItemStack now = traps.item().render(all[i]);
                if (!before.equals(now)) {
                    inv.setItem(i, now);
                }
            }
        }
    }

    @EventHandler
    public void onSave(org.bukkit.event.world.WorldSaveEvent e) {
        traps.worldSaved(e.getWorld());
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
        } else if (insideAny(e.getBlock())) {
            e.setCancelled(true);
            no(e.getPlayer(), "bar.build");
        }
    }

    /** Whether a block is in the box of a standing trap (the room, the walls, a hole of the roof): nobody places or breaks anything there. */
    private boolean insideAny(Block b) {
        return traps.boxOf(b.getLocation()) != null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBuild(BlockPlaceEvent e) {
        if (insideAny(e.getBlockPlaced()) || locked(e.getBlockPlaced())) {
            e.setCancelled(true);
            no(e.getPlayer(), "bar.build");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucket(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (insideAny(e.getBlock()) || locked(e.getBlock())) {
            e.setCancelled(true);
            no(e.getPlayer(), "bar.build");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucket(org.bukkit.event.player.PlayerBucketFillEvent e) {
        if (insideAny(e.getBlock()) || locked(e.getBlock())) {
            e.setCancelled(true);
            no(e.getPlayer(), "bar.build");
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

    /** Endermen, withers, ravagers, falling blocks (sand over the box does not fall in), a mace. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChange(EntityChangeBlockEvent e) {
        if (locked(e.getBlock()) || e.getEntity() instanceof org.bukkit.entity.FallingBlock && traps.guardedBy(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    /** No updates in the box and around it while it stands: nothing pops off, joins it or falls in. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPhysics(org.bukkit.event.block.BlockPhysicsEvent e) {
        if (traps.anyActive() && (locked(e.getBlock()) || traps.guardedBy(e.getBlock()) != null)) {
            e.setCancelled(true);
        }
    }

    /** Frames, paintings, leash knots in and at the box stay: they are never taken away. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHanging(org.bukkit.event.hanging.HangingBreakEvent e) {
        if (e.getCause() != org.bukkit.event.hanging.HangingBreakEvent.RemoveCause.OBSTRUCTION && e.getCause() != org.bukkit.event.hanging.HangingBreakEvent.RemoveCause.PHYSICS) {
            return;
        }
        Block b = e.getEntity().getLocation().getBlock();
        if (traps.boxOf(e.getEntity().getLocation()) != null || traps.guardedBy(b) != null) {
            e.setCancelled(true);
        }
    }

    /** Nobody chokes in a wall of a trap. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onChoke(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.SUFFOCATION && traps.boxOf(e.getEntity().getLocation()) != null) {
            e.setCancelled(true);
        }
    }

    /** Out of the room of a trap nobody goes on his own: not through the hole of the roof, with a wind charge, elytra or riptide. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent e) {
        if (!traps.anyActive() || e.getTo() == null) {
            return;
        }
        org.bukkit.Location from = e.getFrom();
        org.bukkit.Location to = e.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        Trap in = traps.inside(from);
        if (in != null && !in.box().inside(to.getX(), to.getY(), to.getZ())) {
            org.bukkit.Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            e.setTo(back);
            e.getPlayer().setVelocity(new org.bukkit.util.Vector(0, Math.min(0, e.getPlayer().getVelocity().getY()), 0));
            e.getPlayer().setGliding(false);
        }
    }

    /** A door, trapdoor or gate a trap holds stays as it is (with carve it is gone for the time anyway). */
    @EventHandler(priority = EventPriority.LOW)
    public void onOpen(PlayerInteractEvent e) {
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null && locked(e.getClickedBlock())
                && e.getClickedBlock().getBlockData() instanceof org.bukkit.block.data.Openable) {
            e.setUseInteractedBlock(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRedstone(org.bukkit.event.block.BlockRedstoneEvent e) {
        if (traps.anyActive() && locked(e.getBlock())) {
            e.setNewCurrent(e.getOldCurrent());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlow(BlockFromToEvent e) {
        if (locked(e.getToBlock()) || traps.boxOf(e.getToBlock().getLocation()) != null) {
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
            if (TrapItem.ours(i)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Crafter c) {
            for (ItemStack i : c.getInventory().getContents()) {
                if (TrapItem.ours(i)) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent e) {
        if (TrapItem.ours(e.getInventory().getItem(0)) || TrapItem.ours(e.getInventory().getItem(1))) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(PrepareSmithingEvent e) {
        for (ItemStack i : e.getInventory().getContents()) {
            if (TrapItem.ours(i)) {
                e.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBeacon(PlayerChangeBeaconEffectEvent e) {
        for (ItemStack i : e.getPlayer().getOpenInventory().getTopInventory().getContents()) {
            if (TrapItem.ours(i)) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTrade(PlayerPurchaseEvent e) {
        if (e.getPlayer().getOpenInventory().getTopInventory() instanceof MerchantInventory m && (TrapItem.ours(m.getItem(0)) || TrapItem.ours(m.getItem(1)))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmelt(FurnaceSmeltEvent e) {
        if (TrapItem.ours(e.getSource())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFuel(FurnaceBurnEvent e) {
        if (TrapItem.ours(e.getFuel())) {
            e.setCancelled(true);
        }
    }

    /** No feeding an iron golem with it, no giving it to an allay or a piglin. */
    @EventHandler(priority = EventPriority.LOW)
    public void onEntity(PlayerInteractEntityEvent e) {
        if (TrapItem.ours(e.getPlayer().getInventory().getItem(e.getHand()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player) && TrapItem.ours(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    /** When the material is set to a block. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (TrapItem.ours(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBarter(org.bukkit.event.entity.PiglinBarterEvent e) {
        if (TrapItem.ours(e.getInput())) {
            e.setCancelled(true);
        }
    }

    /** The escape item never flies as a rocket: not from the hand, a crossbow or a dispenser. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRocket(org.bukkit.event.entity.ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof org.bukkit.entity.Firework f && TrapItem.ours(f.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDispense(org.bukkit.event.block.BlockDispenseEvent e) {
        if (TrapItem.ours(e.getItem())) {
            e.setCancelled(true);
        }
    }

    /** A crossbow takes the off hand first, then the first arrow or rocket of the inventory. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrossbow(io.papermc.paper.event.entity.EntityLoadCrossbowEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        ItemStack off = p.getInventory().getItemInOffHand();
        ItemStack first = ammo(off) ? off : null;
        if (first == null) {
            for (ItemStack i : p.getInventory().getContents()) {
                if (ammo(i)) {
                    first = i;
                    break;
                }
            }
        }
        if (TrapItem.ours(first)) {
            e.setCancelled(true);
        }
    }

    private static boolean ammo(ItemStack i) {
        return i != null && (org.bukkit.Tag.ITEMS_ARROWS.isTagged(i.getType()) || i.getType() == Material.FIREWORK_ROCKET);
    }
}
