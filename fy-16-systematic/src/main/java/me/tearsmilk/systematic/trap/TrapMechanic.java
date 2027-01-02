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
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

import java.nio.file.Files;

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
    /** Traps taken away whose world has not been saved since: after a crash they would stand again, the journal keeps them. */
    private final Map<String, Trap> unsaved = new LinkedHashMap<>();
    private final Map<String, Structure> snapshots = new HashMap<>();
    /** World name, then block: the trap whose box this block touches from outside. */
    private final Map<String, Map<Long, Trap>> guarded = new HashMap<>();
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
    public Refusal tryPlace(Player p, TrapType type) {
        Settings s = settings;
        World w = p.getWorld();
        if (s.disabledIn(w.getName())) {
            return Refusal.WORLD;
        }
        Location at = p.getLocation();
        Shape shape = type.shape();
        int fx = at.getBlockX();
        int fy = at.getBlockY();
        int fz = at.getBlockZ();
        boolean carve = type.carve();
        Box box = carve ? shape.frameAt(fx, fy, fz) : shape.at(fx, fy, fz);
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
        List<long[]> lockedCells = new ArrayList<>();
        if (carve) {
            Map<Long, String> want = shape.byPlace();
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        lockedCells.add(new long[] {x, y, z});
                        Block here = w.getBlockAt(x, y, z);
                        if (s.neverReplace(here.getType())) {
                            continue;
                        }
                        String after = want.getOrDefault(Box.key(x - fx, y - fy, z - fz), "minecraft:air");
                        String before = here.getBlockData().getAsString();
                        if (!before.equals(after)) {
                            placed.add(new Trap.Placed(x, y, z, before, after));
                        }
                    }
                }
            }
        } else {
            for (Shape.Cell c : shape.cells()) {
                Block here = w.getBlockAt(fx + c.dx(), fy + c.dy(), fz + c.dz());
                if (fillable(here)) {
                    placed.add(new Trap.Placed(here.getX(), here.getY(), here.getZ(), here.getBlockData().getAsString(), c.data()));
                    lockedCells.add(new long[] {here.getX(), here.getY(), here.getZ()});
                } else if (s.lockExisting()) {
                    lockedCells.add(new long[] {here.getX(), here.getY(), here.getZ()});
                }
            }
        }
        if (placed.isEmpty()) {
            return Refusal.ROOM;
        }
        if (s.claims()) { // every block it would change or hold
            for (long[] b : lockedCells) {
                if (!Claims.canBuild(p, new Location(w, b[0], b[1], b[2]))) {
                    return Refusal.CLAIM;
                }
            }
        }
        TrapPlaceEvent event = new TrapPlaceEvent(p, new Location(w, box.minX(), box.minY(), box.minZ()), new Location(w, box.maxX(), box.maxY(), box.maxZ()));
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return Refusal.EVENT;
        }
        Trap trap = new Trap(UUID.randomUUID().toString().substring(0, 8), type.id(), w.getName(), p.getUniqueId(), box,
                System.currentTimeMillis() + type.duration() * 1000L, List.copyOf(placed), carve);
        if (carve) { // everything that stands there, with the contents of chests, on the disk before one block changes
            try {
                Structure snap = Bukkit.getStructureManager().createStructure();
                snap.fill(new Location(w, box.minX(), box.minY(), box.minZ()), new BlockVector(box.width(), box.height(), box.maxZ() - box.minZ() + 1), false);
                File f = snapshot(trap.id());
                Files.createDirectories(f.getParentFile().toPath());
                Bukkit.getStructureManager().saveStructure(f, snap);
                snapshots.put(trap.id(), snap);
            } catch (IOException | RuntimeException e) {
                log.severe("traps/snapshots: the place of a trap could not be saved, the trap does not go up: " + e);
                return Refusal.DISK;
            }
        }
        active.put(trap.id(), trap);
        if (!save()) { // not one block that the journal does not know
            active.remove(trap.id());
            forget(trap);
            return Refusal.DISK;
        }
        Map<Long, Trap> index = locked.computeIfAbsent(w.getName(), k -> new HashMap<>());
        for (long[] b : lockedCells) {
            index.put(Box.key((int) b[0], (int) b[1], (int) b[2]), trap);
        }
        guard(w, trap, true);
        Map<String, BlockData> made = new HashMap<>();
        List<Trap.Placed> order = new ArrayList<>(placed);
        order.sort((a, b) -> Integer.compare(b.y(), a.y())); // from the top: nothing above loses its hold first
        for (Trap.Placed b : order) {
            Block here = w.getBlockAt(b.x(), b.y(), b.z());
            empty(here);
            here.setBlockData(made.computeIfAbsent(b.after(), Bukkit::createBlockData), false);
        }
        pushIn(w, box);
        effect(w, box, s.create());
        tasks.put(trap.id(), Bukkit.getScheduler().runTaskLater(plugin, () -> remove(trap, true), type.duration() * 20L));
        return null;
    }

    /** A chest or the like that is taken away for the time: its things are in the snapshot, nothing falls out. Only this half of a double chest. */
    private static void empty(Block b) {
        org.bukkit.block.BlockState st = b.getState(false);
        if (st instanceof org.bukkit.block.Chest chest) {
            chest.getBlockInventory().clear();
        } else if (st instanceof org.bukkit.inventory.BlockInventoryHolder h) {
            h.getInventory().clear();
        }
    }

    /** Whoever stands where a wall goes is put into the room, so that nobody is sealed into the blocks. */
    private static void pushIn(World w, Box box) {
        if (box.width() < 3 || box.height() < 3) {
            return;
        }
        org.bukkit.util.BoundingBox area = new org.bukkit.util.BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1);
        for (org.bukkit.entity.Entity e : w.getNearbyEntities(area)) {
            if (!(e instanceof org.bukkit.entity.LivingEntity)) {
                continue; // frames, paintings, stands stay where they are
            }
            Location l = e.getLocation();
            if (box.inside(l.getX(), l.getY(), l.getZ())) {
                continue;
            }
            Location to = l.clone();
            to.setX(Math.clamp(l.getX(), box.minX() + 1.5, box.maxX() - 0.5));
            to.setZ(Math.clamp(l.getZ(), box.minZ() + 1.5, box.maxZ() - 0.5));
            to.setY(Math.clamp(l.getY(), box.minY() + 1, Math.max(box.minY() + 1, box.maxY() - 2)));
            e.teleport(to, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }

    /** After a trap: whoever is now inside a block goes up to the first place where he can stand. */
    private static void rescue(World w, Box box) {
        org.bukkit.util.BoundingBox area = new org.bukkit.util.BoundingBox(box.minX() - 1, box.minY() - 1, box.minZ() - 1, box.maxX() + 2, box.maxY() + 2, box.maxZ() + 2);
        for (org.bukkit.entity.Entity e : w.getNearbyEntities(area)) {
            if (!(e instanceof org.bukkit.entity.LivingEntity)) {
                continue;
            }
            Location l = e.getLocation();
            Block feet = l.getBlock();
            Block head = feet.getRelative(0, 1, 0);
            if (!feet.isPassable() || !head.isPassable()) {
                Location up = surface(l);
                if (up != null) {
                    e.teleport(up, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
                }
            }
        }
    }

    /** The first place to stand above the highest block straight over this place, the way he looks kept. Null when there is none. */
    public static Location surface(Location at) {
        return surface(at, Integer.MIN_VALUE);
    }

    /**
     * @param above not lower than this (over the roof of a trap). When the block under that place is open (a hole in
     *              the roof), the places around it are tried.
     */
    public static Location surface(Location at, int above) {
        World w = at.getWorld();
        int bx = at.getBlockX();
        int bz = at.getBlockZ();
        int[][] around = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : around) {
            int x = bx + d[0];
            int z = bz + d[1];
            for (int y = Math.max(w.getHighestBlockYAt(x, z) + 1, Math.max(above, w.getMinHeight() + 1)); y < w.getMaxHeight() - 1; y++) {
                if (!w.getBlockAt(x, y - 1, z).isPassable() && w.getBlockAt(x, y, z).isPassable() && w.getBlockAt(x, y + 1, z).isPassable()) {
                    Location out = at.clone();
                    out.set(x + 0.5, y, z + 0.5);
                    return out;
                }
                if (y > Math.max(w.getHighestBlockYAt(x, z) + 1, above) + 3) {
                    break; // open air over it: the next place around
                }
            }
        }
        return null;
    }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** The blocks around the box: no updates reach them while the trap stands (a fence does not join it, sand above does not fall in). */
    private void guard(World w, Trap trap, boolean on) {
        Map<Long, Trap> g = guarded.computeIfAbsent(w.getName(), k -> new HashMap<>());
        Box b = trap.box();
        for (int x = b.minX() - 1; x <= b.maxX() + 1; x++) {
            for (int y = b.minY() - 1; y <= b.maxY() + 1; y++) {
                for (int z = b.minZ() - 1; z <= b.maxZ() + 1; z++) {
                    if (b.contains(x, y, z)) {
                        continue;
                    }
                    int out = (x < b.minX() || x > b.maxX() ? 1 : 0) + (y < b.minY() || y > b.maxY() ? 1 : 0) + (z < b.minZ() || z > b.maxZ() ? 1 : 0);
                    if (out != 1) {
                        continue; // edges and corners touch no block of the box
                    }
                    long k = Box.key(x, y, z);
                    if (on) {
                        g.put(k, trap);
                    } else {
                        g.remove(k, trap);
                    }
                }
            }
        }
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

    private File snapshot(String id) {
        return new File(plugin.getDataFolder(), "traps/snapshots/" + id + ".nbt");
    }

    /** The snapshot goes. */
    private void forget(Trap trap) {
        snapshots.remove(trap.id());
        File f = snapshot(trap.id());
        if (f.exists() && !f.delete()) {
            log.warning("traps/snapshots/" + f.getName() + " could not be deleted");
        }
    }

    /** Everything the trap put in goes back to what was there. The journal keeps it until the world is saved. */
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
            guard(w, trap, false);
            restore(w, trap);
            rescue(w, trap.box());
            if (effects) {
                effect(w, trap.box(), settings.remove());
            }
            unsaved.put(trap.id(), trap);
        }
        save();
    }

    /**
     * Back to what was there. Only what is still the trap's own: after a crash it may have been back already (the world
     * was saved after it), then nothing is done again.
     */
    /** @return whether anything was put back */
    private boolean restore(World w, Trap trap) {
        if (trap.carve()) {
            int still = 0;
            for (Trap.Placed b : trap.placed()) {
                if (w.getBlockAt(b.x(), b.y(), b.z()).getBlockData().getAsString().equals(b.after())) {
                    still++;
                }
            }
            if (still * 2 < trap.placed().size()) {
                return false; // it is back already
            }
            Structure snap = snapshots.get(trap.id());
            try {
                if (snap == null) {
                    snap = Bukkit.getStructureManager().loadStructure(snapshot(trap.id()));
                }
                for (Trap.Placed b : trap.placed()) { // first the trap's own blocks go, so that nothing of them is left anywhere
                    w.getBlockAt(b.x(), b.y(), b.z()).setType(Material.AIR, false);
                }
                snap.place(new Location(w, trap.box().minX(), trap.box().minY(), trap.box().minZ()), false, StructureRotation.NONE, Mirror.NONE, 0, 1f, new java.util.Random(1));
                return true;
            } catch (IOException | RuntimeException e) {
                log.severe("Trap " + trap.id() + ": its snapshot cannot be read (" + e + "), the blocks go back one by one, things in chests of the box are lost");
            }
        }
        int back = 0;
        for (Trap.Placed b : trap.placed()) {
            Block here = w.getBlockAt(b.x(), b.y(), b.z());
            String now = here.getBlockData().getAsString();
            Material mine;
            try {
                mine = Bukkit.createBlockData(b.after()).getMaterial();
            } catch (IllegalArgumentException e) {
                mine = null;
            }
            if (mine != null && here.getType() != mine || trap.carve() && !now.equals(b.after())) {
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
        if (back < trap.placed().size() && !trap.carve()) {
            log.fine("Trap " + trap.id() + ": " + (trap.placed().size() - back) + " blocks were no longer the trap's and stay as they are");
        }
        return back > 0;
    }

    /** A world was saved: the traps taken away in it are on the disk as they are now, the journal forgets them. */
    public void worldSaved(World w) {
        boolean any = false;
        for (Iterator<Trap> it = unsaved.values().iterator(); it.hasNext(); ) {
            Trap t = it.next();
            if (t.world().equals(w.getName())) {
                it.remove();
                forget(t);
                any = true;
            }
        }
        if (any) {
            save();
        }
    }

    /** At the start: traps the journal still has. Those that stood go at once; those already gone are left alone. */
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
                if (restore(w, t)) {
                    rescue(w, t.box());
                    done++;
                }
                unsaved.put(t.id(), t);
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
                unsaved.put(t.id(), t);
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
        all.addAll(unsaved.values());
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

    /** Sound and particles at a place. */
    static void effect(World w, Location c, Settings.Effect e) {
        if (e.sound() != null) {
            w.playSound(c, e.sound(), SoundCategory.PLAYERS, e.volume(), e.pitch());
        }
        if (e.particle() != null && e.count() > 0) {
            w.spawnParticle(e.particle(), c.clone().add(0, 1, 0), e.count(), 0.4, 0.6, 0.4, 0.05);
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

    /** The trap whose box this block touches from outside, or null. */
    public Trap guardedBy(Block b) {
        if (active.isEmpty()) {
            return null;
        }
        Map<Long, Trap> g = guarded.get(b.getWorld().getName());
        return g == null || g.isEmpty() ? null : g.get(Box.key(b.getX(), b.getY(), b.getZ()));
    }

    /** The standing trap whose box has this block, or null. */
    public Trap boxOf(Location at) {
        if (active.isEmpty() || at == null || at.getWorld() == null) {
            return null;
        }
        String w = at.getWorld().getName();
        for (Trap t : active.values()) {
            if (t.world().equals(w) && t.box().contains(at.getBlockX(), at.getBlockY(), at.getBlockZ())) {
                return t;
            }
        }
        return null;
    }

    public boolean anyActive() {
        return !active.isEmpty();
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
        return item.create(settings.first(), amount);
    }

    @Override
    public boolean canTrapAt(Location at) {
        if (at == null || at.getWorld() == null) {
            return false;
        }
        Settings s = settings;
        return free(at.getWorld(), s.first().shape().at(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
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
        return tryPlace(player, settings.first()) == null;
    }

    @Override
    public boolean place(Player player, String type) {
        TrapType t = settings.type(type);
        return t != null && tryPlace(player, t) == null;
    }

    @Override
    public java.util.List<String> types() {
        return settings.types().stream().map(TrapType::id).toList();
    }

    @Override
    public ItemStack create(String type, int amount) {
        TrapType t = settings.type(type);
        if (t == null) {
            throw new IllegalArgumentException("no trap " + type + " in traps/config.yml");
        }
        return item.create(t, amount);
    }

    @Override
    public ItemStack createEscape(int amount) {
        return item.createEscape(amount);
    }

    @Override
    public boolean isEscapeItem(ItemStack stack) {
        return TrapItem.isEscape(stack);
    }

    @Override
    public String trapType(ItemStack stack) {
        TrapType t = item.type(stack);
        return t == null ? null : t.id();
    }
}
