package me.tearsmilk.minesfy.mine;

import me.tearsmilk.minesfy.MinesFyPlugin;
import me.tearsmilk.minesfy.util.OwnerFiles;
import me.tearsmilk.minesfy.util.Values;
import me.tearsmilk.minesfy.util.YamlFiles;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** rarities.yml, types/*.yml, mines/*.yml and state.yml. One file per object, so edits in the menu touch only that file. */
public final class Store {

    private final MinesFyPlugin plugin;
    /** types/*.yml and mines/*.yml */
    private final OwnerFiles files;
    private volatile Map<String, Rarity> rarities = Collections.emptyMap();
    // Replaced as a whole on load, so other threads never see a half-read set.
    private volatile Map<String, MineType> types = new ConcurrentHashMap<>();
    private volatile Map<String, Mine> mines = new ConcurrentHashMap<>();

    public Store(MinesFyPlugin plugin) {
        this.plugin = plugin;
        this.files = new OwnerFiles(plugin.getLogger());
    }

    /** Names the values that were not understood. The file keeps a copy when it is saved from the game. */
    private void report(File f, Values v) {
        for (String problem : v.problems()) {
            plugin.getLogger().warning(f.getParentFile().getName() + "/" + f.getName() + ", " + problem);
        }
        if (!v.problems().isEmpty()) {
            files.keepCopy(f);
        }
    }

    private File folder(String name) {
        return new File(plugin.getDataFolder(), name);
    }

    public static boolean validId(String id) {
        return id.matches("[a-z0-9_-]{1,32}");
    }

    // ---- rarities ----------------------------------------------------------

    public void loadRarities(YamlConfiguration yaml) {
        Map<String, Rarity> out = new LinkedHashMap<>();
        ConfigurationSection root = yaml.getConfigurationSection("rarities");
        if (root != null) {
            for (String id : root.getKeys(false)) {
                ConfigurationSection s = root.getConfigurationSection(id);
                if (s != null) {
                    out.put(id, new Rarity(id, s.getString("name", plugin.messages().raw("rarities." + id, id)),
                            Math.max(0D, s.getDouble("chance", 1)), Math.max(0D, s.getDouble("price", 1000))));
                }
            }
        }
        if (out.isEmpty()) {
            out.put("common", new Rarity("common", plugin.messages().raw("rarities.common", "common"), 1, 1000));
        }
        rarities = Collections.unmodifiableMap(out);
    }

    public Collection<Rarity> rarities() {
        return rarities.values();
    }

    public Rarity rarity(String id) {
        Rarity r = rarities.get(id);
        return r != null ? r : rarities.values().iterator().next();
    }

    // ---- types -------------------------------------------------------------

    /** The presets are written once, when the folder does not exist, so a deleted preset stays deleted. */
    public void loadTypes(File jar) {
        File dir = folder("types");
        if (!dir.isDirectory()) {
            try (JarFile file = new JarFile(jar)) {
                for (JarEntry e : Collections.list(file.entries())) {
                    if (e.getName().startsWith("types/") && e.getName().endsWith(".yml")) {
                        plugin.saveResource(e.getName(), false);
                    }
                }
            } catch (IOException e) {
                plugin.getLogger().warning("Could not write the mine presets: " + e.getMessage());
            }
        }
        Map<String, MineType> loaded = new ConcurrentHashMap<>();
        for (File f : list(dir)) {
            String id = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            YamlConfiguration y = files.load(f);
            if (y == null && types.containsKey(id)) {
                loaded.put(id, types.get(id)); // a typo while editing: keep the last good version
            }
            if (y == null || !validId(id)) {
                continue;
            }
            Values v = new Values(y);
            int[] height = v.range("height", 4, 7);
            MineType t = new MineType(id, y.getString("name", plugin.messages().raw("types." + id, id)), y.getString("rarity", "common"),
                    v.constant(Kind.class, "kind", Kind.FILL) == Kind.LUMBER, y.getString("icon", ""), v.number("price", -1),
                    height[0], height[1], v.whole("spacing", 3), v.number("density", 70), v.shares("blocks"));
            report(f, v);
            if (!t.unknown().isEmpty()) {
                plugin.getLogger().info("types/" + id + ".yml: blocks missing in this version are skipped: " + t.unknown());
            }
            if (!rarities.containsKey(t.rarity)) {
                plugin.getLogger().warning("types/" + id + ".yml: unknown rarity " + t.rarity);
            }
            loaded.put(id, t);
        }
        types = loaded;
    }

