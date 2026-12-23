package me.tearsmilk.skillsfy.engine;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Slime;
import org.bukkit.entity.WaterMob;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Listens to what players do and turns it into XP; keeps the marks of laid blocks and farmed creatures. */
final class Sources implements Listener {

    /** Plants that stand on each other: breaking the lowest one breaks all above without events. */
    private static final Set<Material> COLUMNS = EnumSet.of(Material.SUGAR_CANE, Material.CACTUS, Material.BAMBOO, Material.KELP_PLANT);
    private static final Set<String> CROPS = new java.util.HashSet<>(java.util.Arrays.asList("WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "NETHER_WART", "COCOA",
            "SWEET_BERRY_BUSH", "PITCHER_CROP"));
    private static final Set<String> CLIMBED = new java.util.HashSet<>(java.util.Arrays.asList("LADDER", "VINE", "SCAFFOLDING", "TWISTING_VINES", "TWISTING_VINES_PLANT",
            "WEEPING_VINES", "WEEPING_VINES_PLANT", "CAVE_VINES", "CAVE_VINES_PLANT"));
    private static final Set<String> FISH = new java.util.HashSet<>(java.util.Arrays.asList("COD", "SALMON", "TROPICAL_FISH", "PUFFERFISH"));
    private static final Set<String> TREASURE = new java.util.HashSet<>(java.util.Arrays.asList("ENCHANTED_BOOK", "NAME_TAG", "NAUTILUS_SHELL", "SADDLE", "BOW"));
    private static final double LEG = 16;

    /** Where the current piece of the way began. */
    private static final class Way {
        Location from;
        double y;
        double climbed;
        int jumps;
        final Map<String, Integer> modes = new HashMap<>();
    }

    private static final class Brewer {
        final UUID player;
        final long time = System.currentTimeMillis();

        Brewer(UUID player) {
            this.player = player;
        }
    }

    private final SkillsFyPlugin plugin;
    private final SkillEngine engine;
    private final NamespacedKey reasonKey;
    private final NamespacedKey dealtKey;
    private final NamespacedKey laidKey;
    private final ConcurrentHashMap<UUID, Way> ways = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Location, Brewer> brewers = new ConcurrentHashMap<>();

    private volatile Map<String, Double> mobs = Collections.emptyMap();
    private volatile double pvp;
    private volatile boolean sameAddress;
    private volatile int pvpKills;
    private volatile boolean generators;

    Sources(SkillsFyPlugin plugin, SkillEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
        this.reasonKey = new NamespacedKey(plugin, "spawned");
        this.dealtKey = new NamespacedKey(plugin, "dealt");
        this.laidKey = new NamespacedKey(plugin, "laid");
    }

