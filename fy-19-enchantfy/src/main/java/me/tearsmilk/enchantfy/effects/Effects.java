package me.tearsmilk.enchantfy.effects;

import me.tearsmilk.enchantfy.EnchantFyPlugin;
import me.tearsmilk.enchantfy.enchant.EnchantType;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What our own enchantments do: drill (digs a square), magnet (drops straight into the inventory), autosmelt (ores as ingots),
 * farmer (more experience from mobs). Enchantments of the game above their usual highest level work by themselves.
 */
public final class Effects implements Listener {

    private final EnchantFyPlugin plugin;
    /** Players whose drill is digging now: the blocks it breaks do not drill again. */
    private final Set<UUID> drilling = new HashSet<>();
    private ConfigurationSection smeltFrom;
    private Smelting smelting;

    public Effects(EnchantFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** The level of an effect on the tool, 0 when it is switched off or the tool is not one it works on. */
    private int level(ItemStack tool, String id) {
        EnchantType t = plugin.registry().get(id);
        if (t == null || tool == null || tool.getType().isAir()) {
            return 0;
        }
        int l = plugin.gear().level(tool, t);
        return l > 0 && t.fits(tool) ? l : 0;
    }

    private ConfigurationSection settings(String id) {
        EnchantType t = plugin.registry().get(id);
        return t == null ? null : t.settings();
    }

    // ---------------------------------------------------------------- drill

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (drilling.contains(p.getUniqueId()) || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.ADVENTURE) {
            return;
        }
        ItemStack tool = p.getInventory().getItemInMainHand();
        int side = level(tool, "drill");
        if (side < 3) {
            return;
        }
        ConfigurationSection s = settings("drill");
        if (s != null && s.getBoolean("sneak-disables", false) && p.isSneaking()) {
            return;
        }
        Block origin = e.getBlock();
        Set<Material> skip = skipList(s);
        if (!diggable(origin, tool, skip, s)) {
            return;
        }
        BlockFace plane = Area.face(hitFace(p, origin), p.getLocation().getPitch(), p.getLocation().getYaw());
        Material toolType = tool.getType();
        drilling.add(p.getUniqueId());
        try {
            for (int[] o : Area.offsets(plane, side)) {
                ItemStack now = p.getInventory().getItemInMainHand();
                if (now.getType() != toolType) {
                    break; // the tool broke
                }
                Block b = origin.getRelative(o[0], o[1], o[2]);
                if (diggable(b, now, skip, s) && mayInteract(p, b)) {
                    p.breakBlock(b); // fires BlockBreakEvent: protection can refuse it; drops, fortune, durability as by hand
                }
            }
        } finally {
            drilling.remove(p.getUniqueId());
        }
    }

    /**
     * What the game checks when a player hits a block himself, but not in breakBlock: the protection of the spawn
     * (spawn-protection of server.properties) and the world border.
     */
    private static boolean mayInteract(Player p, Block b) {
        if (!b.getWorld().getWorldBorder().isInside(b.getLocation().add(.5, 0, .5))) {
            return false;
        }
        int radius = Bukkit.getSpawnRadius();
        if (radius <= 0 || p.isOp() || !b.getWorld().equals(Bukkit.getServer().getRespawnWorld()) || Bukkit.getOperators().isEmpty()) {
            return true;
        }
        Location spawn = b.getWorld().getSpawnLocation();
        return !Area.inside(b.getX() - spawn.getBlockX(), b.getZ() - spawn.getBlockZ(), radius);
    }

    private static BlockFace hitFace(Player p, Block origin) {
        RayTraceResult r = p.rayTraceBlocks(7, FluidCollisionMode.NEVER);
        return r != null && origin.equals(r.getHitBlock()) ? r.getHitBlockFace() : null;
    }

