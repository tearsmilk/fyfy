package me.tearsmilk.eventyfy.tree;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.api.PresentOpenEvent;
import me.tearsmilk.eventyfy.eruption.Arc;
import me.tearsmilk.eventyfy.eruption.Drop;
import me.tearsmilk.eventyfy.eruption.Scatter;
import me.tearsmilk.eventyfy.eruption.Stage;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.loot.LootTable;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.terrain.TreeSpec;
import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** What happens at one tree: presents, their loot, the big present, lamps and bells. */
final class Party extends Stage {

    private static final int LAMPS = 20;

    private static final class Hit {
        final UUID player;
        final Location block;

        Hit(UUID player, Location block) {
            this.player = player;
            this.block = block;
        }
    }

    private final Presents owner;
    final PresentSpec spec;
    /** The first one is for the big present. */
    private final List<Location> spots;
    private final Location star;
    private final List<List<int[]>> lamps;
    /** Material of a lamp that is off, null = they do not blink. */
    private final String dark;

    private final List<Present> presents = new ArrayList<>();
    /** Blocks of the presents that stand there. Any thread. */
    private final Map<Location, Present> standing = new ConcurrentHashMap<>();
    /** From the threads of the players, looked at in the next tick. */
    private final Queue<Hit> hits = new ConcurrentLinkedQueue<>();
    private final Pace pace;
    /** When a player last clicked with the wrong button, and when he was last told so. */
    private final Map<UUID, Long> wrong = new ConcurrentHashMap<>();
    private final Map<UUID, Long> told = new ConcurrentHashMap<>();
    private volatile int waiting;
    private Present big;
    private boolean cooling;
    private boolean warned;
    private int coolEnd;

    Party(EventyFyPlugin plugin, Presents owner, Volcano v) {
        super(plugin, v, false);
        this.owner = owner;
        this.spec = v.kind.presents;
        this.pace = new Pace(spec.cooldown);
        this.spots = v.mountain().spots();
        Location top = v.mountain().star();
        this.star = (top == null ? v.mountain().crater() : top.add(0.5, 0, 0.5)).add(0, 1.2, 0);
        this.lamps = v.mountain().lights();
        List<String> off = v.kind.mountain instanceof TreeSpec && spec.blink > 0 ? ((TreeSpec) v.kind.mountain).dark().names() : Collections.emptyList();
        this.dark = off.isEmpty() ? null : off.get(0);
        begin();
        v.mountain().hot(true); // the lamps go on
        for (int i = 0; i < 3; i++) {
            float pitch = 0.8f + 0.3f * i;
            later(8 + 14 * i, () -> Compat.sound(star, "block.note_block.chime", 4f, pitch));
        }
    }

    // ---------------------------------------------------------------- the clock

    @Override
    protected void step(int now, List<Player> near) {
        for (Hit h; (h = hits.poll()) != null; ) { // one after another: only one can be the last
            Present at = standing.get(h.block);
            Player p = at == null ? null : player(near, h.player);
            if (p != null && canTake(p) && pace.may(h.player, now)) {
                at.hit(p, h.block, now, near);
            }
        }
        presents.forEach(p -> p.tick(now, near));
        presents.removeIf(p -> p.state() == Present.State.GONE);
        waiting = presents.size();
        if (cooling && big != null && !warned && big.state() == Present.State.CLOSED && secondsLeft() <= 25) {
            warned = true;
            announce("big.warning", "seconds", String.valueOf(secondsLeft()));
        }
        atmosphere(now, near);
    }

    private static Player player(List<Player> near, UUID id) {
        for (Player p : near) {
            if (p.getUniqueId().equals(id)) {
                return p;
            }
        }
        return null;
    }

    @Override
    protected boolean over() {
        return cooling && presents.isEmpty();
    }

    @Override
    protected void broken(Throwable why) {
        owner.broken(this, why);
    }

    private int secondsLeft() {
        return Math.max(0, (coolEnd - now() + 19) / 20);
    }

    /** Presents and pieces of loot. Any thread. */
    int all() {
        return waiting + lying;
    }

    /** Presents thrown so far. Any thread. */
    int sent() {
        return thrown;
    }

    // ---------------------------------------------------------------- the presents

