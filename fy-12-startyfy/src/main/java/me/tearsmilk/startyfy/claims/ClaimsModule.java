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
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.PortalCreateEvent;

import java.io.IOException;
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
import java.util.function.BooleanSupplier;

/** Protected places of players. */
public final class ClaimsModule extends Module implements Lands {

    static final String ADMIN = "startyfy.claims.admin";
    static final String BYPASS = "startyfy.claims.bypass";
    static final String GLOBAL = "global";

    private ClaimIndex index = new ClaimIndex();
    private DataFile file;
    /** A move of a player is not on the disk yet. */
    private volatile boolean unsaved;
    private Selections selections;
    Visits visits;
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** Admins that asked to be treated like everybody. */
    private final Set<UUID> modest = ConcurrentHashMap.newKeySet();
    final Refusals refusals = new Refusals();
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
    ClaimBoosts boosts;
    ClaimStrength strength;
    /** Explosions that break what is in claims (raids); the flag explosions decides only for the others. */
    private volatile java.util.Set<String> raid = java.util.Collections.emptySet();
    private volatile boolean raidBlockable;
    /** A claim block got weaker in the file just now: the claims placed before keep their durability (once, when the claims are read). */
    private boolean keepFormer;
    private ClaimHolos holos;
    /** Tiers whose durability /ps unhide mends with a block of the same tier. */
    volatile java.util.Set<String> repairTiers = java.util.Collections.emptySet();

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
        java.util.Set<String> r = new java.util.HashSet<>();
        for (String x : conf().contains("raid-explosions") ? conf().getStringList("raid-explosions") : java.util.Arrays.asList("tnt", "tnt_minecart", "creeper")) {
            r.add(PrivateBlocks.source(x.trim()));
        }
        raid = r;
        raidBlockable = conf().getBoolean("players-may-block-raid", false);
        count = Math.max(0, conf().getInt("limit.count"));
        volume = Math.max(1, conf().getLong("limit.blocks"));
        if (blocks == null) {
            blocks = new PrivateBlocks(plugin, this);
        }
        org.bukkit.configuration.ConfigurationSection pb = conf().getConfigurationSection("private-blocks");
        TierUpgrade.Done done = TierUpgrade.upgrade(new java.io.File(plugin.getDataFolder(), "modules/claims.yml"), plugin.getLogger());
        if (done != TierUpgrade.Done.NOTHING) {
            pb = plugin.settings("modules/claims.yml").getConfigurationSection("private-blocks");
        }
        if (done == TierUpgrade.Done.LOWERED) {
            keepFormer = true;
        }
        blocks.reload(pb, problems);
        if (keepFormer && on()) { // else when the claims are read
            keepFormer();
        }
        if (on() && index != null) {
            cubes();
        }
        if (boosts == null) {
            boosts = new ClaimBoosts(this, plugin);
        }
        boosts.reload(plugin.settings("modules/claims.yml").getConfigurationSection("upgrades"), problems);
        if (holos != null) {
            holos.background(conf().getString("hologram.background", "#20000000"));
        }
        if (strength == null) {
            strength = new ClaimStrength(this, plugin);
        }
        strength.reload(plugin.settings("modules/claims.yml").getConfigurationSection("strength"), problems);
        repairTiers = new java.util.HashSet<>();
        plugin.settings("modules/claims.yml").getStringList("repair.tiers").forEach(x -> repairTiers.add(x.toLowerCase(java.util.Locale.ROOT)));
    }

    @Override
    protected void enable() {
        if (Bukkit.getPluginManager().getPermission("startyfy.claims.create") == null) { // everybody may, unless a permission plugin forbids it
            Bukkit.getPluginManager().addPermission(new org.bukkit.permissions.Permission("startyfy.claims.create", org.bukkit.permissions.PermissionDefault.TRUE));
        }
        index = new ClaimIndex();
        file = new DataFile(plugin, "claims", () -> ClaimFile.write(index, names));
        ClaimFile.read(file.read(), index, names, plugin.getLogger());
        cubes();
        if (keepFormer) {
            keepFormer();
        }
        identity("claims", this::moveOwner);
        selections = Selections.hold(plugin, this);
        ClaimMenus menus = new ClaimMenus(this, plugin);
        visits = new Visits(this, plugin);
        GuardPlayers players = new GuardPlayers(this, plugin);
        listen(players);
        listen(new GuardWorld(this, plugin));
        listen(blocks);
        listen(boosts);
        listen(visits);
        Listener end = new Listener() {};
        listen(end);
        refusals.forget();
        refusals.hear(players, end, plugin);
        refusals.hear(blocks, end, plugin);
        refusals.hear(PlayerMoveEvent.class, end, plugin);
        refusals.hear(PlayerTeleportEvent.class, end, plugin);
        refusals.hear(EntityChangeBlockEvent.class, end, plugin);
        refusals.hear(BlockIgniteEvent.class, end, plugin);
        refusals.hear(PortalCreateEvent.class, end, plugin);
        LateEvents.register(this::listenLate, this, plugin);
        new ClaimCommands(this, plugin, menus).register();
        every(20L, visits::showBorders);
        holos = new ClaimHolos(this, plugin);
        holos.background(conf().getString("hologram.background", "#20000000"));
        every(20L, holos::tick);
        every(20L, boosts::tick);
        blocks.recipes();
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

            @Override
            public int damage(org.bukkit.block.Block block, int amount) {
                return blocks.damage(block, amount);
            }

            @Override
            public boolean hiddenFromBaseSearch(Location at) {
                return blocks.hiddenFromBaseSearch(ClaimsModule.this.at(at));
            }

            @Override
            public int durability(org.bukkit.block.Block block) {
                Claim c = blocks.of(block);
                return c == null ? -1 : blocks.left(c);
            }
        });
        plugin.placeholders().add("claim", this::placeholder);
    }

    void listenLate(Listener l) {
        listen(l);
    }

    Cmd cmd(String name, String... aliases) {
        return command(name, aliases);
    }

    @Override
    protected void disable() {
        plugin.lands(null);
        ClaimsApi.source(null);
        if (holos != null) {
            holos.clear();
            holos = null;
        }
        if (blocks != null) {
            blocks.unrecipe();
        }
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
        return c == null ? null : new ClaimInfo(c.name, c.world, new int[] {c.box.x1, c.box.y1, c.box.z1}, new int[] {c.box.x2, c.box.y2, c.box.z2}, c.owners(), c.members(), c.home);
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

    /** Asks and tells him when he may not, at the end of the event and not more often than once a second. The caller cancels it. */
    boolean ask(Event event, Player p, Flag f, Block b) {
        if (may(p, f, b)) {
            return true;
        }
        refuse(event, p, at(b));
        return false;
    }

    boolean ask(Event event, Player p, Flag f, Location l) {
        if (may(p, f, l)) {
            return true;
        }
        refuse(event, p, at(l));
        return false;
    }

    void refuse(Event event, Player p, Claim c) {
        refusals.later(event, () -> refuse(p, c));
    }

    /** @param still whether it is still forbidden, asked at the end of the event */
    void refuse(Event event, BooleanSupplier still, Player p, Claim c) {
        refusals.later(event, still, () -> refuse(p, c));
    }

    /** At once: only where no other plugin can allow it again. */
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
                "flags", flags.isEmpty() ? plugin.messages().raw("claims.nobody", "-") : String.join(", ", flags),
                "block", blockName(c), "durability", blocks.left(c) < 0 ? plugin.messages().raw("claims.nobody", "-")
                        : blocks.left(c) + "/" + blocks.max(c),
                "left", String.valueOf(blocks.shownLeft(c)), "max", String.valueOf(blocks.shownMax(c)), "upgrades", boosts == null ? "-" : boosts.running(c),
                "x1", String.valueOf(c.box.x1), "y1", String.valueOf(c.box.y1), "z1", String.valueOf(c.box.z1),
                "x2", String.valueOf(c.box.x2), "y2", String.valueOf(c.box.y2), "z2", String.valueOf(c.box.z2),
                "group", c.group == null ? plugin.messages().raw("claims.ps.none", "-") : c.group, "blocks", String.valueOf(group(c).size()), "area", String.valueOf(area(c)));
    }

    /** Blocks of land (width x length) the claim or its whole group holds. */
    long area(Claim c) {
        long sum = 0;
        for (Claim o : group(c)) {
            sum += (long) o.box.width() * o.box.length();
        }
        return sum;
    }

    /** The name of the claim block that holds it, "-" for a claim of the axe. */
    String blockName(Claim c) {
        PrivateBlocks.Kind k = c.block == null ? null : blocks.kind(c.kind);
        if (k == null) {
            return plugin.messages().raw(c.block == null ? "claims.no-block" : "claims.nobody", "-");
        }
        String own = plugin.messages().raw("gui.claims.block-" + k.id + ".name", null);
        return own != null ? Messages.format(null, own) : k.id;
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
        return fits(p, world, box, self, false);
    }

    /** @param fixed the size comes from a claim block: the limit of blocks per claim does not count */
    boolean fits(Player p, org.bukkit.World world, Box box, Claim self, boolean fixed) {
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
        if (!fixed && box.volume() > most) {
            m.send(p, "claims.too-big", "count", m.number(box.volume()), "limit", m.number(most));
            return false;
        }
        if (fixed) { // claim blocks never overlap any claim, his own neither; side by side is fine (and can be merged)
            Claim in = Overlap.inside(index, world.getName(), box, self);
            if (in != null) {
                m.send(p, "claims.block-overlaps", "claim", in.name, "owner", Messages.literal(owners(in)), "move", String.valueOf(Overlap.away(box, in.box)));
                return false;
            }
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
            if (!fits(p, world, box, null, block != null)) {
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
            m.send(p, block != null ? "claims.block-placed" : "claims.made", with(selections.size(box), "claim", name));
            visits.show(p, c);
            return c;
        }
    }

    static String[] with(String[] values, String... more) {
        String[] out = java.util.Arrays.copyOf(values, values.length + more.length);
        System.arraycopy(more, 0, out, values.length, more.length);
        return out;
    }

    /**
     * Claim blocks are cubes now: a claim of a claim block that still reaches from the bottom of the world to the sky,
     * while its tier has a height, becomes the cube around its block. Claims of the axe and of kinds without a height stay.
     */
    private void cubes() {
        int n = 0;
        synchronized (this) {
            for (Claim c : new ArrayList<>(index.all())) {
                PrivateBlocks.Kind k = c.block == null ? null : blocks.kind(c.kind);
                org.bukkit.World w = k == null || k.height <= 0 ? null : Bukkit.getWorld(c.world);
                if (w == null) {
                    continue;
                }
                int min = me.tearsmilk.startyfy.axe.ServerBlocks.minY(w);
                int max = w.getMaxHeight() - 1;
                if (c.box.y1 > min || c.box.y2 < max) {
                    continue;
                }
                Box cube = new Box(c.box.x1, Math.max(min, c.block[1] - k.height), c.box.z1, c.box.x2, Math.min(max, c.block[1] + k.height), c.box.z2);
                if (index.replace(c, c.moved(c.name, cube))) {
                    n++;
                }
            }
        }
        if (n > 0) {
            save();
            plugin.getLogger().info(n + " claims of claim blocks are cubes around their block now, as their tiers say");
        }
    }

        /** Claims of a kind that starts weaker now get the difference as bought durability. */
    private void keepFormer() {
        keepFormer = false;
        int n = 0;
        for (Claim c : index.all()) {
            PrivateBlocks.Kind k = c.block == null ? null : blocks.kind(c.kind);
            if (k != null && k.former > k.durability) {
                c.bonus += k.former - k.durability;
                n++;
            }
        }
        if (n > 0) {
            writeNow();
            plugin.getLogger().info(n + " claims keep the durability their block had before it got weaker");
        }
    }

        // ---------------------------------------------------------------- groups (/ps merge)

    /**
     * Claims that /ps merge would add: claim blocks of the same tier that this owner owns, touching the group or each
     * other side by side, with the whole groups they are in. No Bukkit.
     */
    static List<Claim> mergeable(ClaimIndex index, Claim c, UUID who) {
        List<Claim> added = new ArrayList<>();
        if (c.block == null) {
            return added;
        }
        java.util.Set<Claim> seen = new java.util.LinkedHashSet<>(group(index, c));
        java.util.Deque<Claim> todo = new java.util.ArrayDeque<>(seen);
        while (!todo.isEmpty()) {
            Claim x = todo.poll();
            Box around = new Box(x.box.x1 - 1, x.box.y1 - 1, x.box.z1 - 1, x.box.x2 + 1, x.box.y2 + 1, x.box.z2 + 1);
            for (Claim y : index.touching(x.world, around)) {
                if (seen.contains(y) || y.block == null || !java.util.Objects.equals(y.kind, c.kind) || !y.owns(who) || !beside(x.box, y.box)) {
                    continue;
                }
                for (Claim mate : group(index, y)) { // a group it is in comes along whole
                    if (seen.add(mate)) {
                        added.add(mate);
                        todo.add(mate);
                    }
                }
            }
        }
        return added;
    }

    static List<Claim> group(ClaimIndex index, Claim c) {
        List<Claim> out = new ArrayList<>();
        out.add(c);
        String g = c.group;
        if (g != null) {
            for (Claim o : index.all()) {
                if (o != c && g.equals(o.group)) {
                    out.add(o);
                }
            }
        }
        return out;
    }

    /** The claims of its group, itself first; only itself when it is alone. */
    List<Claim> group(Claim c) {
        return group(index, c);
    }

    static boolean sameGroup(Claim a, Claim b) {
        return a != null && b != null && a.group != null && a.group.equals(b.group);
    }

    /** What was changed on one claim of a group goes to all of them: people, rules, home, upgrades. */
    void syncGroup(Claim from) {
        if (from.group == null) {
            return;
        }
        synchronized (this) {
            for (Claim o : group(from)) {
                if (o != from) {
                    o.share(from);
                }
            }
        }
        save();
    }

    /** Two squares side by side: they share a border over at least one block, without a gap and without overlapping. No Bukkit. */
    static boolean beside(Box a, Box b) {
        boolean xs = a.x1 <= b.x2 && b.x1 <= a.x2;
        boolean ys = a.y1 <= b.y2 && b.y1 <= a.y2;
        boolean zs = a.z1 <= b.z2 && b.z1 <= a.z2;
        if (xs && ys && zs) {
            return false; // they overlap
        }
        return ys && zs && (a.x2 + 1 == b.x1 || b.x2 + 1 == a.x1) || ys && xs && (a.z2 + 1 == b.z1 || b.z2 + 1 == a.z1)
                || xs && zs && (a.y2 + 1 == b.y1 || b.y2 + 1 == a.y1); // one face on another, also above each other
    }

    /**
     * Merges the claim with every claim block of the same tier and the same owner that touches it, and with those touching
     * them. People and owners are joined, rules and home come from this claim, upgrades keep the longest time of each.
     * @return the claims that were added to the group now
     */
    List<Claim> merge(Player p, Claim c) {
        List<Claim> added = new ArrayList<>();
        synchronized (this) {
            if (c.block == null || index.byName(c.name) != c) {
                return added;
            }
            java.util.Set<Claim> seen = new java.util.LinkedHashSet<>(group(index, c));
            added.addAll(mergeable(index, c, p.getUniqueId()));
            seen.addAll(added);
            if (added.isEmpty()) {
                return added;
            }
            String id = c.group != null ? c.group : c.name;
            for (boolean taken = true; taken; ) { // an id no claim outside of these has
                taken = false;
                for (Claim o : index.all()) {
                    if (id.equals(o.group) && !seen.contains(o)) {
                        taken = true;
                        id = id + "+";
                        break;
                    }
                }
            }
            java.util.Map<String, Long> boosts = new java.util.LinkedHashMap<>(c.boosts);
            for (Claim o : seen) {
                if (o != c) {
                    c.join(o);
                    o.boosts.forEach((k, v) -> boosts.merge(k, v, Math::max));
                }
            }
            c.boosts = java.util.Collections.unmodifiableMap(boosts);
            for (Claim o : seen) {
                o.group = id;
                if (o != c) {
                    o.share(c);
                }
            }
            c.group = id;
        }
        save();
        return added;
    }

    /** The claim leaves its group; it keeps a copy of what the group had. @return false when it was in none */
    boolean unmerge(Claim c) {
        synchronized (this) {
            if (c.group == null) {
                return false;
            }
            List<Claim> rest = group(c);
            rest.remove(c);
            c.group = null;
            if (rest.size() == 1) {
                rest.get(0).group = null;
            } else if (!rest.isEmpty() && c.name.equals(rest.get(0).group)) {
                String next = rest.get(0).name; // the group was named after this one
                rest.forEach(o -> o.group = next);
            }
        }
        save();
        return true;
    }

        boolean raid(String source) {
        return raid.contains(source);
    }

    /** Where players may forbid raids: a claim whose owner has set explosions to deny. */
    boolean raidBlocked(org.bukkit.block.Block b) {
        if (!raidBlockable) {
            return false;
        }
        Claim c = at(b);
        return c != null && "deny".equals(c.flag(Flag.EXPLOSIONS));
    }

        boolean manages(Player p, Claim c) {
        return c.owns(p.getUniqueId()) || p.hasPermission(ADMIN);
    }

        /** The claims on the disk before returning: a purchase must be there before it is paid. */
    /** @return false when the disk did not take it: then nothing may be charged */
    boolean writeNow() {
        try {
            file.writeNow();
            return true;
        } catch (java.io.IOException | RuntimeException e) {
            plugin.trouble("data/claims.yml was not written", e);
            return false;
        }
    }

        /** @return whether this call removed it */
    boolean drop(Player p, Claim c) {
        if (index.remove(c)) {
            save();
            plugin.messages().send(p, "claims.removed", "claim", c.name);
            return true;
        }
        return false;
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

    /**
     * Everything of one UUID belongs to the other. Claims the other has already stay his, they are never left without an owner:
     * both are the same person.
     */
    void moveOwner(UUID from, UUID to) throws IOException {
        synchronized (this) { // not while a claim is being made bigger or gets another name
            unsaved |= ClaimFile.move(index, names, from, to);
        }
        if (modest.remove(from)) {
            modest.add(to);
        }
        if (unsaved) {
            file.writeNow();
            unsaved = false;
        }
    }
}
