package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.ClaimInfo;
import me.tearsmilk.startyfy.api.ClaimsApi;
import me.tearsmilk.startyfy.axe.Box;
import me.tearsmilk.startyfy.command.Cmd;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.select.Selections;
import me.tearsmilk.startyfy.service.Lands;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.DataFile;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Protected places of players. */
public final class ClaimsModule extends Module implements Lands {

    static final String ADMIN = "startyfy.claims.admin";
    static final String BYPASS = "startyfy.claims.bypass";
    static final String GLOBAL = "global";

    private ClaimIndex index = new ClaimIndex();
    private DataFile file;
    private Selections selections;
    Visits visits;
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** Admins that asked to be treated like everybody. */
    private final Set<UUID> modest = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> told = new ConcurrentHashMap<>();

    volatile Map<Flag, Boolean> usual = Collections.emptyMap();
    volatile Set<Flag> owned = Collections.emptySet();
    volatile Set<String> closedWorlds = Collections.emptySet();
    volatile Material stick;
    volatile String wand;
    volatile boolean fullHeight;
    volatile int flatDown;
    volatile int flatUp;
    volatile int gap;
    volatile int least;
    volatile int count;
    volatile long volume;
    PrivateBlocks blocks;

    public ClaimsModule(StartyFyPlugin plugin) {
        super(plugin, "claims", "WorldGuard", "GriefPrevention", "Lands");
    }

    @Override
    protected void reload(Problems problems) {
        Map<Flag, Boolean> u = new EnumMap<>(Flag.class);
        ConfigurationSection s = conf().getConfigurationSection("flags");
        for (String k : s == null ? Collections.<String>emptySet() : s.getKeys(false)) {
            Flag f = Flag.of(k);
            if (f == null || f.text) {
                problems.add("modules/claims.yml", "flags." + k + ": no such flag");
            } else {
                u.put(f, s.getBoolean(k));
            }
        }
        usual = u;
        Set<Flag> o = EnumSet.noneOf(Flag.class);
        for (String k : conf().getStringList("owners-may-change")) {
            Flag f = Flag.of(k);
            if (f == null) {
                problems.add("modules/claims.yml", "owners-may-change: no such flag " + k);
            } else {
                o.add(f);
            }
        }
        owned = o;
        closedWorlds = new HashSet<>(conf().getStringList("no-claims-in"));
        stick = Compat.material(conf().getString("info-item"));
        wand = conf().getString("wand");
        fullHeight = conf().getBoolean("full-height");
        flatDown = Math.max(0, conf().getInt("flat.down"));
        flatUp = Math.max(0, conf().getInt("flat.up"));
        gap = Math.max(0, conf().getInt("gap"));
        least = Math.max(1, conf().getInt("smallest-side"));
        count = Math.max(0, conf().getInt("limit.count"));
        volume = Math.max(1, conf().getLong("limit.blocks"));
        if (blocks == null) {
            blocks = new PrivateBlocks(plugin, this);
        }
        blocks.reload(conf().getConfigurationSection("private-blocks"), problems);
    }

    @Override
    protected void enable() {
        if (Bukkit.getPluginManager().getPermission("startyfy.claims.create") == null) { // everybody may, unless a permission plugin forbids it
            Bukkit.getPluginManager().addPermission(new org.bukkit.permissions.Permission("startyfy.claims.create", org.bukkit.permissions.PermissionDefault.TRUE));
        }
        index = new ClaimIndex();
        file = new DataFile(plugin, "claims", this::write);
        read(file.read());
        selections = Selections.hold(plugin, this);
        ClaimMenus menus = new ClaimMenus(this, plugin);
        visits = new Visits(this, plugin);
        listen(new GuardPlayers(this, plugin));
        listen(new GuardWorld(this, plugin));
        listen(blocks);
        listen(visits);
        LateEvents.register(this::listenLate, this, plugin);
        new ClaimCommands(this, plugin, menus).register();
        every(20L, visits::showBorders);
        if (plugin.sched().isFolia()) {
            every(10L, visits::watch);
        }
        plugin.lands(this);
        ClaimsApi.source(new ClaimsApi.Source() {
            @Override
            public ClaimInfo at(Location at) {
                return info(ClaimsModule.this.at(at));
            }

            @Override
            public boolean may(Player player, Location at, String flag) {
                Flag f = Flag.of(flag);
                return f != null && ClaimsModule.this.may(player, f, at);
            }

            @Override
            public Collection<ClaimInfo> of(UUID owner) {
                List<ClaimInfo> out = new ArrayList<>();
                ClaimsModule.this.of(owner, true).forEach(c -> out.add(info(c)));
                return out;
            }

            @Override
            public boolean touched(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
                return index.anyIn(world, new Box(minX, minY, minZ, maxX, maxY, maxZ));
            }
        });
        plugin.placeholders().add("claim", this::placeholder);
    }