    private static Set<Material> skipList(ConfigurationSection s) {
        Set<Material> out = new HashSet<>();
        if (s != null) {
            for (String n : s.getStringList("skip")) {
                Material m = Material.matchMaterial(n.toUpperCase(Locale.ROOT));
                if (m != null) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Whether the drill may take this block: the tool is meant for it, it can be broken, it keeps nothing inside. */
    private static boolean diggable(Block b, ItemStack tool, Set<Material> skip, ConfigurationSection s) {
        Material m = b.getType();
        if (m.isAir() || b.isLiquid() || skip.contains(m) || m.getHardness() < 0) {
            return false;
        }
        Tag<Material> tag = mineable(tool.getType());
        if (tag != null && !tag.isTagged(m)) {
            return false;
        }
        if (!b.isPreferredTool(tool)) {
            return false;
        }
        return s != null && !s.getBoolean("skip-tile-blocks", true) || !(b.getState(false) instanceof TileState);
    }

    private static Tag<Material> mineable(Material tool) {
        String n = tool.name();
        if (n.endsWith("_PICKAXE")) {
            return Tag.MINEABLE_PICKAXE;
        }
        if (n.endsWith("_SHOVEL")) {
            return Tag.MINEABLE_SHOVEL;
        }
        if (n.endsWith("_AXE")) {
            return Tag.MINEABLE_AXE;
        }
        if (n.endsWith("_HOE")) {
            return Tag.MINEABLE_HOE;
        }
        return null;
    }

    // ---------------------------------------------------------------- experience of blocks with the magnet

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreakXp(BlockBreakEvent e) {
        Player p = e.getPlayer();
        int exp = e.getExpToDrop();
        if (exp <= 0) {
            return;
        }
        double radius = magnetRadius(p.getInventory().getItemInMainHand());
        if (radius > 0 && near(p, e.getBlock().getLocation().add(.5, .5, .5), radius)) {
            e.setExpToDrop(0);
            p.giveExp(exp, true);
        }
    }

    // ---------------------------------------------------------------- autosmelt and magnet on block drops

    /** Only the drops of an ore itself: those of a chest or a barrel are also what was inside, and they must never be multiplied. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSmelt(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        ItemStack tool = p.getInventory().getItemInMainHand();
        int times = level(tool, "autosmelt");
        if (times <= 0) {
            return;
        }
        Smelting table = smelting();
        if (e.getBlockState() instanceof TileState || !table.source(e.getBlockState().getType())) {
            return;
        }
        double xp = 0;
        for (Item it : e.getItems()) {
            ItemStack st = it.getItemStack();
            Smelting.Rule r = table.get(st.getType());
            if (r == null) {
                continue;
            }
            xp += r.xp() * st.getAmount();
            int total = st.getAmount() * times;
            int max = new ItemStack(r.to()).getMaxStackSize();
            it.setItemStack(new ItemStack(r.to(), Math.min(total, max)));
            for (int left = total - max; left > 0; left -= max) { // only with a big fortune and a big table value
                it.getWorld().dropItemNaturally(it.getLocation(), new ItemStack(r.to(), Math.min(left, max)));
            }
        }
        ConfigurationSection s = settings("autosmelt");
        int got = s == null || s.getBoolean("furnace-xp", true) ? Xp.round(xp, ThreadLocalRandom.current()::nextDouble) : 0;
        if (got > 0) {
            Location at = e.getBlock().getLocation().add(.5, .5, .5);
            double radius = magnetRadius(tool);
            if (radius > 0 && near(p, at, radius)) {
                p.giveExp(got, true);
            } else {
                at.getWorld().spawn(at, ExperienceOrb.class, o -> o.setExperience(got));
            }
        }
    }

    private Smelting smelting() {
        ConfigurationSection s = settings("autosmelt");
        if (smelting == null || s != smeltFrom) {
            List<String> problems = new ArrayList<>();
            smelting = Smelting.of(s, problems);
            smeltFrom = s;
            problems.forEach(x -> plugin.getLogger().warning(x));
        }
        return smelting;
    }

    /** Last of all: whoever cancels or changes the drops has done it by now. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMagnet(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        double radius = magnetRadius(p.getInventory().getItemInMainHand());
        if (radius <= 0) {
            return;
        }
        for (Iterator<Item> i = e.getItems().iterator(); i.hasNext(); ) {
            Item it = i.next();
            if (!near(p, it.getLocation(), radius)) {
                continue;
            }
            ItemStack left = give(p, it.getItemStack());
            if (left == null) {
                if (it.isValid()) {
                    it.remove();
                }
                i.remove();
            } else {
                it.setItemStack(left);
            }
        }
    }

    /** What did not fit, null when all of it went in. */
    private static ItemStack give(Player p, ItemStack st) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(st.clone());
        return left.isEmpty() ? null : left.values().iterator().next();
    }

    /** Radius of the magnet on the tool by its level (enchants.magnet.radius), 0 = no magnet. */
    private double magnetRadius(ItemStack tool) {
        int l = level(tool, "magnet");
        if (l <= 0) {
            return 0;
        }
        EnchantType t = plugin.registry().get("magnet");
        return radius(t.settings() == null ? List.of() : t.settings().getIntegerList("radius"), t.steps(), l);
    }

    /** radius [4, 8] with steps [1, 2]: level 2 -> 8. A missing value takes the last one, nothing at all -> 5 blocks. */
    static double radius(List<Integer> radius, List<Integer> steps, int level) {
        if (radius.isEmpty()) {
            return 5;
        }
        int i = Math.max(0, steps.indexOf(level));
        return Math.max(0, radius.get(Math.min(i, radius.size() - 1)));
    }

    /** Measured from the middle of the body, so that blocks over the head count as near as those at the feet. */
    private static boolean near(Player p, Location at, double radius) {
        return at.getWorld() == p.getWorld() && at.distanceSquared(p.getLocation().add(0, 1, 0)) <= radius * radius;
    }

    // ---------------------------------------------------------------- farmer

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player killer = melee(e);
        int farmer = killer == null ? 0 : level(killer.getInventory().getItemInMainHand(), "farmer");
        ConfigurationSection fs = settings("farmer");
        if (farmer > 0 && (!(dead instanceof Player) || fs != null && fs.getBoolean("players", false))) {
            int pct = fs == null ? 20 : fs.getInt("percent-per-level", 20);
            e.setDroppedExp(Xp.farmer(e.getDroppedExp(), farmer, pct, ThreadLocalRandom.current()::nextDouble));
        }
    }

    /** The player who killed it by hand, or null. */
    private static Player melee(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        return killer != null && e.getDamageSource().getDirectEntity() == killer ? killer : null;
    }

    // ---------------------------------------------------------------- the magnet on mobs

    /** Last of all: after Mending is taken off the drops (MendingBan) and only when the mob really dies. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobMagnet(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player killer = melee(e);
        double radius = killer != null && !(dead instanceof Player) ? magnetRadius(killer.getInventory().getItemInMainHand()) : 0;
        if (radius > 0 && near(killer, dead.getLocation(), radius)) {
            for (Iterator<ItemStack> i = e.getDrops().iterator(); i.hasNext(); ) {
                ItemStack st = i.next();
                if (st == null || st.getType().isAir()) {
                    continue;
                }
                ItemStack left = give(killer, st);
                if (left == null) {
                    i.remove();
                } else {
                    st.setAmount(left.getAmount());
                }
            }
            if (e.getDroppedExp() > 0) {
                killer.giveExp(e.getDroppedExp(), true);
                e.setDroppedExp(0);
            }
        }
    }
}
