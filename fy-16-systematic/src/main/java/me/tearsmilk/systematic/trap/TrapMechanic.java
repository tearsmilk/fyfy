package me.tearsmilk.systematic.trap;

import me.tearsmilk.systematic.api.TrapPlaceEvent;
import me.tearsmilk.systematic.api.Traps;
import me.tearsmilk.systematic.util.Messages;
import me.tearsmilk.systematic.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Traps that stand: putting them up, which blocks they hold, taking them away, and the journal on the disk
 * (traps/journal.yml). Main thread, except the areas of other plugins.
 */
public final class TrapMechanic implements Traps {

    /** Why a trap could not go up; the name in small letters is the key of the text under "use." */
    public enum Refusal { WORLD, AREA, HEIGHT, OVERLAP, CLAIM, ROOM, EVENT, DISK }

    private static final Set<Material> NEVER = EnumSet.of(Material.SEAGRASS, Material.TALL_SEAGRASS, Material.KELP,
            Material.KELP_PLANT, Material.BUBBLE_COLUMN, Material.FIRE, Material.SOUL_FIRE);
    private static final Set<Material> SMALL_PLANTS = EnumSet.of(Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.SWEET_BERRY_BUSH,
            Material.CRIMSON_FUNGUS, Material.WARPED_FUNGUS, Material.NETHER_WART);

    private final Plugin plugin;
    private final Logger log;
    private final File journal;
    private volatile Settings settings;
    private volatile Messages messages;
    private final TrapItem item;
    private final Map<String, Trap> active = new LinkedHashMap<>();
    /** Traps of worlds that are not loaded now: they are taken away when the world comes. */
    private final Map<String, Trap> waiting = new LinkedHashMap<>();
    private final Map<String, BukkitTask> tasks = new HashMap<>();
    /** World name, then block: the trap that holds it. With lock-existing also the blocks that stood on the shell before. */
    private final Map<String, Map<Long, Trap>> locked = new HashMap<>();
    /** Areas of other plugins by their id. */
    private final Map<String, Settings.Area> extra = new ConcurrentHashMap<>();
    private volatile boolean ready;

    public TrapMechanic(Plugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.journal = new File(plugin.getDataFolder(), "traps/journal.yml");
        this.settings = Settings.load(new YamlConfiguration(), new File(plugin.getDataFolder(), "traps"), new ArrayList<>());
        this.messages = new Messages(new YamlConfiguration());
        this.item = new TrapItem(() -> settings, () -> messages);
    }