    void listenLate(org.bukkit.event.Listener l) {
        listen(l);
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases);
    }

    @Override
    protected void disable() {
        plugin.lands(null);
        ClaimsApi.source(null);
        if (file != null) {
            file.write();
        }
        if (selections != null) {
            selections.drop(this);
        }
        told.clear();
        modest.clear();
    }

    static ClaimInfo info(Claim c) {
        return c == null ? null : new ClaimInfo(c.name, c.world, new int[] {c.box.x1, c.box.y1, c.box.z1}, new int[] {c.box.x2, c.box.y2, c.box.z2}, c.owners(), c.members());
    }

    // ---------------------------------------------------------------- questions

    ClaimIndex index() {
        return index;
    }

    Selections selections() {
        return selections;
    }

    Claim at(Location l) {
        return l.getWorld() == null ? null : index.at(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    Claim at(Block b) {
        return index.at(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    /** Whether the rules do not count for him. */
    boolean free(Player p) {
        return p.hasPermission(BYPASS) && !modest.contains(p.getUniqueId());
    }

    /** @return whether he is free of the rules now */
    boolean toggleFree(Player p) {
        if (!modest.remove(p.getUniqueId())) {
            modest.add(p.getUniqueId());
        }
        return free(p);
    }

    /** @param p null = nobody in particular */
    boolean may(Player p, Flag f, String world, int x, int y, int z) {
        return index.allowed(f, world, x, y, z, p == null ? null : p.getUniqueId(), usual) || p != null && f.strangers && free(p);
    }

    boolean may(Player p, Flag f, Location l) {
        return may(p, f, l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    boolean may(Player p, Flag f, Block b) {
        return may(p, f, b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    /** Asks and tells him when he may not; not more often than once a second. */
    boolean ask(Player p, Flag f, Block b) {
        if (may(p, f, b)) {
            return true;
        }
        refuse(p, at(b));
        return false;
    }

    boolean ask(Player p, Flag f, Location l) {
        if (may(p, f, l)) {
            return true;
        }
        refuse(p, at(l));
        return false;
    }

    void refuse(Player p, Claim c) {
        long now = System.currentTimeMillis();
        Long last = told.get(p.getUniqueId());
        if (last == null || now - last > 1000) {
            told.put(p.getUniqueId(), now);
            Compat.actionBar(p, plugin.messages().line(p, c == null ? "claims.denied-world" : "claims.denied",
                    "claim", c == null ? "" : c.name, "owner", c == null ? "" : Messages.literal(owners(c))));
        }
    }

    void forget(Player p) {
        told.remove(p.getUniqueId());
        modest.remove(p.getUniqueId());
    }

    @Override
    public boolean mayBuild(Player player, Location at) {
        return may(player, Flag.BUILD, at);
    }

    @Override
    public boolean mayEnter(Player player, Location at) {
        return may(player, Flag.ENTRY, at);
    }

    /** @param own only those he owns */
    List<Claim> of(UUID who, boolean own) {
        List<Claim> out = new ArrayList<>();
        for (Claim c : index.all()) {
            if (own ? c.owns(who) : c.has(who)) {
                out.add(c);
            }
        }
        out.sort((a, b) -> Long.compare(a.made, b.made));
        return out;
    }

    /** The highest number in permissions like startyfy.claims.count.5, or the one of the settings. */
    long limit(Player p, String what, long usually) {
        if (p.hasPermission(ADMIN) || p.hasPermission("startyfy.claims.unlimited")) {
            return Long.MAX_VALUE;
        }
        String head = "startyfy.claims." + what + ".";
        long best = -1;
        for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
            if (i.getValue() && i.getPermission().startsWith(head)) {
                try {
                    best = Math.max(best, Long.parseLong(i.getPermission().substring(head.length())));
                } catch (NumberFormatException ignored) {
                    // not one of ours
                }
            }
        }
        return best < 0 ? usually : best;
    }

    String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? p.getName() : names.getOrDefault(id, id.toString().substring(0, 8));
    }

    String owners(Claim c) {
        return people(c.owners());
    }

    String people(Collection<UUID> ids) {
        List<String> out = new ArrayList<>();
        for (UUID id : ids) {
            out.add(nameOf(id));
        }
        return out.isEmpty() ? plugin.messages().raw("claims.nobody", "-") : String.join(", ", out);
    }

    /** What texts about a claim may use. */
    String[] values(Claim c) {
        List<String> flags = new ArrayList<>();
        c.flags().forEach((f, v) -> {
            if (!f.text) {
                flags.add(f.id + "=" + plugin.messages().raw("claims.value." + v, v));
            }
        });
        return with(selections.size(c.box), "claim", c.name, "owners", Messages.literal(owners(c)), "members", Messages.literal(people(c.members())), "world", c.world,
                "from", c.box.x1 + " " + c.box.y1 + " " + c.box.z1, "to", c.box.x2 + " " + c.box.y2 + " " + c.box.z2, "priority", String.valueOf(c.priority),
                "flags", flags.isEmpty() ? plugin.messages().raw("claims.nobody", "-") : String.join(", ", flags));
    }

    void remember(UUID id, String name) {
        names.put(id, name);
    }

    /** He came back with another name. */
    void seen(Player p) {
        if (names.containsKey(p.getUniqueId()) && !p.getName().equals(names.put(p.getUniqueId(), p.getName()))) {
            save();
        }
    }

    private String placeholder(org.bukkit.OfflinePlayer player, String rest) {
        if (!on()) {
            return "";
        }
        Player p = player == null ? null : player.getPlayer();
        if (player != null && rest.equals("count")) {
            return String.valueOf(of(player.getUniqueId(), true).size());
        }
        if (p == null) {
            return "";
        }
        if (rest.equals("limit")) {
            long n = limit(p, "count", count);
            return n == Long.MAX_VALUE ? "∞" : String.valueOf(n);
        }
        Claim c = at(p.getLocation());
        switch (rest) {
            case "name": return c == null ? plugin.messages().raw("claims.free-land", "") : c.name;
            case "owner": return c == null ? "" : owners(c);
            case "role": return plugin.messages().raw("claims.role." + (c == null ? "none" : c.owns(p.getUniqueId()) ? "owner" : c.has(p.getUniqueId()) ? "member" : "stranger"), "");
            case "pvp": return plugin.messages().raw("claims.value." + (may(null, Flag.PVP, p.getLocation()) ? "allow" : "deny"), "");
            default: return null;
        }
    }

    // ---------------------------------------------------------------- making and removing

    static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");

    /** Whether he may have this place; tells him why not. @param self the claim that is made bigger, or null */
    boolean fits(Player p, org.bukkit.World world, Box box, Claim self) {
        Messages m = plugin.messages();
        boolean admin = p.hasPermission(ADMIN);
        if (closedWorlds.contains(world.getName()) && !admin) {
            m.send(p, "claims.closed-world");
            return false;
        }
        if (Math.min(box.width(), Math.min(box.height(), box.length())) < least && !admin) {
            m.send(p, "claims.too-small", "side", String.valueOf(least));
            return false;
        }
        long most = limit(p, "blocks", volume);
        if (box.volume() > most) {
            m.send(p, "claims.too-big", "count", m.number(box.volume()), "limit", m.number(most));
            return false;
        }
        Claim other = admin ? null : Overlap.blocker(index, world.getName(), box, p.getUniqueId(), self, gap);
        if (other != null) {
            m.send(p, gap > 0 && !other.box.touches(box) ? "claims.too-near" : "claims.overlaps", "claim", other.name, "owner", Messages.literal(owners(other)), "gap", String.valueOf(gap));
            return false;
        }
        return true;
    }

    /** All claims are made here. @return null when it is not possible; he knows why */
    Claim make(Player p, String name, org.bukkit.World world, Box box, int[] block, String kind) {
        Messages m = plugin.messages();
        if (!NAME.matcher(name).matches() || name.equalsIgnoreCase(GLOBAL) || Flag.of(name) != null) {
            m.send(p, "claims.bad-name");
            return null;
        }
        synchronized (this) { // on Folia two neighbours may ask at the same moment
            if (index.byName(name) != null) {
                m.send(p, "claims.name-taken", "claim", name);
                return null;
            }
            long most = limit(p, "count", count);
            if (of(p.getUniqueId(), true).size() >= most) {
                m.send(p, "claims.too-many", "limit", String.valueOf(most));
                return null;
            }
            if (!fits(p, world, box, null)) {
                return null;
            }
            Claim c = new Claim(name, world.getName(), box, System.currentTimeMillis(), block);
            c.kind = kind;
            c.owner(p.getUniqueId(), true);
            me.tearsmilk.startyfy.api.ClaimCreateEvent event = new me.tearsmilk.startyfy.api.ClaimCreateEvent(p, info(c));
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return null;
            }
            remember(p.getUniqueId(), p.getName());
            index.add(c);
            save();
            m.send(p, "claims.made", with(selections.size(box), "claim", name));
            visits.show(p, c);
            return c;
        }
    }

    static String[] with(String[] values, String... more) {
        String[] out = java.util.Arrays.copyOf(values, values.length + more.length);
        System.arraycopy(more, 0, out, values.length, more.length);
        return out;
    }

    void drop(Player p, Claim c) {
        if (index.remove(c)) {
            save();
            plugin.messages().send(p, "claims.removed", "claim", c.name);
        }
    }

    // ---------------------------------------------------------------- the file

    void save() {
        file.save();
    }

    Claim global(String world) {
        Claim g = index.global(world);
        if (g == null) {
            index.global(g = new Claim(GLOBAL, world, null, 0, null));
        }
        return g;
    }

    private static List<String> texts(Collection<UUID> ids) {
        List<String> out = new ArrayList<>();
        ids.forEach(i -> out.add(i.toString()));
        return out;
    }

    private YamlConfiguration write() {
        YamlConfiguration y = new YamlConfiguration();
        Set<UUID> used = new HashSet<>();
        for (Claim c : index.all()) {
            if (c.name.charAt(0) == 0) {
                continue; // the shadow of one that is being replaced
            }
            String k = "claims." + c.name.toLowerCase(Locale.ROOT) + ".";
            y.set(k + "name", c.name);
            y.set(k + "world", c.world);
            y.set(k + "box", c.box.toString());
            y.set(k + "made", c.made);
            if (c.priority != 0) {
                y.set(k + "priority", c.priority);
            }
            if (c.block != null) {
                y.set(k + "kind", c.kind);
                y.set(k + "block", c.block[0] + " " + c.block[1] + " " + c.block[2]);
            }
            double[] h = c.home;
            if (h != null) {
                y.set(k + "home", h[0] + " " + h[1] + " " + h[2] + " " + h[3] + " " + h[4]);
            }
            people(y, k, c, used);
        }
        for (Claim c : index.globals()) {
            y.set("worlds." + c.world.replace('.', '\u2024') + ".name", c.world);
            people(y, "worlds." + c.world.replace('.', '\u2024') + ".", c, used);
        }
        for (UUID id : used) {
            y.set("names." + id, nameOfAnyThread(id));
        }
        return y;
    }

    private String nameOfAnyThread(UUID id) {
        return names.get(id);
    }

    private static void people(YamlConfiguration y, String k, Claim c, Set<UUID> used) {
        used.addAll(c.owners());
        used.addAll(c.members());
        if (!c.owners().isEmpty()) {
            y.set(k + "owners", texts(c.owners()));
        }
        if (!c.members().isEmpty()) {
            y.set(k + "members", texts(c.members()));
        }
        c.flags().forEach((f, v) -> y.set(k + "flags." + f.id, v));
    }

    private void read(YamlConfiguration y) {
        ConfigurationSection n = y.getConfigurationSection("names");
        for (String k : n == null ? Collections.<String>emptySet() : n.getKeys(false)) {
            try {
                names.put(UUID.fromString(k), n.getString(k, "?"));
            } catch (IllegalArgumentException ignored) {
                // a broken line costs a name, nothing more
            }
        }
        ConfigurationSection all = y.getConfigurationSection("claims");
        for (String k : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(k);
            try {
                double[] b = numbers(s.getString("box"), 6);
                double[] block = s.getString("block") == null ? null : numbers(s.getString("block"), 3);
                Claim c = new Claim(s.getString("name", k), java.util.Objects.requireNonNull(s.getString("world")),
                        new Box((int) b[0], (int) b[1], (int) b[2], (int) b[3], (int) b[4], (int) b[5]), s.getLong("made"),
                        block == null ? null : new int[] {(int) block[0], (int) block[1], (int) block[2]});
                c.priority = s.getInt("priority");
                c.kind = s.getString("kind");
                c.home = s.getString("home") == null ? null : numbers(s.getString("home"), 5);
                people(s, c);
                index.add(c);
            } catch (RuntimeException e) {
                plugin.getLogger().severe("data/claims.yml: claim " + k + " cannot be read: " + e);
            }
        }
        ConfigurationSection worlds = y.getConfigurationSection("worlds");
        for (String k : worlds == null ? Collections.<String>emptySet() : worlds.getKeys(false)) {
            ConfigurationSection s = worlds.getConfigurationSection(k);
            Claim c = new Claim(GLOBAL, s.getString("name", k), null, 0, null);
            people(s, c);
            index.global(c);
        }
    }

    private static double[] numbers(String text, int n) {
        String[] p = text.split(" ");
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = Double.parseDouble(p[i]);
        }
        return out;
    }

    private static void people(ConfigurationSection s, Claim c) {
        s.getStringList("owners").forEach(i -> c.owner(UUID.fromString(i), true));
        s.getStringList("members").forEach(i -> c.member(UUID.fromString(i), true));
        ConfigurationSection f = s.getConfigurationSection("flags");
        for (String k : f == null ? Collections.<String>emptySet() : f.getKeys(false)) {
            Flag flag = Flag.of(k);
            if (flag != null) {
                c.flag(flag, f.getString(k));
            }
        }
    }
}