    void start(int ticks) {
        int players = Math.max(volcano.players, (int) near().stream().filter(p -> volcano.inZone(p.getLocation())).count());
        double factor = lootFactor();
        int total = factor <= 0 ? 0 : Scatter.amount(spec.amount * factor, spec.amountPerPlayer * factor, players, spec.amountMax);
        int length = Math.max(1, ticks / spec.waves);
        for (int w = 0; w < spec.waves; w++) {
            int amount = Scatter.share(total, spec.waves, w);
            if (amount > 0) {
                later(w * length + 1, () -> wave(amount));
            }
        }
    }

    void cooling(int ticks) {
        cooling = true;
        coolEnd = now() + ticks;
        int last = Math.round(spec.last * (float) Math.min(1, lootFactor()));
        if (last > 0) {
            later(1, () -> wave(last));
        }
        if (!spots.isEmpty() && random.nextDouble() * 100 < spec.bigChance) {
            later(Math.min(80, ticks / 4 + 1), () -> {
                big = new Present(this, spec.big, true, spots.get(0), null, now());
                presents.add(big);
                dust("firework", star, 40, 0.6, 0.15);
            });
        }
    }

    /** Presents fly out of the branches, one after another. */
    private void wave(int amount) {
        List<Location> free = new ArrayList<>(spots.subList(Math.min(1, spots.size()), spots.size()));
        presents.forEach(p -> free.remove(p.cell));
        Collections.shuffle(free, random);
        int n = Math.min(amount, free.size());
        for (int i = 0; i < n; i++) {
            Location to = free.get(i);
            later(5 + i * 4, () -> {
                PresentSpec.Tier tier = spec.pick(random);
                if (tier != null && presents.stream().noneMatch(p -> p.cell.equals(to))) {
                    Location foot = volcano.mountain().crater();
                    Arc way = new Throw((x, y, z) -> !place.world.getBlockAt(x, y, z).isPassable())
                            .find(star.getX(), star.getZ(), foot.getY(), star.getY(), to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
                    presents.add(new Present(this, tier, false, to, way, now()));
                    thrown++;
                    Location from = new Location(place.world, way.x, way.y, way.z);
                    dust("item_snowball", from, 15, 0.5, 0.05);
                    Compat.sound(from, "entity.firework_rocket.launch", 2f, 1.3f);
                }
            });
        }
        dust("firework", star, 50, 0.4, 0.2);
        Compat.sound(star, "block.bell.use", 4f, 1.2f);
        String text = text("present.wave", "count", String.valueOf(n));
        if (n > 0 && !text.isEmpty()) {
            near().forEach(p -> Compat.actionBar(p, text));
        }
    }

    /** A present stands on its place now. */
    void down(Present p) {
        if (p.big) {
            announce("big.landed", "hits", String.valueOf(p.health.full));
        } else if (p.tier.special && !plugin.messages().raw("present." + p.tier.id + "-landed", "").isEmpty()) {
            announce("present." + p.tier.id + "-landed");
        }
    }

    /** Free block of the plan. */
    boolean cell(Block b) {
        return b.isEmpty() && volcano.mountain().owns(b);
    }

    void stands(Block b, Present p) {
        standing.put(b.getLocation(), p);
    }

    void gone(Block b) {
        standing.remove(b.getLocation());
    }

    /** Any thread. */
    boolean isPresent(Location block) {
        return standing.containsKey(block);
    }

    /** Any thread. */
    boolean near(Location l) {
        return place.world.equals(l.getWorld()) && place.flatDistance(l) < place.reach + 5;
    }

    /** Somebody has hit this block. Any thread. */
    void hit(Player p, Location block) {
        hits.add(new Hit(p.getUniqueId(), block));
    }

    /** Somebody wants to open it like a chest. His thread. */
    void wrong(Player p) {
        long now = System.nanoTime();
        wrong.put(p.getUniqueId(), now);
        Long before = told.get(p.getUniqueId());
        if (before == null || now - before > 4_000_000_000L) {
            told.put(p.getUniqueId(), now);
            Compat.actionBar(p, text("present.hint"));
        }
    }

    /** The arm moves after a click with the wrong button as well: that is no hit. */
    boolean justWrong(Player p) {
        Long at = wrong.get(p.getUniqueId());
        return at != null && System.nanoTime() - at < 150_000_000L;
    }

    /** Players under the dome who can take part. */
    int visitors() {
        return (int) near().stream().filter(p -> canTake(p) && volcano.inZone(p.getLocation())).count();
    }

    int any(int n) {
        return random.nextInt(n);
    }

    /** The nearest place where nothing stands or comes down. */
    Location beside(Present p, Location from) {
        List<Location> free = new ArrayList<>(spots.subList(1, spots.size()));
        presents.forEach(o -> free.remove(o.cell));
        Location to = free.stream().min(Comparator.comparingDouble(l -> l.distanceSquared(from))).map(l -> l.clone().add(0.5, 0, 0.5))
                .orElseGet(() -> p.middle().add(0, p.big ? 2.6 : 0.6, 0)); // no place is free: on top of it
        to.setYaw(from.getYaw());
        to.setPitch(from.getPitch());
        return to;
    }

    boolean allowed(Player p, Present present) {
        PresentOpenEvent event = new PresentOpenEvent(volcano, p, present.tier.id);
        Bukkit.getPluginManager().callEvent(event);
        return !event.isCancelled();
    }

    // ---------------------------------------------------------------- what is inside

    void opened(Player p, Present present, Location top) {
        UUID id = p.getUniqueId();
        List<LootTable.Prize> prizes = plugin.loot().roll(present.tier.loot, present.tier.rolls, random);
        plugin.stats().add(id, p.getName(), present.big ? Stats.Stat.BIG : Stats.Stat.PRESENTS, 1);
        if (present.big) {
            plugin.loot().owe(id, p.getName(), prizes, plugin.messages().plain("big.source"));
            volcano.score.heart(id, p.getName());
            prizes.forEach(z -> money(id, p.getName(), z));
            Health.Fighter best = present.health.best();
            announce(prizes.isEmpty() ? "big.beaten-nothing" : "big.beaten", "player", p.getName(), "prizes", plugin.loot().describe(prizes),
                    "top", best.name, "hits", String.valueOf(best.hits), "all", String.valueOf(present.health.full));
            dust("totem_of_undying", p.getLocation().add(0, 1, 0), 60, 0.6, 0.4);
            Compat.sound(p.getLocation(), "ui.toast.challenge_complete", 2f, 1f);
            return;
        }
        Compat.actionBar(p, text("present.burst", "tier", name(present.tier)));
        if (spec.burst) {
            for (LootTable.Prize z : prizes) {
                Location to = landing(present, p.getLocation());
                add(z, Arc.between(top.getX(), top.getY(), top.getZ(), to.getX(), to.getY(), to.getZ(), 1 + random.nextDouble()), to);
            }
            return;
        }
        if (prizes.isEmpty()) {
            return;
        }
        plugin.loot().owe(id, p.getName(), prizes, plugin.messages().plain("present.source"));
        volcano.score.loot(id, p.getName(), prizes.size());
        plugin.stats().add(id, p.getName(), Stats.Stat.LOOT, prizes.size());
        for (LootTable.Prize z : prizes) {
            money(id, p.getName(), z);
            ItemStack item = z.entry.item == null ? null : z.entry.item(plugin.loot().saved()::get);
            String name = plugin.loot().name(z.entry, item, z.amount);
            tell(p, "present.got", "amount", item == null ? "1" : String.valueOf((int) z.amount), "item", name);
            if (z.entry.rare) {
                announce(key("loot.rare"), "player", p.getName(), "item", name);
            }
        }
    }

    /** A free place a few steps away, else where the player stands. */
    private Location landing(Present present, Location player) {
        Location at = present.cell;
        for (int i = 0; i < 40; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            double way = 1.5 + random.nextDouble() * 2.5;
            int x = (int) Math.floor(at.getX() + 0.5 + Math.cos(a) * way);
            int z = (int) Math.floor(at.getZ() + 0.5 + Math.sin(a) * way);
            Integer y = Math.hypot(x - place.x, z - place.z) > place.radius - 2 ? null : ground(x, at.getBlockY() + 2, z);
            if (y == null || Math.abs(y + 1 - at.getBlockY()) > 2) {
                continue;
            }
            Location l = new Location(place.world, x + 0.5, y + 1.05, z + 0.5);
            if (i > 25 || drops.stream().noneMatch(d -> d.at().distanceSquared(l) < 0.8)) {
                return l;
            }
        }
        return player;
    }

    /** Under the dome the highest block would be the glass. */
    @Override
    protected Integer ground(int x, int near, int z) {
        boolean free = false;
        for (int y = near + 2; y > near - 8; y--) {
            Block b = place.world.getBlockAt(x, y, z);
            if (b.isPassable() && !b.isLiquid()) {
                free = true;
            } else if (free) {
                return y;
            }
        }
        return null;
    }

    @Override
    protected boolean fiery() {
        return false;
    }

    @Override
    protected String key(String common) {
        return common.equals("loot.source") ? "present.source" : common.equals("loot.rare") ? "present.rare-item" : common;
    }

    @Override
    protected void landed(Drop d) {
        Compat.sound(d.at(), "entity.item.pickup", 0.4f, 0.6f);
    }

    // ---------------------------------------------------------------- texts

    /** Raw, with colour codes. */
    String name(PresentSpec.Tier tier) {
        return plugin.messages().raw("present.tier." + tier.id, "&f" + tier.id);
    }

    List<String> label(Present p) {
        List<String> out = new ArrayList<>();
        for (String line : plugin.messages().rawList((p.big ? "big.look" : "present.look") + (p.health.damage() > 0 ? "-hit" : ""))) {
            out.add(Messages.format(null, line, values(p)));
        }
        return out;
    }

    /** For the line over the hotbar. */
    String bar(Present p) {
        return text("present.bar", values(p));
    }

    private String[] values(Present p) {
        int lit = (int) Math.ceil(LAMPS * (1 - p.health.damage()));
        StringBuilder bar = new StringBuilder(p.health.quarter() > 2 ? "&a" : p.health.quarter() == 2 ? "&e" : "&c");
        for (int i = 0; i < LAMPS; i++) {
            bar.append(i == lit ? "&7" : "").append('|');
        }
        return new String[] {"tier", name(p.tier), "bar", bar.toString(), "left", String.valueOf(p.health.left()), "hits", String.valueOf(p.health.full)};
    }

    /** Pieces of this block fly around. */
    void chips(BlockData of, Location at, int count, double spread) {
        Particle p = Compat.particle("block");
        p = p != null ? p : Compat.particle("block_crack");
        if (p != null) {
            place.world.spawnParticle(p, at, count, spread, spread, spread, 0.1, of);
        }
    }

    // ---------------------------------------------------------------- lamps, bells, the star

    private void atmosphere(int now, List<Player> near) {
        if (dark != null && lamps.size() > 1 && now > 100 && now % spec.blink == 0) {
            int turn = now / spec.blink;
            volcano.mountain().unpaint(lamps.get((turn + lamps.size() - 1) % lamps.size()));
            volcano.mountain().paint(lamps.get(turn % lamps.size()), dark);
        }
        if (spec.bells > 0 && now % spec.beat == 0) {
            Integer note = spec.melody.get(now / spec.beat % spec.melody.size());
            if (note != null) {
                float pitch = (float) Math.pow(2, (note - 12) / 12.0);
                for (Player p : near) {
                    double away = Math.max(0, place.flatDistance(p.getLocation()) - place.radius);
                    float volume = (float) (spec.bells * Math.max(0, 1 - away / 40));
                    if (volume > 0.02) {
                        p.playSound(p.getLocation().add(0, 3, 0), "block.note_block.bell", volume, pitch);
                    }
                }
            }
        }
        if (spec.beam && now % 20 == 0) {
            Location at = star.clone();
            for (int i = 0; i < 40; i++) {
                dust("end_rod", at.add(0, 1.4, 0), 1, 0.05, 0);
            }
        }
    }

    // ---------------------------------------------------------------- the end

    @Override
    protected void close(boolean aborted, boolean entities) {
        boolean lost = big != null && (big.state() == Present.State.CLOSED || big.state() == Present.State.FLYING);
        presents.forEach(p -> p.end(entities));
        presents.clear();
        waiting = 0;
        standing.clear();
        if (entities) {
            lamps.forEach(g -> volcano.mountain().unpaint(g));
        }
        if (lost && !aborted) {
            announce("big.lost");
        }
    }
}