    /** @param problems gets what is wrong in the config */
    public void load(YamlConfiguration config, YamlConfiguration texts, List<String> problems) {
        settings = Settings.load(config, new File(plugin.getDataFolder(), "traps"), problems);
        messages = new Messages(texts);
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public TrapItem item() {
        return item;
    }

    public void ready(boolean on) {
        ready = on;
    }

    // ---------------------------------------------------------------- up

    /** @return null when it stands now */
    public Refusal tryPlace(Player p) {
        Settings s = settings;
        World w = p.getWorld();
        if (s.disabledIn(w.getName())) {
            return Refusal.WORLD;
        }
        Location at = p.getLocation();
        Shape shape = s.shape();
        int fx = at.getBlockX();
        int fy = at.getBlockY();
        int fz = at.getBlockZ();
        Box box = shape.at(fx, fy, fz);
        if (box.minY() < w.getMinHeight() || box.maxY() >= w.getMaxHeight()) {
            return Refusal.HEIGHT;
        }
        if (!free(w, box)) {
            return Refusal.AREA;
        }
        for (Trap t : active.values()) {
            if (t.world().equals(w.getName()) && t.box().intersects(box)) {
                return Refusal.OVERLAP;
            }
        }
        List<Trap.Placed> placed = new ArrayList<>();
        for (Shape.Cell c : shape.cells()) {
            Block here = w.getBlockAt(fx + c.dx(), fy + c.dy(), fz + c.dz());
            if (fillable(here)) {
                placed.add(new Trap.Placed(here.getX(), here.getY(), here.getZ(), here.getBlockData().getAsString(), c.data()));
            }
        }
        if (placed.isEmpty()) {
            return Refusal.ROOM;
        }
        if (s.claims()) {
            for (Trap.Placed b : placed) {
                if (!Claims.canBuild(p, new Location(w, b.x(), b.y(), b.z()))) {
                    return Refusal.CLAIM;
                }
            }
        }
        TrapPlaceEvent event = new TrapPlaceEvent(p, new Location(w, box.minX(), box.minY(), box.minZ()), new Location(w, box.maxX(), box.maxY(), box.maxZ()));
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return Refusal.EVENT;
        }
        Trap trap = new Trap(UUID.randomUUID().toString().substring(0, 8), w.getName(), p.getUniqueId(), box,
                System.currentTimeMillis() + s.duration() * 1000L, List.copyOf(placed), near(w, placed));
        active.put(trap.id(), trap);
        if (!save()) { // not one block that the journal does not know
            active.remove(trap.id());
            return Refusal.DISK;
        }
        Map<String, BlockData> made = new HashMap<>();
        for (Trap.Placed b : placed) {
            w.getBlockAt(b.x(), b.y(), b.z()).setBlockData(made.computeIfAbsent(b.after(), Bukkit::createBlockData), false);
        }
        Map<Long, Trap> index = locked.computeIfAbsent(w.getName(), k -> new HashMap<>());
        if (s.lockExisting()) {
            for (Shape.Cell c : shape.cells()) {
                index.put(Box.key(fx + c.dx(), fy + c.dy(), fz + c.dz()), trap);
            }
        } else {
            for (Trap.Placed b : placed) {
                index.put(Box.key(b.x(), b.y(), b.z()), trap);
            }
        }
        effect(w, box, s.create());
        tasks.put(trap.id(), Bukkit.getScheduler().runTaskLater(plugin, () -> remove(trap, true), s.duration() * 20L));
        return null;
    }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** The blocks beside the trap's own that have a state: they may change when a neighbour of theirs is updated. */
    private static List<Trap.Near> near(World w, List<Trap.Placed> placed) {
        java.util.Set<Long> mine = new java.util.HashSet<>();
        for (Trap.Placed b : placed) {
            mine.add(Box.key(b.x(), b.y(), b.z()));
        }
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<Trap.Near> out = new ArrayList<>();
        for (Trap.Placed b : placed) {
            for (int[] d : SIDES) {
                int x = b.x() + d[0];
                int y = b.y() + d[1];
                int z = b.z() + d[2];
                long k = Box.key(x, y, z);
                if (mine.contains(k) || !seen.add(k) || y < w.getMinHeight() || y >= w.getMaxHeight()) {
                    continue;
                }
                String data = w.getBlockAt(x, y, z).getBlockData().getAsString();
                if (data.indexOf('[') > 0) {
                    out.add(new Trap.Near(x, y, z, data));
                }
            }
        }
        return List.copyOf(out);
    }

