package me.tearsmilk.startyfy.worlds;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.regex.Pattern;

/**
 * More worlds than the server has, and settings for each. On Paper they are made and loaded while the server runs. Folia
 * refuses that: there a world is written into a data pack of the main world and is there after the next start.
 */
public final class WorldsModule extends Module {

    static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    /** Whoever has one of these commands keeps worlds himself. */
    private static final Set<String> WORDS = new HashSet<>(Arrays.asList("mv", "mvcreate", "mvtp", "hv", "mw", "wm", "worldmanager"));
    private static final String SPACE = "startyfy";
    private static final String PACK = "{\"pack\":{\"description\":\"Worlds of StartyFy\",\"pack_format\":48,\"supported_formats\":{\"min_inclusive\":10,\"max_inclusive\":9999},"
            + "\"min_format\":10,\"max_format\":9999}}\n";

    private final Map<String, Realm> realms = new ConcurrentSkipListMap<>();
    private DataFile file;
    private File disk;
    private long stamp;
    private boolean started;
    private Chores chores;
    private Keeper keeper;
    private Portals portals;
    private Groups groups;
    /** Settings that could not be read are the owner's typos: they stay in a copy, not only in the log. */
    private volatile boolean typos;

    public WorldsModule(StartyFyPlugin plugin) {
        super(plugin, "worlds");
    }

    @Override
    protected Plugin other() {
        for (Plugin p : Bukkit.getPluginManager().getPlugins()) {
            Map<String, Map<String, Object>> commands = p == plugin ? null : p.getDescription().getCommands();
            if (commands != null && commands.keySet().stream().anyMatch(c -> WORDS.contains(c.toLowerCase(Locale.ROOT)))) {
                return p;
            }
        }
        return null;
    }

    @Override
    protected void reload(Problems problems) {
        if (started) {
            read();
            realms.values().forEach(this::apply);
        }
    }

    @Override
    protected void enable() {
        chores = new Chores(plugin.getDataFolder());
        disk = new File(plugin.getDataFolder(), "data/worlds.yml");
        file = new DataFile(plugin, "worlds", this::write);
        started = true;
        read();
        for (Realm r : realms.values()) {
            if (r.kind != null && !r.off(Setting.AUTOLOAD) && world(r) == null) {
                if (folia()) {
                    plugin.getLogger().warning("The world " + r.name + " was not loaded by the server. Look at datapacks/" + SPACE + "-worlds in the main world.");
                } else {
                    make(r);
                }
            }
        }
        plugin.sched().globalLater(() -> realms.values().forEach(this::apply), 1L);
        keeper = new Keeper(this, plugin);
        listen(keeper);
        groups = new Groups(this, plugin);
        listen(groups);
        identity("world-things", groups::move);
        every(10L, () -> Bukkit.getOnlinePlayers().forEach(p -> plugin.sched().entity(p, () -> { // Folia tells nobody about a change of world
            if (on()) {
                keeper.look(p);
            }
        })));
        every(100L, () -> realms.values().forEach(this::hold));
        plugin.placeholders().add("world", this::placeholder);
        portals = new Portals(this, plugin);
        portals.commands().start();
        listen(portals);
        listen(portals.passage());
        Class<? extends org.bukkit.event.Event> steps = portals.passage().steps();
        if (steps != null) {
            Bukkit.getPluginManager().registerEvent(steps, portals.passage(), org.bukkit.event.EventPriority.HIGH, (l, e) -> portals.passage().step(e), plugin, true);
        }
        every(10L, portals::draw);
        new WorldCommands(this, plugin).register();
    }

