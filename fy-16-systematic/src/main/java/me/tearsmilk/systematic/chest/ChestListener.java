package me.tearsmilk.systematic.chest;

import me.tearsmilk.systematic.SystematicPlugin;
import me.tearsmilk.systematic.pebble.Pebble;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

import java.util.ArrayList;
import java.util.List;

/** Placing, breaking and blowing up special chests, and what lies in them. */
public final class ChestListener implements Listener {

    private static final BlockFace[] ROUND = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private final SystematicPlugin plugin;
    private final SpecialChest chest;
    private final ChestBook book;

    public ChestListener(SystematicPlugin plugin, SpecialChest chest, ChestBook book) {
        this.plugin = plugin;
        this.chest = chest;
        this.book = book;
    }

    private static ChestBook.Spot spot(Block b) {
        return new ChestBook.Spot(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    private static int count(Inventory inv) {
        int n = 0;
        for (ItemStack item : inv.getContents()) {
            n += Pebble.is(item) ? item.getAmount() : 0;
        }
        return n;
    }

    private void say(Player p, String path, String... values) {
        plugin.messages().send(p, path, values);
    }

    // ---------------------------------------------------------------- placing

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block at = e.getBlockPlaced();
        if (!at.getType().name().endsWith("COPPER_CHEST")) {
            return;
        }
        if (!SpecialChest.is(e.getItemInHand())) {
            plugin.sched().globalLater(() -> alone(at), 1); // it may have joined one of ours
            return;
        }
        if (!plugin.pebbles().isReady() || !may(e.getPlayer(), at.getLocation())) {
            e.setCancelled(true);
            return;
        }
        Player p = e.getPlayer();
        placed(at, p);
        plugin.sched().globalLater(() -> placed(at, p), 1); // the game may still have written into it
    }

    private void placed(Block at, Player p) {
        if (at.getState(false) instanceof Chest c) {
            if (!SpecialChest.is(c)) {
                SpecialChest.mark(c, p);
            }
            title(c);
            book.put(spot(at), SpecialChest.entry(c, count(c.getBlockInventory())));
            alone(at);
        }
    }

    /** The text at the top of its window: plain grey, not the coloured name of the item. */
    private void title(Chest c) {
        net.kyori.adventure.text.Component name = me.tearsmilk.systematic.pebble.Pebble.component(plugin.messages().raw("chest.title", "&#7F7F7FШтуковинный сундук"));
        if (!name.equals(c.customName())) {
            c.customName(name);
        }
    }

    /** Two halves would be one chest, and the other half may be a plain one. */
    private void alone(Block at) {
        if (!(at.getBlockData() instanceof org.bukkit.block.data.type.Chest data) || data.getType() == org.bukkit.block.data.type.Chest.Type.SINGLE) {
            return;
        }
        for (BlockFace face : ROUND) {
            Block other = at.getRelative(face);
            if (other.getBlockData() instanceof org.bukkit.block.data.type.Chest o && o.getType() != org.bukkit.block.data.type.Chest.Type.SINGLE && o.getFacing() == data.getFacing()
                    && o.getType() != data.getType() && (SpecialChest.is(at.getState(false)) || SpecialChest.is(other.getState(false)))) {
                o.setType(org.bukkit.block.data.type.Chest.Type.SINGLE);
                other.setBlockData(o, false);
                data.setType(org.bukkit.block.data.type.Chest.Type.SINGLE);
                at.setBlockData(data, false);
                return;
            }
        }
    }

    /** He is told why not. */
    private boolean may(Player p, Location at) {
        var settings = plugin.pebbles().settings();
        World.Environment where = at.getWorld().getEnvironment();
        if (where == World.Environment.NETHER || where == World.Environment.THE_END) {
            say(p, "chest.world");
            return false;
        }
        int least = settings.getInt("chest.min-y", -50);
        if (at.getBlockY() < least) {
            say(p, "chest.deep", "count", String.valueOf(least));
            return false;
        }
        Claims.Box claim = Claims.at(at);
        String world = at.getWorld().getName();
        if (claim != null) {
            int most = settings.getInt("chest.per-region", 8);
            if (book.inside(world, claim.min(), claim.max()) >= most) {
                say(p, "chest.region", "count", String.valueOf(most), "region", claim.name());
                return false;
            }
            return true;
        }
        int most = settings.getInt("chest.per-area", 8);
        int chunks = Math.max(0, settings.getInt("chest.area-chunks", 3));
        int x = at.getBlockX() >> 4;
        int z = at.getBlockZ() >> 4;
        if (book.inside(world, new int[] {x - chunks << 4, Integer.MIN_VALUE, z - chunks << 4}, new int[] {(x + chunks << 4) + 15, Integer.MAX_VALUE, (z + chunks << 4) + 15}) >= most) {
            say(p, "chest.area", "count", String.valueOf(most));
            return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- it goes away

    /**
     * The game drops a plain copper chest, or with a bare hand nothing at all: the special one falls instead. What was in it
     * falls out as always.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!SpecialChest.is(b.getState(false))) {
            return;
        }
        book.remove(spot(b));
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) {
            return;
        }
        broken = b.getLocation();
        plugin.sched().globalLater(() -> {
            if (broken != null && broken.equals(b.getLocation())) { // no drops at all
                broken = null;
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), chest.create());
            }
        }, 1);
    }

    /** Between the two events of one break. */
    private Location broken;

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        if (broken == null || !broken.equals(e.getBlock().getLocation())) {
            return;
        }
        for (Item item : e.getItems()) { // one of the same kind that was inside is as good
            ItemStack stack = item.getItemStack();
            if (stack.getType() == e.getBlockState().getType() && stack.getAmount() == 1 && !SpecialChest.is(stack)) {
                item.setItemStack(chest.create());
                broken = null;
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        explode(e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent e) {
        explode(e.blockList());
    }

    /** The game would forget the mark. All that is in it falls out, nothing is lost. */
    private void explode(List<Block> blocks) {
        for (Block b : new ArrayList<>(blocks)) {
            if (b.getState(false) instanceof Chest c && SpecialChest.is(c)) {
                blocks.remove(b);
                List<ItemStack> all = new ArrayList<>(List.of(chest.create()));
                for (ItemStack item : c.getBlockInventory().getContents()) {
                    if (item != null) {
                        all.add(item.clone());
                    }
                }
                c.getBlockInventory().clear();
                book.remove(spot(b));
                b.setType(Material.AIR);
                Location middle = b.getLocation().add(0.5, 0.5, 0.5);
                plugin.sched().globalLater(() -> all.forEach(i -> middle.getWorld().dropItemNaturally(middle, i)), 1); // not into the same explosion
            }
        }
    }

    /** A wither eats blocks. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEaten(EntityChangeBlockEvent e) {
        if (SpecialChest.is(e.getBlock().getState(false))) {
            e.setCancelled(true);
        }
    }

    /** An axe would scrape it, honeycomb would wax it: then it looks like another one. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTool(PlayerInteractEvent e) {
        if (e.getClickedBlock() != null && e.getItem() != null && (e.getItem().getType().name().endsWith("_AXE") || e.getItem().getType() == Material.HONEYCOMB)
                && SpecialChest.is(e.getClickedBlock().getState(false))) {
            e.setUseItemInHand(Event.Result.DENY);
        }
    }

    // ---------------------------------------------------------------- what is in it

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof Chest c && SpecialChest.is(c)) {
            seen(c);
        }
    }

    /** Also one the list does not know: the block is right. */
    private void seen(Chest c) {
        ChestBook.Spot at = spot(c.getBlock());
        ChestBook.Entry known = book.get(at);
        int n = count(c.getBlockInventory());
        book.put(at, known == null ? SpecialChest.entry(c, n) : new ChestBook.Entry(known.owner(), known.name(), n));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunk(ChunkLoadEvent e) {
        if (!e.isNewChunk()) {
            check(e.getChunk());
        }
    }

    /** The list against the blocks: the server may have died between two saves, or somebody has used other tools. */
    private void check(Chunk chunk) {
        List<ChestBook.Spot> left = new ArrayList<>(book.chunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ()));
        for (BlockState s : chunk.getTileEntities(b -> b.getType().name().endsWith("COPPER_CHEST"), false)) {
            if (s instanceof Chest c && SpecialChest.is(c)) {
                title(c);
                seen(c);
                left.remove(spot(c.getBlock()));
            }
        }
        left.forEach(book::remove);
    }

    public void checkAll() {
        Bukkit.getWorlds().forEach(w -> {
            for (Chunk c : w.getLoadedChunks()) {
                check(c);
            }
        });
    }

    // ---------------------------------------------------------------- the recipe

    /** Pebbles are for this recipe only: a head would also do for a firework star. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent e) {
        Recipe r = e.getRecipe();
        if (r instanceof Keyed k && k.getKey().equals(SpecialChest.RECIPE)) {
            if (!plugin.pebbles().isReady()) {
                e.getInventory().setResult(null);
            }
            return;
        }
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (Pebble.is(item)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(SpecialChest.RECIPE);
    }
}
