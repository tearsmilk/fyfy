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
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** What happens at one tree: presents, their loot, the big present, lamps and bells. */
final class Party extends Stage {

    private static final class Click {
        final UUID player;
        final Present present;

        Click(UUID player, Present present) {
            this.player = player;
            this.present = present;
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
    private final Queue<Click> clicks = new ConcurrentLinkedQueue<>();
    private final Set<UUID> hits = ConcurrentHashMap.newKeySet();
    private volatile int waiting;
    private Present big;
    private boolean cooling;
    private boolean warned;
    private int coolEnd;

    Party(EventyFyPlugin plugin, Presents owner, Volcano v) {
        super(plugin, v, false);
        this.owner = owner;
        this.spec = v.kind.presents;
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
        for (Click c; (c = clicks.poll()) != null; ) {
            Player p = player(near, c.player);
            if (p != null) {
                c.present.click(p, now);
            }
        }
        if (!hits.isEmpty()) {
            for (Present present : presents) {
                if (present.opener() != null && hits.contains(present.opener())) {
                    present.interrupt(player(near, present.opener()), "present.hit");
                }
            }
            hits.clear();
        }
        presents.forEach(p -> p.tick(now, near));
        presents.removeIf(p -> p.state() == Present.State.GONE);
        waiting = presents.size();
        if (cooling && big != null && !warned && big.state() == Present.State.CLOSED && secondsLeft() * 20 < big.tier.open * 2 + 100) {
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

    /** Presents fly from the star, one after another. */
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
                    presents.add(new Present(this, tier, false, to, star, now()));
                    thrown++;
                    Compat.sound(star, "entity.firework_rocket.launch", 2f, 1.3f);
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
            announce("big.appeared", "seconds", String.valueOf((p.tier.open + 19) / 20));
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
    void click(Player p, Location block) {
        Present there = standing.get(block);
        if (there != null) {
            clicks.add(new Click(p.getUniqueId(), there));
        }
    }

    /** Any thread. */
    void hit(UUID player) {
        hits.add(player);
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

    boolean mayOpen(Player p) {
        if (!canTake(p)) {
            return false;
        }
        for (Present other : presents) {
            if (p.getUniqueId().equals(other.opener())) {
                other.interrupt(p, "present.far");
            }
        }
        return true;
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
            announce(prizes.isEmpty() ? "big.won-nothing" : "big.won", "player", p.getName(), "prizes", plugin.loot().describe(prizes));
            dust("totem_of_undying", p.getLocation().add(0, 1, 0), 60, 0.6, 0.4);
            Compat.sound(p.getLocation(), "ui.toast.challenge_complete", 2f, 1f);
            return;
        }
        Compat.actionBar(p, text("present.opened", "tier", name(present.tier)));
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

    /** A free place a few steps away, else where the opener stands. */
    private Location landing(Present present, Location opener) {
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
        return opener;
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

    List<String> label(Present p, String opener, int percent) {
        List<String> out = new ArrayList<>();
        String path = !opener.isEmpty() ? "present.hologram-opening" : p.big ? "big.hologram" : "present.hologram";
        for (String line : plugin.messages().rawList(path)) {
            out.add(Messages.format(null, line, "tier", name(p.tier), "player", opener, "percent", String.valueOf(percent)));
        }
        return out;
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