    @Override
    protected void disable() {
        if (portals != null) {
            portals.commands().stop();
        }
        started = false;
        realms.clear();
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases);
    }

    boolean folia() {
        return plugin.sched().isFolia();
    }

    // ---------------------------------------------------------------- the list

    private void read() {
        YamlConfiguration yaml = file.read();
        stamp = disk.lastModified();
        ConfigurationSection all = yaml.getConfigurationSection("worlds");
        realms.keySet().removeIf(k -> all == null || !all.isConfigurationSection(k));
        if (all != null) {
            for (String name : all.getKeys(false)) {
                ConfigurationSection c = all.getConfigurationSection(name);
                if (c != null) {
                    realms.put(name, Realm.read(name, c, wrong -> {
                        plugin.getLogger().warning("data/worlds.yml: " + name + ": " + wrong + " - not understood, a copy of the file is in data/worlds-typos.yml");
                        typos = true;
                    }));
                }
            }
        }
        if (typos) {
            typos = false;
            try {
                java.nio.file.Files.copy(disk.toPath(), new File(disk.getParentFile(), "worlds-typos.yml").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                plugin.trouble("data/worlds-typos.yml", e);
            }
        }
    }

    private YamlConfiguration write() {
        YamlConfiguration yaml = new YamlConfiguration();
        realms.forEach((name, r) -> {
            if (!r.empty()) {
                r.write(yaml.createSection("worlds." + name));
            }
        });
        return yaml;
    }

    /** Before a change: what the owner has written into the file meanwhile is taken over. Global thread. */
    void fresh() {
        if (disk.exists() && disk.lastModified() != stamp) {
            read();
        }
    }

    /** On the disk when it returns. */
    void save() throws IOException {
        file.writeNow();
        stamp = disk.lastModified();
    }

    Collection<Realm> all() {
        return realms.values();
    }

    /** By our name or the one of the server. A world of the server gets an entry when it is asked for; it is written only when something is set. */
    Realm get(String name) {
        Realm r = realms.get(name.toLowerCase(Locale.ROOT));
        if (r != null) {
            return r;
        }
        for (Realm x : realms.values()) {
            if (x.world.equalsIgnoreCase(name)) {
                return x;
            }
        }
        for (World w : Bukkit.getWorlds()) {
            if (w.getName().equalsIgnoreCase(name)) {
                return realms.computeIfAbsent(w.getName().toLowerCase(Locale.ROOT), k -> new Realm(k, w.getName(), null, null, null));
            }
        }
        return null;
    }

    Realm of(World w) {
        return get(w.getName());
    }

    World world(Realm r) {
        return Bukkit.getWorld(r.world);
    }

    static World main() {
        return Bukkit.getWorlds().get(0);
    }

    // ---------------------------------------------------------------- folders

    /** The folder with level.dat of the main world. */
    private File level() {
        File f = main().getWorldFolder().getAbsoluteFile();
        for (int i = 0; i < 5 && f != null; i++, f = f.getParentFile()) {
            if (new File(f, "level.dat").isFile()) {
                return f;
            }
        }
        return main().getWorldFolder().getAbsoluteFile();
    }

    private File declared(String name) {
        return new File(level(), "datapacks/" + SPACE + "-worlds/data/" + SPACE + "/dimension/" + name + ".json");
    }

    /** Folia before 1.21 breaks down at the start, and at every one after it, when it looks for the spawn of a wide world. */
    boolean breaks(Kind k) {
        return folia() && old(Bukkit.getBukkitVersion()) && (k == Kind.NORMAL || k == Kind.LARGE_BIOMES || k == Kind.AMPLIFIED);
    }

    static boolean old(String version) {
        return version.matches("1\\.(1\\d|20)(\\D.*)?");
    }

    /** Since 26.1 all worlds are inside of the main one, also those that a plugin makes. */
    boolean together() {
        return new File(level(), "dimensions/minecraft").isDirectory();
    }

    /** Where the server keeps, or will keep, the map of a declared world. */
    File map(Realm r) {
        World w = world(r);
        if (w != null) {
            File m = Folders.map(w.getWorldFolder());
            return m == null ? w.getWorldFolder().getAbsoluteFile() : m.getAbsoluteFile();
        }
        if (!folia()) {
            return together() ? new File(level(), "dimensions/minecraft/" + r.world.toLowerCase(Locale.ROOT)) : new File(Bukkit.getWorldContainer(), r.world).getAbsoluteFile();
        }
        File inside = new File(level(), "dimensions/" + SPACE + "/" + r.name);
        return together() ? inside
                : new File(Bukkit.getWorldContainer(), r.world + "/dimensions/" + SPACE + "/" + r.name).getAbsoluteFile();
    }

    /** A folder the owner names: only directly in the folder of the server. */
    File folder(String typed) {
        if (typed.isEmpty() || typed.startsWith(".") || typed.contains("/") || typed.contains("\\") || typed.contains(":")) {
            return null;
        }
        File f = new File(Bukkit.getWorldContainer(), typed);
        return f.isDirectory() ? f : null;
    }

    // ---------------------------------------------------------------- making and removing, global thread

    /** What the server will call it. */
    String serverName(String name) {
        return folia() ? level().getName() + "_" + SPACE + "_" + name : name;
    }

    /** Folia: after the next start it is there. */
    void declare(Realm r) throws IOException {
        File pack = new File(level(), "datapacks/" + SPACE + "-worlds/pack.mcmeta");
        SafeFile.write(pack, PACK);
        SafeFile.write(declared(r.name), r.kind.json());
        chores.forget(map(r));
    }

    /** Paper: now. @return null when the server could not */
    World make(Realm r) {
        try {
            WorldCreator c = new WorldCreator(r.world);
            Kind k = r.kind == null ? Kind.NORMAL : r.kind;
            c.environment(k == Kind.NETHER ? World.Environment.NETHER : k == Kind.END ? World.Environment.THE_END : World.Environment.NORMAL);
            if (k == Kind.FLAT || k == Kind.VOID) {
                c.type(WorldType.FLAT);
                c.generateStructures(false);
                String layers = k == Kind.VOID ? "{\"block\":\"minecraft:air\",\"height\":1}" : Kind.FLOOR;
                c.generatorSettings("{\"layers\":[" + layers + "],\"biome\":\"minecraft:" + (k == Kind.VOID ? "the_void" : "plains") + "\",\"structures\":{\"structures\":{}}}");
            } else if (k == Kind.LARGE_BIOMES || k == Kind.AMPLIFIED) {
                c.type(k == Kind.AMPLIFIED ? WorldType.AMPLIFIED : WorldType.LARGE_BIOMES);
            }
            if (r.seed != null) {
                c.seed(r.seed);
            }
            if (r.generator != null) {
                c.generator(r.generator, Bukkit.getConsoleSender());
            }
            World w = c.createWorld();
            if (w != null) {
                apply(r);
            }
            return w;
        } catch (RuntimeException | LinkageError e) {
            plugin.trouble("The world " + r.name + " could not be loaded", e);
            return null;
        }
    }

    void add(Realm r) throws IOException {
        realms.put(r.name, r);
        save();
    }

    void remove(Realm r) throws IOException {
        realms.remove(r.name);
        if (folia()) {
            Folders.delete(declared(r.name));
        }
        save();
    }

    Groups groups() {
        return groups;
    }

    Portals portals() {
        return portals;
    }

    Keeper keeper() {
        return keeper;
    }

    /** With the direction, which 1.16.5 does not keep for a world. */
    Location spawn(Realm r) {
        World w = world(r);
        Location l = w.getSpawnLocation();
        String[] s = r.spawn == null ? null : r.spawn.split(" ");
        if (s != null && s.length == 5) {
            try {
                return new Location(w, Double.parseDouble(s[0]), Double.parseDouble(s[1]), Double.parseDouble(s[2]), Float.parseFloat(s[3]), Float.parseFloat(s[4]));
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("data/worlds.yml: " + r.name + ": spawn: " + r.spawn);
            }
        }
        return l.add(0.5, 0, 0.5);
    }

    void spawn(Realm r, Location at) {
        r.spawn = String.format(Locale.ROOT, "%.2f %.2f %.2f %.1f %.1f", at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        at.getWorld().setSpawnLocation(at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    Chores chores() {
        return chores;
    }

    /** Where people go when a world goes away. */
    Location exit(World away) {
        Location spawn = plugin.spawn();
        return spawn != null && spawn.getWorld() != null && spawn.getWorld() != away ? spawn : main().getSpawnLocation();
    }

    // ---------------------------------------------------------------- settings

    /** Brings the world into the state its settings ask for. Global thread. */
    void apply(Realm r) {
        World w = world(r);
        if (w == null) {
            return;
        }
        r.rules.forEach((rule, value) -> {
            if (!Rules.set(w, rule, value)) {
                plugin.getLogger().warning("World " + r.name + ": the server does not take the game rule " + rule + ": " + value);
            }
        });
        String v = r.get(Setting.DIFFICULTY);
        if (v != null) {
            w.setDifficulty(Difficulty.valueOf(v.toUpperCase(Locale.ROOT)));
        }
        if (r.get(Setting.PVP) != null) {
            w.setPVP(r.on(Setting.PVP));
        }
        border(r, w);
        hold(r);
        if (r.fresh) { // old Folia looks for a spawn of its own in the first seconds
            plugin.sched().globalLater(() -> {
                if (r.fresh && world(r) != null) {
                    ground(r, w);
                }
            }, folia() ? 100L : 1L);
        }
    }

    private void border(Realm r, World w) {
        WorldBorder b = w.getWorldBorder();
        String v = r.get(Setting.BORDER_CENTER);
        if (v != null) {
            String[] xz = v.split(" ");
            b.setCenter(Double.parseDouble(xz[0]), Double.parseDouble(xz[1]));
        }
        if (r.get(Setting.BORDER) != null) {
            b.setSize(r.number(Setting.BORDER, 0));
        }
        if (r.get(Setting.BORDER_DAMAGE) != null) {
            b.setDamageAmount(r.number(Setting.BORDER_DAMAGE, 0));
        }
        if (r.get(Setting.BORDER_WARNING) != null) {
            b.setWarningDistance((int) r.number(Setting.BORDER_WARNING, 0));
        }
    }

    /** Locked time and weather stay where they are, and the border that old Folia sets back when it begins a world. Global thread. */
    private void hold(Realm r) {
        World w = world(r);
        if (w != null && r.get(Setting.BORDER) != null && Math.abs(w.getWorldBorder().getSize() - r.number(Setting.BORDER, 0)) > 0.5) {
            border(r, w);
        }
        String t = r.get(Setting.TIME);
        if (w != null && t != null) {
            long now = t.equals("day") ? 1000 : t.equals("noon") ? 6000 : t.equals("night") ? 13000 : 18000;
            if (w.getTime() != now) {
                w.setTime(now);
            }
        }
        String s = r.get(Setting.WEATHER);
        if (w != null && s != null) {
            boolean rain = !s.equals("clear");
            boolean thunder = s.equals("thunder");
            if (w.hasStorm() != rain) {
                w.setStorm(rain);
            }
            if (w.isThundering() != thunder) {
                w.setThundering(thunder);
            }
            if (rain && w.getWeatherDuration() < 1200) {
                w.setWeatherDuration(12_000);
            }
        }
    }

    /** A place to stand in a new world of air; the spawn of the others is looked for by the server. */
    private void ground(Realm r, World w) {
        Location at = new Location(w, 0.5, 65, 0.5);
        if (r.kind == Kind.VOID) {
            w.setSpawnLocation(0, 65, 0);
            plugin.sched().regionLater(at, () -> {
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        w.getBlockAt(x, 64, z).setType(x == 0 && z == 0 ? Material.BEDROCK : Material.STONE);
                    }
                }
            }, 1L);
        }
        r.fresh = false;
        plugin.io(() -> {
            try {
                save();
            } catch (IOException e) {
                plugin.trouble("data/worlds.yml", e);
            }
        });
    }

    // ---------------------------------------------------------------- who may go there

    /** The key of the text that says why not, or null. */
    String closed(Player p, Realm r) {
        World w = world(r);
        if (w == null) {
            return "worlds.not-loaded";
        }
        if (r.on(Setting.PERMISSION) && !p.hasPermission("startyfy.worlds.enter." + r.name)) {
            return "worlds.no-entry";
        }
        if (r.get(Setting.LIMIT) != null && p.getWorld() != w && w.getPlayers().size() >= r.number(Setting.LIMIT, 0) && !p.hasPermission("startyfy.worlds.full")) {
            return "worlds.full";
        }
        return null;
    }

    double price(Player p, Realm r) {
        return p.getWorld().getName().equals(r.world) || p.hasPermission("startyfy.worlds.free") ? 0 : r.number(Setting.PRICE, 0);
    }

    /** With everything the owner has set up. On the thread of the player. */
    void go(Player p, Realm r, Location to) {
        String no = closed(p, r);
        if (no != null) {
            plugin.messages().send(p, no, "world", r.alias());
            return;
        }
        double price = price(p, r);
        Economy e = plugin.economy().resolve(null);
        plugin.travel().go(p, to, () -> {
            String now = closed(p, r);
            if (now != null) {
                plugin.messages().send(p, now, "world", r.alias());
                return false;
            }
            if (price > 0 && (e == null || !e.available() || !e.withdraw(p, price))) {
                plugin.messages().send(p, "worlds.no-money", "price", plugin.messages().number(price));
                return false;
            }
            return true;
        }, () -> {
            if (price > 0) {
                e.deposit(p, price);
            }
        }, () -> arrived(p, r, price));
    }

    private void arrived(Player p, Realm r, double price) {
        keeper.look(p);
        plugin.messages().send(p, price > 0 ? "worlds.paid" : "worlds.here", "world", r.alias(), "price", plugin.messages().number(price));
    }

    List<Player> players(Realm r) {
        World w = world(r);
        return w == null ? java.util.Collections.emptyList() : w.getPlayers();
    }

    private String placeholder(org.bukkit.OfflinePlayer p, String rest) {
        Player on = p == null ? null : p.getPlayer();
        if (rest.isEmpty() || rest.equals("name")) {
            return on == null ? "" : me.tearsmilk.startyfy.util.Colors.parse(of(on.getWorld()).alias());
        }
        if (rest.startsWith("players_")) {
            Realm r = get(rest.substring(8));
            return r == null ? "" : String.valueOf(players(r).size());
        }
        return null;
    }
}
