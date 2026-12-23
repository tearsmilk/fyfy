package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.event.Place;
import me.tearsmilk.eventyfy.util.BlockNames;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/** One planned mountain. Methods on the region thread of the place unless said otherwise. */
public final class Mountain {

    private enum State { PLANNED, CHECKING, SAVING, RISING, STANDING, SINKING, GONE }

    /** Blocks around the mountain and its foot that are guarded too: fire reaches so far. */
    static final int MARGIN = 4;
    private static final int CHUNKS_PER_TICK = 2;

    private final EventyFyPlugin plugin;
    private final Mountains owner;
    final Place place;
    final Plan plan;
    final LandJournal land;
    private final File file;
    private final BlockData[] hot;
    private final BlockData[] cold;
    private final BlockData[] originals;
    private final Map<Long, Integer> cells = new HashMap<>();
    private final Map<Integer, BlockData> painted = new HashMap<>();
    /** Ground of every column at this moment, relative to the place: what is over the heads does not count. Read by any thread. */
    private final int[] now;
    /** Highest block of the dome over every column, NO_GROUND where there is none. */
    private final int[] roof;

    private volatile State state = State.PLANNED;
    /** Cells before this one are in the world. */
    private int cursor;
    private boolean lit = true;
    private int[] repaint = new int[0];
    private int repainted;
    private long age;
    private int ticks;
    private long began;
    private float from;
    private Runnable done;
    private Runnable timer;
    private List<Long> toCheck = Collections.emptyList();
    private volatile boolean saved;
    private volatile double progress;
    private volatile long quietUntil;

    Mountain(EventyFyPlugin plugin, Mountains owner, Place place, Plan plan, TerrainSpec spec, LandJournal land, File file, long seed) {
        this.plugin = plugin;
        this.owner = owner;
        this.place = place;
        this.plan = plan;
        this.land = land;
        this.file = file;
        this.now = plan.ground.clone();
        this.roof = new int[now.length];
        Arrays.fill(roof, Land.NO_GROUND);
        this.hot = new BlockData[plan.count];
        this.cold = new BlockData[plan.count];
        this.originals = new BlockData[plan.count];
        Map<String, BlockData> known = new HashMap<>();
        Map<String, BlockData> states = new HashMap<>();
        Noise noise = new Noise(seed + 5);
        for (int i = 0; i < plan.count; i++) {
            hot[i] = known.computeIfAbsent(plan.palette.get(plan.block[i]), Mountain::block);
            Role role = Role.values()[plan.role[i]];
            Mix after = spec.cold(role);
            cold[i] = after == null ? hot[i] : known.computeIfAbsent(after.pick(noise.white(plan.x[i], plan.y[i], plan.z[i])), Mountain::block);
            originals[i] = states.computeIfAbsent(land.states.get(land.original[i]), BlockNames::data);
            cells.put(LandScan.key(plan.x[i], plan.y[i], plan.z[i]), i);
            if (role == Role.GLASS || role == Role.FRAME) {
                int c = plan.column(plan.x[i], plan.z[i]);
                roof[c] = Math.max(roof[c], plan.y[i]);
            }
        }
    }

    /** @param names "A|B", each with a state if needed: "SNOW[layers=3]" */
    private static BlockData block(String names) {
        BlockData data = known(names);
        return data == null ? Material.STONE.createBlockData() : data;
    }

    private static BlockData known(String names) {
        for (String name : names == null ? new String[0] : names.split("\\|")) {
            int state = name.indexOf('[');
            Material m = Material.matchMaterial((state < 0 ? name : name.substring(0, state)).trim());
            if (m == null || !m.isBlock()) {
                continue;
            }
            BlockData data = state < 0 ? null : BlockNames.data(name.trim().toLowerCase(Locale.ROOT));
            data = data == null ? m.createBlockData() : data;
            if (data instanceof Leaves) {
                ((Leaves) data).setPersistent(true);
            }
            return data;
        }
        return null;
    }

    // ---- moving ----------------------------------------------------------------------