    void start() {
        plugin.sched().globalTimer(() -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().with(p, () -> walk(p));
            }
        }, 20L);
        plugin.sched().globalTimer(() -> brewers.values().removeIf(b -> System.currentTimeMillis() - b.time > 600_000), 20L * 60);
    }

    void reload(Problems problems) {
        FileConfiguration config = plugin.getConfig();
        Map<String, Double> factors = new HashMap<>();
        ConfigurationSection y = config.getConfigurationSection("anti-farm.mobs");
        if (y != null) {
            y.getKeys(false).forEach(k -> {
                if (y.get(k) instanceof Number) {
                    factors.put(k.toUpperCase(Locale.ROOT), y.getDouble(k));
                } else {
                    problems.add("config.yml: anti-farm.mobs." + k, String.valueOf(y.get(k)));
                }
            });
        }
        mobs = factors;
        pvp = config.getDouble("pvp.xp");
        sameAddress = config.getBoolean("pvp.same-address");
        pvpKills = config.getInt("pvp.kills-per-victim-hour");
        generators = config.getBoolean("anti-farm.stone-generators");
    }

    // ---------------------------------------------------------------- giving

    /** @param hand what is used, or null when it does not matter. @param with how a creature was hit */
    private void give(Player player, Source.Type type, Source.With with, double amount, ItemStack hand, String... names) {
        if (!(amount > 0) || !engine.allowed(player)) {
            return;
        }
        String reason = type.name().toLowerCase(Locale.ROOT);
        for (Skill skill : engine.skills()) {
            List<Source> list = skill.sources.get(type);
            for (int i = 0; list != null && i < list.size(); i++) {
                Source s = list.get(i);
                if (s.with != Source.With.ANY && with != Source.With.ANY && s.with != with
                        || s.tool != null && !s.tool.has(hand == null ? "AIR" : hand.getType().name())) {
                    continue;
                }
                double xp = s.xp.get(names);
                if (xp > 0) {
                    engine.addXp(player, skill.id, xp * amount, reason);
                    break; // one thing gives a skill XP once: the first line that fits
                }
            }
        }
    }

    // ---------------------------------------------------------------- blocks

    /** A plant that has grown up gives XP whoever planted it. */
    static boolean grown(Block block) {
        if (!CROPS.contains(block.getType().name())) {
            return false;
        }
        BlockData data = block.getBlockData();
        return data instanceof Ageable && ((Ageable) data).getAge() == ((Ageable) data).getMaximumAge();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        Material type = block.getType();
        boolean ripe = grown(block);
        BlockData before = block.getBlockData();
        int count = ripe || !engine.placedBlocks().marked(block) ? 1 : 0;
        List<Block> gone = new ArrayList<>();
        gone.add(block);
        if (COLUMNS.contains(type)) {
            for (Block up = block.getRelative(BlockFace.UP); up.getType() == type && up.getY() - block.getY() < 32; up = up.getRelative(BlockFace.UP)) {
                count += engine.placedBlocks().marked(up) ? 0 : 1;
                gone.add(up);
            }
        }
        gone.forEach(engine.placedBlocks()::broken);
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand().clone();
        boolean extra = engine.inExtra();
        int n = count;
        // Other plugins ask with this event whether something is allowed and break nothing: only what is gone a tick later counts.
        plugin.sched().regionLater(block.getLocation(), () -> {
            if (block.getBlockData().equals(before)) {
                return;
            }
            gone.forEach(engine.placedBlocks()::gone);
            if (n > 0) {
                Runnable give = () -> {
                    if (ripe) {
                        give(p, Source.Type.BREAK, Source.With.ANY, n, hand, type.name() + " RIPE", type.name());
                    } else {
                        give(p, Source.Type.BREAK, Source.With.ANY, n, hand, type.name());
                    }
                };
                plugin.sched().with(p, extra ? () -> engine.extra(give) : give);
            }
        }, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHarvest(PlayerHarvestBlockEvent e) {
        String name = e.getHarvestedBlock().getType().name();
        give(e.getPlayer(), Source.Type.BREAK, Source.With.ANY, 1, e.getPlayer().getInventory().getItemInMainHand(), name + " RIPE", name);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        engine.placedBlocks().laid(e.getBlock());
        if (e instanceof BlockMultiPlaceEvent) {
            for (BlockState s : ((BlockMultiPlaceEvent) e).getReplacedBlockStates()) {
                engine.placedBlocks().laid(s.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        moved(e.getBlocks(), e.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent e) {
        moved(e.getBlocks(), e.getDirection());
    }

    private void moved(List<Block> blocks, BlockFace direction) {
        List<Block> marked = new ArrayList<>();
        for (Block b : blocks) {
            if (engine.placedBlocks().marked(b)) {
                marked.add(b);
            }
        }
        marked.forEach(b -> engine.placedBlocks().set(b, false));
        marked.forEach(b -> engine.placedBlocks().set(b.getRelative(direction), true));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent e) {
        Block b = e.getBlock();
        boolean away = e.getTo() == Material.AIR;
        if (e.getEntity() instanceof FallingBlock) {
            PersistentDataContainer data = e.getEntity().getPersistentDataContainer();
            if (away || b.getType() == ((FallingBlock) e.getEntity()).getBlockData().getMaterial() && !data.has(laidKey, PersistentDataType.BYTE)) {
                if (engine.placedBlocks().marked(b)) { // it begins to fall and takes the mark with it
                    engine.placedBlocks().set(b, false);
                    data.set(laidKey, PersistentDataType.BYTE, (byte) 1);
                }
            } else {
                engine.placedBlocks().set(b, data.has(laidKey, PersistentDataType.BYTE));
            }
        } else if (e.getEntity() instanceof Enderman) {
            engine.placedBlocks().set(b, !away);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent e) {
        if (e.getBlock().getType() != e.getNewState().getType()) {
            engine.placedBlocks().set(e.getBlock(), false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        if (e.getBlock().getType() != e.getNewState().getType()) {
            engine.placedBlocks().set(e.getBlock(), false);
        }
    }

    /** Lava and water make stone without end, a snow golem makes snow. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        Material m = e.getNewState().getType();
        boolean stone = m == Material.COBBLESTONE || m == Material.STONE || m == Material.OBSIDIAN || m == Material.BASALT;
        engine.placedBlocks().set(e.getBlock(), e instanceof EntityBlockFormEvent || stone && !generators
                || e.getBlock().getType() == m && engine.placedBlocks().marked(e.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTree(StructureGrowEvent e) {
        e.getBlocks().forEach(s -> engine.placedBlocks().natural(s.getLocation()));
    }

    // Blocks that burn, explode, fade or rot keep their marks: some plugins and wind charges only pretend, and lit ore fades to ore. A mark on
    // air does no harm, it goes when something natural appears there.

    // ---------------------------------------------------------------- creatures

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        String reason = e.getSpawnReason().name();
        PersistentDataContainer data = e.getEntity().getPersistentDataContainer();
        if (mobs.containsKey(reason) && !data.has(reasonKey, PersistentDataType.STRING)) {
            data.set(reasonKey, PersistentDataType.STRING, reason);
        }
    }

    /** A slime falls apart, a zombie drowns: what comes out of it is as farmed as before. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        PersistentDataContainer from = e.getEntity().getPersistentDataContainer();
        String reason = from.get(reasonKey, PersistentDataType.STRING);
        Double dealt = e.getEntity() instanceof Slime ? null : from.get(dealtKey, PersistentDataType.DOUBLE);
        for (Entity to : e.getTransformedEntities()) {
            if (reason != null) {
                to.getPersistentDataContainer().set(reasonKey, PersistentDataType.STRING, reason);
            }
            if (dealt != null) {
                to.getPersistentDataContainer().set(dealtKey, PersistentDataType.DOUBLE, dealt);
            }
        }
    }

    double mobFactor(Entity entity) {
        String reason = entity.getPersistentDataContainer().get(reasonKey, PersistentDataType.STRING);
        return reason == null ? 1 : mobs.getOrDefault(reason, 1.0);
    }

    private static String[] names(Entity entity) {
        String kind = entity instanceof Player ? "PLAYER" : entity instanceof Monster || entity instanceof Slime || entity instanceof org.bukkit.entity.Flying
                || entity instanceof org.bukkit.entity.Boss ? "MONSTERS" : entity instanceof Animals || entity instanceof WaterMob ? "ANIMALS" : "CREATURES";
        return new String[] {entity.getType().name(), kind};
    }

    private static Entity shooter(Entity damager) {
        return damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Entity ? (Entity) ((Projectile) damager).getShooter() : damager;
    }

    /** Two accounts of one person, or somebody who cannot be hurt. 0 = no XP out of it. */
    private double against(Player player, Player other) {
        if (player.equals(other) || other.getGameMode() == GameMode.CREATIVE || !sameAddress && player.getAddress() != null && other.getAddress() != null
                && player.getAddress().getAddress().equals(other.getAddress().getAddress())) {
            return 0;
        }
        return pvp;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof LivingEntity) || e.getEntity() instanceof ArmorStand) {
            return;
        }
        LivingEntity victim = (LivingEntity) e.getEntity();
        double damage = Math.min(e.getFinalDamage(), victim.getHealth());
        if (!(damage > 0)) {
            return;
        }
        if (!(e instanceof EntityDamageByEntityEvent)) {
            if (e.getCause() == EntityDamageEvent.DamageCause.FALL && victim instanceof Player && e.getFinalDamage() < victim.getHealth()) {
                Player p = (Player) victim;
                give(p, Source.Type.FALL, Source.With.ANY, damage * engine.antiFarm.place(p.getUniqueId(), "fall", p.getLocation()), null, "FALL");
            }
            return;
        }
        Entity direct = ((EntityDamageByEntityEvent) e).getDamager();
        Entity from = shooter(direct);
        Source.With with = direct instanceof Projectile ? Source.With.PROJECTILE : Source.With.MELEE;
        if (victim instanceof Player && !(from instanceof Player) && from instanceof LivingEntity) {
            Player p = (Player) victim;
            double factor = plugin.sched().owns(from) ? mobFactor(from) : 1;
            give(p, Source.Type.HURT, with, damage * factor * engine.antiFarm.place(p.getUniqueId(), "hurt", p.getLocation()), null, names(from)[0], names(from)[1], e.getCause().name());
        }
        if (from instanceof Player && !from.equals(victim)) {
            Player p = (Player) from;
            double counts;
            if (victim instanceof Player) {
                double factor = against(p, (Player) victim);
                counts = factor <= 0 ? 0 : engine.antiFarm.victim(p.getUniqueId(), victim.getUniqueId(), damage) * factor;
                double taken = factor <= 0 ? 0 : engine.antiFarm.victim(victim.getUniqueId(), p.getUniqueId(), damage) * factor;
                give((Player) victim, Source.Type.HURT, with, taken, null, "PLAYER", e.getCause().name());
            } else {
                PersistentDataContainer data = victim.getPersistentDataContainer();
                double dealt = data.getOrDefault(dealtKey, PersistentDataType.DOUBLE, 0.0);
                double most = me.tearsmilk.skillsfy.util.Compat.attribute(victim, "MAX_HEALTH") * 1.5; // one that is healed again and again is not worth more
                counts = Math.min(damage, Math.max(0, most - dealt));
                if (counts > 0) {
                    data.set(dealtKey, PersistentDataType.DOUBLE, dealt + counts);
                }
                counts *= mobFactor(victim);
            }
            double amount = counts;
            String[] names = names(victim);
            if (amount > 0) {
                plugin.sched().with(p, () -> give(p, Source.Type.DAMAGE, with, amount, p.getInventory().getItemInMainHand(), names));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        LivingEntity victim = e.getEntity();
        Player p = victim.getKiller();
        if (p == null || p.equals(victim) || victim instanceof ArmorStand || e instanceof Cancellable && ((Cancellable) e).isCancelled()) { // Paper can cancel it
            return;
        }
        double factor = mobFactor(victim);
        if (victim instanceof Player) {
            UUID kills = new UUID(victim.getUniqueId().getMostSignificantBits(), ~victim.getUniqueId().getLeastSignificantBits());
            factor = against(p, (Player) victim);
            if (factor > 0 && pvpKills > 0) {
                factor = engine.antiFarm.kill(p.getUniqueId(), kills, pvpKills) ? factor : 0;
            }
        }
        EntityDamageEvent last = victim.getLastDamageCause();
        Source.With with = last instanceof EntityDamageByEntityEvent && ((EntityDamageByEntityEvent) last).getDamager() instanceof Projectile
                ? Source.With.PROJECTILE : Source.With.MELEE;
        double amount = factor;
        boolean animal = !(victim instanceof Player);
        String[] names = names(victim);
        plugin.sched().with(p, () -> {
            double place = animal ? engine.antiFarm.place(p.getUniqueId(), "kill", p.getLocation()) : 1;
            give(p, Source.Type.KILL, with, amount * place, p.getInventory().getItemInMainHand(), names);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (e.getBreeder() instanceof Player) {
            Player p = (Player) e.getBreeder();
            String[] names = names(e.getEntity());
            plugin.sched().with(p, () -> give(p, Source.Type.BREED, Source.With.ANY, 1, null, names));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent e) {
        if (e.getOwner() instanceof Player) {
            Player p = (Player) e.getOwner();
            String[] names = names(e.getEntity());
            plugin.sched().with(p, () -> give(p, Source.Type.TAME, Source.With.ANY, 1, null, names));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent e) {
        give(e.getPlayer(), Source.Type.SHEAR, Source.With.ANY, 1, null, names(e.getEntity()));
    }

    // ---------------------------------------------------------------- things

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item)
                || !engine.antiFarm.fishing(e.getPlayer().getUniqueId(), e.getPlayer().getEyeLocation())) {
            return;
        }
        ItemStack item = ((Item) e.getCaught()).getItemStack();
        String name = item.getType().name();
        boolean rod = item.getType() == Material.FISHING_ROD && !item.getEnchantments().isEmpty();
        give(e.getPlayer(), Source.Type.FISH, Source.With.ANY, 1, null, name, FISH.contains(name) ? "FISH" : rod || TREASURE.contains(name) ? "TREASURE" : "JUNK");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        ItemStack result = e.getCurrentItem();
        if (result == null || result.getType() == Material.AIR || !(e.getWhoClicked() instanceof Player) || e.getAction() == InventoryAction.NOTHING) {
            return;
        }
        Player p = (Player) e.getWhoClicked();
        int made = result.getAmount();
        if (e.getClick() == ClickType.SHIFT_LEFT || e.getClick() == ClickType.SHIFT_RIGHT) {
            int times = Integer.MAX_VALUE;
            for (ItemStack part : e.getInventory().getMatrix()) {
                if (part != null && part.getType() != Material.AIR) {
                    times = Math.min(times, part.getAmount());
                }
            }
            int room = 0;
            for (ItemStack slot : p.getInventory().getStorageContents()) {
                room += slot == null || slot.getType() == Material.AIR ? result.getMaxStackSize() : slot.isSimilar(result) ? Math.max(0, slot.getMaxStackSize() - slot.getAmount()) : 0;
            }
            made *= times == Integer.MAX_VALUE ? 0 : Math.min(times, room / result.getAmount());
        } else if (e.getClick() == ClickType.LEFT || e.getClick() == ClickType.RIGHT) {
            ItemStack cursor = e.getCursor();
            if (cursor != null && cursor.getType() != Material.AIR && (!cursor.isSimilar(result) || cursor.getAmount() + made > cursor.getMaxStackSize())) {
                return;
            }
        } else { // whatever is not known to take the result makes nothing
            String click = e.getClick().name();
            ItemStack to = click.equals("NUMBER_KEY") && e.getHotbarButton() >= 0 ? p.getInventory().getItem(e.getHotbarButton())
                    : click.equals("SWAP_OFFHAND") || click.equals("NUMBER_KEY") ? p.getInventory().getItemInOffHand()
                    : click.equals("DROP") || click.equals("CONTROL_DROP") ? e.getCursor() : result;
            if (to != null && to.getType() != Material.AIR) {
                return;
            }
        }
        give(p, Source.Type.CRAFT, Source.With.ANY, made, null, result.getType().name());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSmelt(FurnaceExtractEvent e) {
        give(e.getPlayer(), Source.Type.SMELT, Source.With.ANY, e.getItemAmount(), null, e.getItemType().name());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) {
            return;
        }
        Player p = (Player) e.getWhoClicked();
        if (e.getInventory() instanceof BrewerInventory) {
            Location at = e.getInventory().getLocation();
            if (at != null) {
                brewers.put(at, new Brewer(p.getUniqueId()));
            }
        } else if (e.getInventory() instanceof AnvilInventory && e.getRawSlot() == 2) {
            ItemStack result = e.getCurrentItem();
            ItemStack second = e.getInventory().getItem(1);
            int before = p.getLevel();
            if (result != null && result.getType() != Material.AIR && second != null && second.getType() != Material.AIR) {
                plugin.sched().entity(p, () -> {
                    if (p.getLevel() < before) {
                        give(p, Source.Type.ANVIL, Source.With.ANY, before - p.getLevel(), null, result.getType().name());
                    }
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        Brewer b = brewers.get(e.getBlock().getLocation());
        ItemStack ingredient = e.getContents().getIngredient();
        Player p = b == null || System.currentTimeMillis() - b.time > 600_000 ? null : Bukkit.getPlayer(b.player);
        if (p == null || ingredient == null) {
            return;
        }
        int bottles = 0;
        for (int i = 0; i < 3; i++) {
            ItemStack bottle = e.getContents().getItem(i);
            bottles += bottle != null && bottle.getType() != Material.AIR ? 1 : 0;
        }
        int n = bottles;
        String name = ingredient.getType().name();
        plugin.sched().with(p, () -> give(p, Source.Type.BREW, Source.With.ANY, n, null, name));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) {
        give(e.getEnchanter(), Source.Type.ENCHANT, Source.With.ANY, e.getExpLevelCost(), null, e.getItem().getType().name());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        give(e.getPlayer(), Source.Type.EAT, Source.With.ANY, 1, null, e.getItem().getType().name());
    }

    // ---------------------------------------------------------------- the way

    /** Once a second. Only getting away from a place counts: circles in a pool do not. */
    private void walk(Player p) {
        Location now = p.getLocation();
        Way w = ways.computeIfAbsent(p.getUniqueId(), id -> new Way());
        String mode = mode(p);
        if (w.from == null || !now.getWorld().equals(w.from.getWorld())) {
            w.from = now;
            w.y = now.getY();
            w.jumps = p.getStatistic(Statistic.JUMP);
            w.modes.clear();
            return;
        }
        if (now.getY() > w.y && now.getY() - w.y < 8 && CLIMBED.contains(now.getBlock().getType().name())) {
            w.climbed += now.getY() - w.y;
            if (w.climbed >= 8) {
                give(p, Source.Type.DISTANCE, Source.With.ANY, w.climbed * engine.antiFarm.place(p.getUniqueId(), "climb", now), null, "CLIMB");
                w.climbed = 0;
            }
        }
        w.y = now.getY();
        w.modes.merge(mode, 1, Integer::sum);
        double x = now.getX() - w.from.getX();
        double z = now.getZ() - w.from.getZ();
        double far = Math.sqrt(x * x + z * z);
        if (far < LEG) {
            return;
        }
        String most = mode;
        for (Map.Entry<String, Integer> m : w.modes.entrySet()) {
            if (m.getValue() > w.modes.getOrDefault(most, 0)) {
                most = m.getKey();
            }
        }
        w.from = now;
        w.modes.clear();
        int jumps = w.jumps;
        w.jumps = p.getStatistic(Statistic.JUMP);
        if (!most.isEmpty() && far < 150) {
            give(p, Source.Type.DISTANCE, Source.With.ANY, far, null, most);
            give(p, Source.Type.DISTANCE, Source.With.ANY, Math.min(far, w.jumps - jumps), null, "JUMP");
        }
    }

    private static String mode(Player p) {
        if (p.isInsideVehicle()) {
            return p.getVehicle() instanceof Boat ? "BOAT" : p.getVehicle() instanceof LivingEntity ? "RIDE" : "";
        }
        return p.isFlying() ? "" : p.isGliding() ? "GLIDE" : p.isSwimming() ? "SWIM" : p.isSprinting() ? "SPRINT" : p.isSneaking() ? "SNEAK" : "WALK";
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        ways.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        ways.remove(e.getPlayer().getUniqueId());
    }
}