    /** Air and plants: short grass, flowers, saplings, snow in a layer. Never water, fire, a block with contents or anything solid. */
    static boolean fillable(Block b) {
        Material m = b.getType();
        if (m.isAir()) {
            return true;
        }
        if (b.isLiquid() || NEVER.contains(m) || m.isSolid()) {
            return false;
        }
        if (b.getBlockData() instanceof Waterlogged wl && wl.isWaterlogged()) {
            return false;
        }
        boolean plant = Tag.REPLACEABLE.isTagged(m) || Tag.FLOWERS.isTagged(m) || Tag.SMALL_FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m)
                || Tag.CROPS.isTagged(m) || SMALL_PLANTS.contains(m);
        return plant && !(b.getState(false) instanceof TileState);
    }

    // ---------------------------------------------------------------- down

    /** Everything the trap put in goes back to what was there. */
    public void remove(Trap trap, boolean effects) {
        if (active.remove(trap.id()) == null) {
            return;
        }
        BukkitTask task = tasks.remove(trap.id());
        if (task != null) {
            task.cancel();
        }
        Map<Long, Trap> index = locked.get(trap.world());
        if (index != null) {
            index.values().removeIf(t -> t == trap);
        }
        World w = Bukkit.getWorld(trap.world());
        if (w == null) {
            waiting.put(trap.id(), trap);
        } else {
            restore(w, trap);
            if (effects) {
                effect(w, trap.box(), settings.remove());
            }
        }
        save();
    }

    /** Only blocks that are still the trap's own go back: nothing somebody else put there is overwritten. */
    private void restore(World w, Trap trap) {
        int back = 0;
        for (Trap.Placed b : trap.placed()) {
            Block here = w.getBlockAt(b.x(), b.y(), b.z());
            Material mine;
            try {
                mine = Bukkit.createBlockData(b.after()).getMaterial();
            } catch (IllegalArgumentException e) {
                mine = null;
            }
            if (mine != null && here.getType() != mine) {
                continue;
            }
            BlockData before;
            try {
                before = Bukkit.createBlockData(b.before());
            } catch (IllegalArgumentException e) {
                before = Material.AIR.createBlockData();
            }
            here.setBlockData(before, false);
            back++;
        }
        for (Trap.Near n : trap.near()) { // after the trap's own: a fence beside it connects to nothing again
            Block here = w.getBlockAt(n.x(), n.y(), n.z());
            try {
                BlockData before = Bukkit.createBlockData(n.before());
                if (here.getType() == before.getMaterial() && !here.getBlockData().matches(before)) {
                    here.setBlockData(before, false);
                }
            } catch (IllegalArgumentException e) {
                // a block of another version: left as it is
            }
        }
        if (back < trap.placed().size()) {
            log.warning("Trap " + trap.id() + " in " + trap.world() + ": " + (trap.placed().size() - back) + " blocks were no longer the trap's and stay as they are");
        }
    }

    /** At the start: traps the journal still has stood when the server went down. They go at once. */
    public void recover() {
        byte[] content;
        try {
            content = SafeFile.read(journal);
        } catch (IOException e) {
            log.severe("traps/journal.yml could not be read: " + e);
            return;
        }
        if (content == null) {
            return;
        }
        List<String> problems = new ArrayList<>();
        List<Trap> found;
        try {
            found = Journal.read(SafeFile.text(content), problems);
        } catch (InvalidConfigurationException e) {
            log.severe("traps/journal.yml is broken, it is kept beside as journal-broken-*.yml: " + e.getMessage());
            try {
                SafeFile.copy(journal, content, "broken");
            } catch (IOException ignored) {
                // nothing more to do
            }
            found = List.of();
        }
        problems.forEach(x -> log.warning("traps/journal.yml: " + x));
        int done = 0;
        for (Trap t : found) {
            World w = Bukkit.getWorld(t.world());
            if (w == null) {
                waiting.put(t.id(), t);
            } else {
                restore(w, t);
                done++;
            }
        }
        if (done > 0) {
            log.info(done + " trap(s) left from the last run were taken away, the blocks are back");
        }
        if (!waiting.isEmpty()) {
            log.info(waiting.size() + " trap(s) wait for their world to be loaded");
        }
        save();
    }

    /** A world came: its traps that waited go. */
    public void worldLoaded(World w) {
        boolean any = false;
        for (Iterator<Trap> it = waiting.values().iterator(); it.hasNext(); ) {
            Trap t = it.next();
            if (t.world().equals(w.getName())) {
                restore(w, t);
                it.remove();
                any = true;
            }
        }
        if (any) {
            save();
        }
    }

    /** When the plugin stops: every trap goes at once. */
    public void removeAll() {
        for (Trap t : new ArrayList<>(active.values())) {
            remove(t, false);
        }
    }

    private boolean save() {
        Collection<Trap> all = new ArrayList<>(active.values());
        all.addAll(waiting.values());
        try {
            if (all.isEmpty()) {
                if (journal.exists() && !journal.delete()) {
                    SafeFile.write(journal, Journal.write(all));
                }
            } else {
                SafeFile.write(journal, Journal.write(all));
            }
            return true;
        } catch (IOException e) {
            log.severe("traps/journal.yml could not be written: " + e);
            return false;
        }
    }

    private static void effect(World w, Box box, Settings.Effect e) {
        Location c = new Location(w, box.centerX(), box.centerY(), box.centerZ());
        if (e.sound() != null) {
            w.playSound(c, e.sound(), SoundCategory.PLAYERS, e.volume(), e.pitch());
        }
        if (e.particle() != null && e.count() > 0) {
            double r = box.width() / 2.0 - 0.5;
            w.spawnParticle(e.particle(), c, e.count(), r, box.height() / 2.0 - 0.5, r, 0.02);
        }
    }

    // ---------------------------------------------------------------- questions

    /** The trap that holds this block, or null. */
    public Trap lockedBy(Block b) {
        if (active.isEmpty()) {
            return null;
        }
        Map<Long, Trap> index = locked.get(b.getWorld().getName());
        return index == null || index.isEmpty() ? null : index.get(Box.key(b.getX(), b.getY(), b.getZ()));
    }

    /** The trap this place is inside of, or null. */
    public Trap inside(Location at) {
        if (active.isEmpty() || at == null || at.getWorld() == null) {
            return null;
        }
        String w = at.getWorld().getName();
        for (Trap t : active.values()) {
            if (t.world().equals(w) && t.box().inside(at.getX(), at.getY(), at.getZ())) {
                return t;
            }
        }
        return null;
    }

    public int count() {
        return active.size();
    }

    /** Whether no switched off world, spawn, area of the config or area of another plugin is touched by this box. */
    public boolean free(World w, Box box) {
        Settings s = settings;
        if (s.disabledIn(w.getName())) {
            return false;
        }
        int r = s.spawnRadius();
        if (r > 0) {
            Location spawn = w.getSpawnLocation();
            if (box.nearXZ(spawn.getX(), spawn.getZ(), r)) {
                return false;
            }
        }
        for (Settings.Area a : s.areas()) {
            if (a.world().equalsIgnoreCase(w.getName()) && a.box().intersects(box)) {
                return false;
            }
        }
        for (Settings.Area a : extra.values()) {
            if (a.world().equalsIgnoreCase(w.getName()) && a.box().intersects(box)) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- for other plugins

    @Override
    public boolean isReady() {
        return ready;
    }

    @Override
    public boolean isTrap(ItemStack stack) {
        return TrapItem.is(stack);
    }

    @Override
    public ItemStack create(int amount) {
        return item.create(amount);
    }

    @Override
    public boolean canTrapAt(Location at) {
        if (at == null || at.getWorld() == null) {
            return false;
        }
        Settings s = settings;
        return free(at.getWorld(), s.shape().at(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
    }

    @Override
    public void blockArea(String id, World world, int x1, int y1, int z1, int x2, int y2, int z2) {
        extra.put(id, new Settings.Area(id, world.getName(), new Box(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2))));
    }

    @Override
    public void unblockArea(String id) {
        extra.remove(id);
    }

    @Override
    public Map<String, String> blockedAreas() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Settings.Area a : settings.areas()) {
            out.put("config:" + a.name(), a.world() + " " + a.box().text());
        }
        for (Map.Entry<String, Settings.Area> e : extra.entrySet()) {
            out.put(e.getKey(), e.getValue().world() + " " + e.getValue().box().text());
        }
        return out;
    }

    @Override
    public boolean isTrapBlock(Block block) {
        return block != null && lockedBy(block) != null;
    }

    @Override
    public boolean isInsideTrap(Location at) {
        return inside(at) != null;
    }

    @Override
    public boolean place(Player player) {
        return tryPlace(player) == null;
    }
}