    /** Rises layer by layer in about so many ticks. done on the region thread; never called when sink() or shutdown came first. */
    public void grow(int ticks, Runnable done) {
        if (state != State.PLANNED) {
            return;
        }
        this.ticks = Math.max(1, ticks);
        this.done = done;
        this.began = 0;
        toCheck = new ArrayList<>(land.chunks.keySet());
        quiet();
        state = State.CHECKING;
        start();
    }

    /** Any moment after prepare, also before or during grow(): down again, the land exactly back. done on the region thread. */
    public void sink(int ticks, Runnable done) {
        this.done = done;
        painted.clear();
        repaint = new int[0];
        repainted = 0;
        if (state == State.PLANNED || state == State.GONE) {
            if (state == State.PLANNED) {
                state = State.GONE;
                owner.untouched(this);
            }
            stop();
            plugin.sched().regionLater(place.at(0), done, 1L);
            return;
        }
        this.ticks = Math.max(1, ticks);
        this.from = cursor == 0 ? 0 : plan.when[cursor - 1];
        this.began = age;
        quiet();
        state = State.SINKING;
        start();
    }

    private void start() {
        if (timer == null) {
            timer = plugin.sched().regionTimer(place.at(0), this::tick);
        }
    }

    private void stop() {
        if (timer != null) {
            timer.run();
            timer = null;
        }
    }

    private void tick() {
        age++;
        try {
            step();
        } catch (RuntimeException | LinkageError e) {
            stop();
            plugin.trouble("Mountain " + land.id, e); // the marks stay: the land comes back at the next start
        }
    }

    private void step() {
        int budget = Math.max(20, plugin.getConfig().getInt("mountain.blocks-per-tick", 300));
        switch (state) {
            case CHECKING:
                check();
                break;
            case SAVING:
                if (saved) {
                    began = age;
                    state = State.RISING;
                }
                break;
            case RISING: {
                double p = Math.min(1, (age - began) / (double) ticks);
                int first = cursor;
                while (cursor < plan.count && cursor - first < budget && plan.when[cursor] <= p) {
                    show(cursor);
                    raise(cursor);
                    cursor++;
                }
                progress = cursor == plan.count ? 1 : Math.min(p, plan.when[cursor]);
                quiet();
                free(true);
                if (cursor == plan.count) {
                    state = State.STANDING;
                    finish();
                }
                break;
            }
            case STANDING:
                freshen(budget);
                break;
            case SINKING: {
                double p = from * (1 - Math.min(1, (age - began) / (double) ticks));
                int first = cursor;
                while (cursor > 0 && first - cursor < budget && (plan.when[cursor - 1] >= p || p <= 0)) {
                    cursor--;
                    restore(cursor);
                    lower(cursor);
                }
                progress = from <= 0 ? 1 : 1 - (cursor == 0 ? 0 : plan.when[cursor - 1]) / from;
                quiet();
                free(false);
                if (cursor == 0) {
                    gone();
                    stop();
                    finish();
                }
                break;
            }
            default:
                stop();
        }
        if (age % 20 == 0 && state != State.GONE) {
            owner.travellers().mark(this);
        }
    }

    private void finish() {
        Runnable r = done;
        done = null;
        if (r != null) {
            r.run();
        }
    }

    private Chunk chunk(long key) {
        return place.world.getChunkAt(LandJournal.chunkX(key), LandJournal.chunkZ(key));
    }