    /** Whether the type still exists on disk, even if its file has a mistake at the moment. */
    boolean typeFileExists(String id) {
        return new File(folder("types"), id + ".yml").exists();
    }

    private enum Kind { FILL, LUMBER }

    private static List<File> list(File dir) {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        List<File> out = new ArrayList<>();
        if (files != null) {
            Collections.addAll(out, files);
            Collections.sort(out);
        }
        return out;
    }

    public MineType type(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    /** Sorted by rarity, then by id. */
    public List<MineType> types() {
        List<String> order = new ArrayList<>(rarities.keySet());
        List<MineType> out = new ArrayList<>(types.values());
        out.sort((a, b) -> {
            int c = Integer.compare(order.indexOf(a.rarity), order.indexOf(b.rarity));
            return c != 0 ? c : a.id.compareTo(b.id);
        });
        return out;
    }

    public void saveType(MineType t) {
        types.put(t.id, t);
        File f = new File(folder("types"), t.id + ".yml");
        YamlConfiguration y = files.current(f);
        if (y.contains("name") || !t.name.equals(plugin.messages().raw("types." + t.id, t.id))) {
            y.set("name", t.name);
        }
        y.set("rarity", t.rarity);
        y.set("kind", t.lumber ? "lumber" : "fill");
        if (t.lumber) {
            y.set("height", t.minHeight + "-" + t.maxHeight);
            y.set("spacing", t.spacing);
            y.set("density", t.density);
        }
        y.set("price", t.price >= 0 ? t.price : null);
        y.set("blocks", null);
        y.createSection("blocks", t.blocks);
        files.save(f, y);
    }

    public void deleteType(String id) {
        types.remove(id);
        files.delete(new File(folder("types"), id + ".yml"));
        for (Mine m : mines.values()) {
            if (m.types.containsKey(id)) {
                Map<String, Double> next = new LinkedHashMap<>(m.types);
                next.remove(id);
                m.types = next;
                saveMine(m);
            }
            plugin.service().refund(m, id);
        }
    }

    public double price(MineType t) {
        return t.price >= 0 ? t.price : rarity(t.rarity).price;
    }

    // ---- mines -------------------------------------------------------------

    public Collection<Mine> mines() {
        return new TreeMap<>(mines).values();
    }

    public Mine mine(String id) {
        return id == null ? null : mines.get(id.toLowerCase(Locale.ROOT));
    }

    /** The mine at this place; padding also covers the protected border. */
    public Mine at(Location at, boolean border) {
        int padding = border ? plugin.getConfig().getInt("region.padding", 2) : 0;
        Mine near = null;
        for (Mine m : mines.values()) {
            if (m.contains(at, 0)) {
                return m;
            }
            if (padding > 0 && m.contains(at, padding)) {
                near = m;
            }
        }
        return near;
    }

    public Mine nearest(Location at, double range) {
        Mine best = null;
        double d = range * range;
        for (Mine m : mines.values()) {
            if (at.getWorld() != null && at.getWorld().getName().equals(m.world) && m.box.distanceSquared(at) <= d) {
                d = m.box.distanceSquared(at);
                best = m;
            }
        }
        return best;
    }

    public void loadMines() {
        // On a reload the objects are kept: a reset that is running still belongs to them.
        Map<String, Mine> before = mines;
        Map<String, Mine> loaded = new ConcurrentHashMap<>();
        YamlConfiguration state = YamlFiles.load(folder("state.yml"), plugin.getLogger());
        for (File f : list(folder("mines"))) {
            String id = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            YamlConfiguration y = files.load(f);
            if (y == null && before.containsKey(id)) {
                loaded.put(id, before.get(id));
            }
            if (y == null || !validId(id)) {
                continue;
            }
            List<Integer> a = y.getIntegerList("min");
            List<Integer> b = y.getIntegerList("max");
            if (a.size() != 3 || b.size() != 3 || !y.isString("world")) {
                plugin.getLogger().warning("mines/" + f.getName() + ": world, min or max is missing, skipped");
                files.keepCopy(f);
                continue;
            }
            Values v = new Values(y);
            Cuboid box = new Cuboid(a.get(0), a.get(1), a.get(2), b.get(0), b.get(1), b.get(2));
            Mine known = before.get(id);
            Mine m = known != null ? known : new Mine(id, y.getString("world"), box);
            if (known != null && (!m.world.equals(y.getString("world")) || !m.box.equals(box))) {
                m.generation++; // borders edited in the file: a running reset has to start over
            }
            m.world = y.getString("world");
            m.box = box;
            m.ownsRegion = v.flag("worldguard-created", false);
            m.name = y.getString("name", id);
            if (m.name.trim().isEmpty() || m.name.equals(id)) {
                m.name = unnamed(id);
            }
            m.mode = v.constant(Mine.Mode.class, "mode", Mine.Mode.RANDOM);
            m.region = v.constant(Mine.Region.class, "region", Mine.Region.BUILTIN);
            m.intervalSeconds = Math.max(0, v.whole("reset-seconds", 600));
            m.threshold = threshold(v.number("reset-at-percent", 20));
            m.needsPermission = v.flag("permission", false);
            m.shop = v.flag("shop", true);
            m.resetPrice = v.number("reset-price", -1);
            m.buyerMultiplier = Math.max(0D, v.number("buyer-multiplier", 1));
            m.spawn = location(m, v.place("spawn"));
            m.hologram = location(m, v.place("hologram"));
            m.look = v.constant(Mine.Look.class, "hologram-type", Mine.Look.LINES);
            m.turn = v.constant(Mine.Turn.class, "hologram-turn", Mine.Turn.FOLLOW);
            m.buyer = location(m, v.place("buyer"));
            Map<String, Double> t = v.shares("types");
            t.replaceAll((type, share) -> Math.max(0D, share));
            m.types = t;
            report(f, v);
            ConfigurationSection r = known != null ? null : state.getConfigurationSection(id);
            if (r != null) {
                m.current = r.getString("current");
                m.total = r.getInt("total");
                m.broken = r.getInt("broken");
                m.nextReset = r.getLong("next-reset");
                m.sequence = r.getInt("sequence");
                for (String order : r.getStringList("queue")) {
                    m.queue.add(Mine.Order.read(order));
                }
                m.placedLumber = r.getBoolean("placed-lumber");
                java.util.Set<org.bukkit.Material> placed = java.util.EnumSet.noneOf(org.bukkit.Material.class);
                for (String name : r.getStringList("placed")) {
                    org.bukkit.Material material = org.bukkit.Material.getMaterial(name);
                    if (material != null) {
                        placed.add(material);
                    }
                }
                m.placed = placed;
            }
            loaded.put(id, m);
        }
        mines = loaded;
    }

    /** 100 would mean an endless reset. */
    public static double threshold(double value) {
        return Double.isNaN(value) ? 20 : Math.max(0D, Math.min(99D, value));
    }

    public static <E extends Enum<E>> E constant(Class<E> type, String text, E def) {
        try {
            return text == null ? def : Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    /** The world is the mine's, resolved when it is used. */
    private static Location location(Mine m, double[] at) {
        return at == null ? null : new Location(m.world(), at[0], at[1], at[2], (float) at[3], (float) at[4]);
    }

    private static String text(Location l) {
        return l == null ? null : String.format(Locale.US, "%.2f %.2f %.2f %.1f %.1f", l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    /** What players read while the mine has only an id. */
    public String unnamed(String id) {
        return plugin.messages().plain("mine.unnamed").replace("{id}", id);
    }

    public void addMine(Mine m) {
        mines.put(m.id, m);
        saveMine(m);
    }

    /** False for a mine that was deleted while somebody still had its menu open. */
    public boolean registered(Mine m) {
        return mines.get(m.id) == m;
    }

    public void saveMine(Mine m) {
        if (!registered(m)) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", m.name);
        y.set("world", m.world);
        y.set("min", java.util.Arrays.asList(m.box.minX, m.box.minY, m.box.minZ));
        y.set("max", java.util.Arrays.asList(m.box.maxX, m.box.maxY, m.box.maxZ));
        y.set("mode", m.mode.name().toLowerCase(Locale.ROOT));
        y.set("region", m.region.name().toLowerCase(Locale.ROOT));
        y.set("reset-seconds", m.intervalSeconds);
        y.set("reset-at-percent", m.threshold);
        y.set("permission", m.needsPermission);
        y.set("shop", m.shop);
        y.set("reset-price", m.resetPrice);
        y.set("buyer-multiplier", m.buyerMultiplier);
        y.set("worldguard-created", m.ownsRegion ? true : null);
        y.set("spawn", text(m.spawn));
        y.set("hologram", text(m.hologram));
        y.set("hologram-type", m.look.name().toLowerCase(Locale.ROOT));
        y.set("hologram-turn", m.turn.name().toLowerCase(Locale.ROOT));
        y.set("buyer", text(m.buyer));
        y.createSection("types", m.types);
        files.save(new File(folder("mines"), m.id + ".yml"), y);
    }

    public void deleteMine(Mine m) {
        mines.remove(m.id);
        files.delete(new File(folder("mines"), m.id + ".yml"));
        saveState();
    }

    /** The player has a new id: his paid orders. */
    public boolean move(java.util.UUID from, java.util.UUID to) {
        boolean found = false;
        for (Mine m : mines.values()) {
            synchronized (m) {
                List<Mine.Order> all = new ArrayList<>(m.queue);
                all.add(m.running);
                for (Mine.Order o : all) {
                    if (o != null && from.equals(o.payer)) {
                        o.payer = to;
                        found = true;
                    }
                }
            }
        }
        if (found) {
            saveState();
        }
        return found;
    }

    /** What is currently in every mine, and the paid queue. Written after each purchase, every minute and on shutdown. */
    public synchronized void saveState() {
        YamlConfiguration y = new YamlConfiguration();
        ConfigurationSection old = YamlConfiguration.loadConfiguration(folder("state.yml"));
        for (String id : old.getKeys(false)) { // a mine whose file has a typo right now must not lose its paid queue
            if (!mines.containsKey(id) && new File(folder("mines"), id + ".yml").exists()) {
                y.set(id, old.get(id));
            }
        }
        for (Mine m : mines.values()) {
            synchronized (m) {
                y.set(m.id + ".current", m.current);
                y.set(m.id + ".total", m.total);
                y.set(m.id + ".broken", m.broken);
                y.set(m.id + ".next-reset", m.nextReset);
                y.set(m.id + ".sequence", m.sequence);
                List<String> placed = new ArrayList<>();
                for (org.bukkit.Material material : m.placed) {
                    placed.add(material.name());
                }
                y.set(m.id + ".placed", placed);
                y.set(m.id + ".placed-lumber", m.placedLumber);
                List<String> queue = new ArrayList<>();
                if (m.running != null) {
                    queue.add(m.running.write());
                }
                for (Mine.Order o : m.queue) {
                    queue.add(o.write());
                }
                y.set(m.id + ".queue", queue);
            }
        }
        write(y, folder("state.yml"));
    }

    private void write(YamlConfiguration y, File f) {
        File tmp = new File(f.getPath() + ".tmp");
        try {
            Files.createDirectories(f.getParentFile().toPath());
            y.save(tmp);
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save " + f.getName() + ": " + e.getMessage());
        }
    }
}