    /**
     * Minutes may have passed since the plan was made: compare every block with it and correct the journal where the
     * land is different now. The chunks get their marks here, before the first block changes.
     */
    private void check() {
        boolean different = false;
        for (int n = 0; n < CHUNKS_PER_TICK && !toCheck.isEmpty(); n++) {
            long key = toCheck.remove(toCheck.size() - 1);
            if (owner.crater(chunk(key))) { // a meteor came first: nothing changes in the world and the service gives up after a while
                plugin.getLogger().warning("A meteor has fallen where " + land.id + " should rise. It does not rise, the crater is put back first.");
                toCheck = new ArrayList<>();
                state = State.SAVING;
                return;
            }
            for (int i : land.chunks.get(key)) {
                Block b = at(i);
                BlockData data = b.getBlockData();
                if (data.equals(originals[i])) {
                    continue;
                }
                different = true;
                BlockState s = b.getState();
                if (s instanceof TileState) {
                    land.original[i] = LandJournal.SKIP;
                    originals[i] = null;
                    continue;
                }
                String text = data.getAsString();
                int index = land.states.indexOf(text);
                if (index < 0) {
                    index = land.states.size();
                    land.states.add(text);
                }
                land.original[i] = (char) index;
                originals[i] = data;
            }
            owner.mark(chunk(key), land.id);
        }
        corrected |= different;
        if (toCheck.isEmpty()) {
            state = State.SAVING;
            if (!corrected) {
                saved = true;
                return;
            }
            plugin.io(() -> {
                try {
                    land.save(file);
                    saved = true;
                } catch (IOException e) {
                    // nothing has changed in the world and nothing will: the service gives up after a while
                    plugin.getLogger().log(Level.SEVERE, "Could not write " + file + ", the mountain does not grow", e);
                }
            });
        }
    }

    private boolean corrected;

    private Block at(int i) {
        return place.world.getBlockAt(place.x + plan.x[i], place.y + plan.y[i], place.z + plan.z[i]);
    }

    private void show(int i) {
        if (originals[i] != null) {
            BlockData paint = painted.get(i);
            at(i).setBlockData(paint != null ? paint : lit ? hot[i] : cold[i], false);
        }
    }

    private void restore(int i) {
        if (originals[i] != null) {
            at(i).setBlockData(originals[i], false); // no physics: exactly as it was
        }
    }

    private void raise(int i) {
        int c = plan.column(plan.x[i], plan.z[i]);
        if (ground(Role.values()[plan.role[i]]) && plan.y[i] > now[c]) {
            now[c] = plan.y[i];
        }
    }

    /** Part of the hill or the mountain itself, one can be put on it. */
    private static boolean ground(Role role) {
        return !role.overhead() && role != Role.CLEAR && role != Role.GIFT && role != Role.SNOW && role != Role.DECOR;
    }

    private void lower(int i) {
        int c = plan.column(plan.x[i], plan.z[i]);
        if (plan.y[i] == now[c] && plan.y[i] > plan.ground[c]) {
            now[c] = plan.y[i] - 1;
        }
    }

    /** All land is back: the marks go, the file stays until a later start has seen the clean chunks. */
    private void gone() {
        for (long key : land.chunks.keySet()) {
            owner.unmark(chunk(key), land.id);
        }
        state = State.GONE;
        owner.restored(this);
    }

    /** At once and whole, on the main thread of a server without regions: it stops, or the world is unloaded. */
    void restoreNow() {
        if (state == State.GONE) {
            return;
        }
        stop();
        if (state == State.PLANNED) {
            state = State.GONE;
            owner.untouched(this);
            return;
        }
        quiet();
        while (cursor > 0) {
            cursor--;
            restore(cursor);
            lower(cursor);
        }
        gone();
        for (Entity e : nearby(0)) {
            if (e instanceof LivingEntity && !(e instanceof ArmorStand)) {
                Location to = Travellers.safe(e.getLocation(), e);
                if (to != null) {
                    e.leaveVehicle();
                    e.teleport(to);
                    e.setFallDistance(0);
                }
            }
        }
    }

    // ---- those who stand here --------------------------------------------------------

    private void quiet() {
        quietUntil = System.currentTimeMillis() + 8000;
    }

    /** While the mountain moves, and some seconds later, nobody is hurt by falling or by being inside a block. Any thread. */
    boolean moving(Location l) {
        return System.currentTimeMillis() < quietUntil && place.world.equals(l.getWorld()) && around(l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    private Collection<Entity> nearby(int more) {
        double r = plan.reach + 1.5 + more;
        double up = (plan.maxY - plan.minY) / 2.0 + 4;
        return place.world.getNearbyEntities(place.at((plan.maxY + plan.minY) / 2.0), r, up, r);
    }

    Collection<Entity> visitors() {
        return nearby(12);
    }

    /** Nobody stays inside the blocks that have just come, and the lake does not open under anybody's feet. */
    private void free(boolean rising) {
        for (Entity e : nearby(0)) {
            if (!(e instanceof LivingEntity) || e instanceof ArmorStand || e.isDead()
                    || e instanceof Player && ((Player) e).getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                continue;
            }
            Location at = e.getLocation();
            int dx = at.getBlockX() - place.x;
            int dz = at.getBlockZ() - place.z;
            if (Math.abs(dx) > plan.reach || Math.abs(dz) > plan.reach) {
                continue;
            }
            int c = plan.column(dx, dz);
            boolean lake = rising && plan.lava[c] != Land.NO_GROUND && at.getY() < place.y + now[c] + 1.6;
            boolean buried = !at.getBlock().isPassable() && !Travellers.onSlab(at) || !((LivingEntity) e).getEyeLocation().getBlock().isPassable();
            boolean pinched = !lake && Travellers.pinched(e);
            if (!lake && !buried && !pinched) {
                continue;
            }
            Location to = lake ? besideLake(at, dx, dz) : up(pinched ? Travellers.middle(at) : at);
            if (to != null) {
                to = settle(to);
                e.leaveVehicle();
                e.eject();
                e.setFallDistance(0);
                Compat.teleport(e, to);
            }
        }
    }

    private Location up(Location at) {
        int top = Math.min(place.world.getMaxHeight() - 2, place.y + plan.maxY + 40);
        for (int y = at.getBlockY(); y <= top; y++) {
            if (room(at.getBlockX(), y, at.getBlockZ())) {
                Location to = at.clone();
                to.setY(y);
                return to;
            }
        }
        return null;
    }

    private boolean room(int x, int y, int z) {
        Block feet = place.world.getBlockAt(x, y, z);
        Block head = place.world.getBlockAt(x, y + 1, z);
        return feet.isPassable() && head.isPassable() && feet.getType() != Material.LAVA && head.getType() != Material.LAVA;
    }

    /** Where somebody is really put who should come here: not on lava, not on the glass and not in the branches. Region thread. */
    Location settle(Location feet) {
        Integer below = cells.get(LandScan.key(feet.getBlockX() - place.x, feet.getBlockY() - 1 - place.y, feet.getBlockZ() - place.z));
        Role role = below == null ? Role.CLEAR : Role.values()[plan.role[below]];
        if (!role.overhead() && role != Role.DECOR && (role != Role.SNOW || feet.getBlockY() - place.y <= now[plan.column(plan.x[below], plan.z[below])] + 2)) {
            return dry(feet);
        }
        Location to = onTheHill(feet);
        return to == null ? feet : to;
    }

    /** The nearest free place on the ground, under the dome if there is any. */
    private Location onTheHill(Location at) {
        int dx = at.getBlockX() - place.x;
        int dz = at.getBlockZ() - place.z;
        double best = Double.MAX_VALUE;
        Location to = null;
        for (int x = -plan.reach; x <= plan.reach; x++) {
            for (int z = -plan.reach; z <= plan.reach; z++) {
                int c = plan.column(x, z);
                double d = (x - dx) * (x - dx) + (z - dz) * (z - dz) + (roof[c] == Land.NO_GROUND ? 1e6 : 0);
                if (d >= best || now[c] == Land.NO_GROUND) {
                    continue;
                }
                for (int y = now[c] + 1; y <= now[c] + 2; y++) { // snow may lie there
                    if (room(place.x + x, place.y + y, place.z + z)) {
                        best = d;
                        to = new Location(place.world, place.x + x + 0.5, place.y + y, place.z + z + 0.5, at.getYaw(), at.getPitch());
                        break;
                    }
                }
            }
        }
        return to;
    }

    /** The same place, or the nearest one beside the lava when it is right under the feet. Region thread. */
    Location dry(Location feet) {
        int dx = feet.getBlockX() - place.x;
        int dz = feet.getBlockZ() - place.z;
        if (Math.abs(dx) > plan.reach || Math.abs(dz) > plan.reach || feet.getBlock().getRelative(0, -1, 0).getType() != Material.LAVA) {
            return feet;
        }
        Location to = besideLake(feet, dx, dz);
        return to == null ? feet : to;
    }

    /** The nearest place on the rim. */
    private Location besideLake(Location at, int dx, int dz) {
        double best = Double.MAX_VALUE;
        Location to = null;
        for (int x = Math.max(-plan.reach, dx - 16); x <= Math.min(plan.reach, dx + 16); x++) {
            for (int z = Math.max(-plan.reach, dz - 16); z <= Math.min(plan.reach, dz + 16); z++) {
                int c = plan.column(x, z);
                double d = (x - dx) * (x - dx) + (z - dz) * (z - dz);
                if (d < best && plan.lava[c] == Land.NO_GROUND && now[c] != Land.NO_GROUND && room(place.x + x, place.y + now[c] + 1, place.z + z)
                        && place.world.getBlockAt(place.x + x, place.y + now[c], place.z + z).getType() != Material.LAVA) {
                    best = d;
                    to = new Location(place.world, place.x + x + 0.5, place.y + now[c] + 1, place.z + z + 0.5, at.getYaw(), at.getPitch());
                }
            }
        }
        return to;
    }

    // ---- looks -----------------------------------------------------------------------

    /** 0..1 of the present grow or sink. Any thread. */
    public double progress() {
        return Math.max(0, Math.min(1, progress));
    }

    /** The lake in the crater and the veins lit, or cooled to a crust one can walk on. Takes two or three seconds. */
    public void hot(boolean lit) {
        if (this.lit == lit || state == State.SINKING || state == State.GONE) {
            return;
        }
        this.lit = lit;
        if (state != State.STANDING) {
            return; // it comes out of the ground this way
        }
        int[] all = java.util.stream.IntStream.range(0, plan.count).filter(i -> cold[i] != hot[i]).toArray();
        Noise order = new Noise(age);
        repaint = Arrays.stream(all).boxed().sorted(java.util.Comparator.comparingDouble(i -> order.white(i, 0, 0))).mapToInt(Integer::intValue).toArray();
        repainted = 0;
    }

    private void freshen(int budget) {
        if (repainted >= repaint.length) {
            return;
        }
        int end = Math.min(repaint.length, repainted + Math.min(budget, Math.max(1, repaint.length / 40)));
        while (repainted < end) {
            show(repaint[repainted++]);
        }
        quiet();
        free(lit); // who stands in a lake that hardens gets on top of it
    }

    /** Temporary look of the mountain's own surface blocks; never flows, never touches the land. @param block "A|B" */
    public void paint(Collection<int[]> where, String block) {
        BlockData data = known(block);
        if (data == null || state != State.STANDING) {
            return;
        }
        for (int[] w : where) {
            Integer i = cells.get(LandScan.key(w[0] - place.x, w[1] - place.y, w[2] - place.z));
            if (i != null && plan.role[i] != Role.CLEAR.ordinal() && originals[i] != null) {
                painted.put(i, data);
                show(i);
            }
        }
    }

    public void unpaint(Collection<int[]> where) {
        if (state != State.STANDING) {
            return;
        }
        for (int[] w : where) {
            Integer i = cells.get(LandScan.key(w[0] - place.x, w[1] - place.y, w[2] - place.z));
            if (i != null && painted.remove(i) != null) {
                show(i);
            }
        }
    }

    // ---- where things are ------------------------------------------------------------

    /** Middle of the surface of the crater lake (first free block over it). Any thread. */
    public Location crater() {
        return vents().get(0);
    }

    /** All openings, the main one first; at least one. Any thread. */
    public List<Location> vents() {
        List<Location> out = new ArrayList<>();
        for (int[] v : plan.vents) {
            out.add(new Location(place.world, place.x + v[0] + 0.5, place.y + v[1] + (covered() ? 0 : 1), place.z + v[2] + 0.5));
        }
        if (out.isEmpty()) {
            out.add(place.at(Math.max(0, plan.surface[plan.column(0, 0)]) + 1));
        }
        return out;
    }

    // the tree; empty or null on a volcano

    /** Free blocks on the ground under the dome, the one for the big present first. Any thread. */
    public List<Location> spots() {
        return blocks(plan.spots);
    }

    /** Middle of every entrance, the free block on the ground. Any thread. */
    public List<Location> doors() {
        return blocks(plan.doors);
    }

    private List<Location> blocks(List<int[]> all) {
        List<Location> out = new ArrayList<>();
        for (int[] b : all) {
            out.add(new Location(place.world, place.x + b[0], place.y + b[1], place.z + b[2]));
        }
        return out;
    }

    /** Top of the tree. Any thread. */
    public Location star() {
        return plan.star == null ? null : blocks(Collections.singletonList(plan.star)).get(0);
    }

    /** The lamps {x, y, z} in three groups that can blink in turn. Any thread. */
    public List<List<int[]>> lights() {
        List<List<int[]>> out = new ArrayList<>();
        int[] all = plan.of(Role.LIGHT);
        for (int group = 0; group < 3 && all.length > 0; group++) {
            out.add(new ArrayList<>());
        }
        for (int i : all) {
            int[] at = {place.x + plan.x[i], place.y + plan.y[i], place.z + plan.z[i]};
            out.get(Math.floorMod(at[0] + at[1] + at[2], 3)).add(at);
        }
        return out;
    }

    /** Has a dome. */
    boolean covered() {
        return plan.star != null;
    }

    /** Under the dome. Any thread. */
    boolean under(Location l) {
        int dx = l.getBlockX() - place.x;
        int dz = l.getBlockZ() - place.z;
        return place.world.equals(l.getWorld()) && Math.abs(dx) <= plan.reach && Math.abs(dz) <= plan.reach
                && roof[plan.column(dx, dz)] != Land.NO_GROUND && l.getBlockY() - place.y <= roof[plan.column(dx, dz)] && l.getBlockY() - place.y >= plan.minY;
    }

    /** Downhill paths over the surface from the rim to the foot, each a list of {x, y, z} of surface blocks. Any thread. */
    public List<List<int[]>> streams() {
        List<List<int[]>> out = new ArrayList<>();
        for (List<int[]> s : plan.streams) {
            List<int[]> way = new ArrayList<>();
            for (int[] c : s) {
                way.add(new int[]{place.x + c[0], place.y + c[1], place.z + c[2]});
            }
            out.add(way);
        }
        return out;
    }

    /** y of the ground in this column, of the standing mountain or of the natural land: under a dome and a tree the hill. Place.NO_GROUND when unknown. Any thread. */
    public int surfaceY(int x, int z) {
        int dx = x - place.x;
        int dz = z - place.z;
        if (Math.abs(dx) <= plan.reach && Math.abs(dz) <= plan.reach) {
            int y = now[plan.column(dx, dz)];
            return y == Land.NO_GROUND ? Place.NO_GROUND : place.y + y;
        }
        return place.groundAt(x, z);
    }

    /** In the protected body of the mountain with its foot and a small margin. Any thread. */
    public boolean contains(Location l) {
        return place.world.equals(l.getWorld()) && contains(l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    boolean contains(int x, int y, int z) {
        return state != State.GONE && around(x, y, z);
    }

    private boolean around(int x, int y, int z) {
        long dx = x - place.x;
        long dz = z - place.z;
        long r = plan.reach + MARGIN;
        return Math.abs(dx) <= r && Math.abs(dz) <= r && dx * dx + dz * dz <= r * r * 5 / 4
                && y >= place.y + plan.minY - 5 && y <= place.y + plan.maxY + 24;
    }

    /** One of the blocks this mountain changes. Region thread. */
    public boolean owns(Block b) {
        return cells.containsKey(LandScan.key(b.getX() - place.x, b.getY() - place.y, b.getZ() - place.z));
    }

    /** What stands there now was put there by this mountain. Region thread. */
    boolean built(Block b) {
        Integer i = cells.get(LandScan.key(b.getX() - place.x, b.getY() - place.y, b.getZ() - place.z));
        return i != null && i < cursor && originals[i] != null;
    }
}
