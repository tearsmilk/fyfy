package me.tearsmilk.volcanofy.eruption;

import me.tearsmilk.volcanofy.VolcanoFyPlugin;
import me.tearsmilk.volcanofy.event.Place;
import me.tearsmilk.volcanofy.event.Score;
import me.tearsmilk.volcanofy.event.Volcano;
import me.tearsmilk.volcanofy.loot.LootTable;
import me.tearsmilk.volcanofy.stats.Stats;
import me.tearsmilk.volcanofy.util.Compat;
import me.tearsmilk.volcanofy.util.Items;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Everything one volcano throws out. Lives on the thread that owns the place: one timer moves all of it, and all methods
 * except {@link #finished} are called there. Nothing here is written to the disk: after a crash no piece of loot, no bomb
 * and no heart is left over, and what players have in their hands is what the game has saved.
 */
final class Eruption {

    static final int[] RED = {255, 60, 20};

    /** Something that happens at a certain tick. */
    private static final class Task {
        final int at;
        final int order;
        final Runnable run;

        Task(int at, int order, Runnable run) {
            this.at = at;
            this.order = order;
            this.run = run;
        }
    }

    private final VolcanoFyPlugin plugin;
    private final Eruptions owner;
    final Volcano volcano;
    final Place place;
    final EruptionSpec spec;
    final Rules rules;
    final Random random = new Random();
    final String trail;

    private final Runnable cancel;
    private int tick;
    private int order;
    private final PriorityQueue<Task> tasks = new PriorityQueue<>((a, b) -> a.at != b.at ? Integer.compare(a.at, b.at) : Integer.compare(a.order, b.order));
    private final List<Drop> drops = new ArrayList<>();
    private final List<Bomb> bombs = new ArrayList<>();
    private final List<Stream> streams = new ArrayList<>();
    private final List<Ash> clouds = new ArrayList<>();
    private final Map<String, Particle> particles = new HashMap<>();
    private volatile Heart heart;
    private boolean cooling;
    private int coolEnd;
    private volatile boolean finished;
    private volatile boolean ended;
    volatile int thrown;
    volatile int lying;

    Eruption(VolcanoFyPlugin plugin, Eruptions owner, Volcano v) {
        this.plugin = plugin;
        this.owner = owner;
        this.volcano = v;
        this.place = v.place();
        this.spec = v.kind.eruption;
        this.rules = new Rules(plugin.getConfig(), place);
        this.trail = spec.trail;
        this.cancel = plugin.sched().regionTimer(place.at(0), this::tick);
    }

    // ---------------------------------------------------------------- the clock

    int now() {
        return tick;
    }

    private void later(int ticks, Runnable run) {
        tasks.add(new Task(tick + ticks, order++, run));
    }

    private void tick() {
        if (ended) {
            return;
        }
        tick++;
        try {
            List<Player> near = near();
            while (!tasks.isEmpty() && tasks.peek().at <= tick) {
                tasks.poll().run.run();
            }
            drops.forEach(d -> d.tick(tick, near));
            drops.removeIf(Drop::over);
            bombs.forEach(b -> b.tick(tick, near));
            bombs.removeIf(Bomb::over);
            streams.forEach(s -> s.tick(tick, near));
            streams.removeIf(Stream::over);
            clouds.forEach(c -> c.tick(tick, near));
            Heart h = heart;
            if (h != null) {
                h.tick(tick, near);
            }
            if (tick % 40 == 0) {
                near.forEach(p -> displays().clean(p.getInventory()));
            }
            lying = drops.size();
            finished = cooling && tasks.isEmpty() && drops.isEmpty()
                    && (h == null || h.state() == Heart.State.WON || h.state() == Heart.State.LOST);
        } catch (RuntimeException | LinkageError e) {
            owner.broken(this, e);
        }
    }

    /** Until the mountain begins to sink, and a heart that is still on it is lost. */
    int secondsLeft() {
        return Math.max(0, (coolEnd - tick + 19) / 20);
    }

    boolean finished() {
        return finished;
    }

    /** Players around, all of them owned by this thread. */
    private List<Player> near() {
        List<Player> out = new ArrayList<>();
        for (Player p : place.world.getPlayers()) {
            if (place.flatDistance(p.getLocation()) < place.reach + 48 && plugin.sched().owns(p)) {
                out.add(p);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- the eruption

    void start(int ticks) {
        int players = Math.max(volcano.players, (int) near().stream().filter(p -> volcano.inZone(p.getLocation())).count());
        int total = rules.lootFactor <= 0 ? 0 : Scatter.amount(spec.amount * rules.lootFactor, spec.amountPerPlayer * rules.lootFactor, players, spec.amountMax);
        int danger = rules.dangerFactor <= 0 ? 0 : Scatter.amount(spec.bombs * rules.dangerFactor, spec.bombsPerPlayer * rules.dangerFactor, players, spec.bombsMax);
        int length = Math.max(1, ticks / spec.waves);
        for (int w = 0; w < spec.waves; w++) {
            int begin = w * length;
            later(begin + 1, () -> roar(1.2f));
            for (Scatter.Aim a : Scatter.wave(spec.pattern, Scatter.share(total, spec.waves, w), Math.max(1, length * 2 / 5), random)) {
                later(begin + 10 + a.delay, () -> loot(a.angle, a.far));
            }
            for (int i = 0; i < danger; i++) {
                int at = begin + 10 + random.nextInt(length);
                if (at + spec.bombWarning < ticks) {
                    later(at, this::bomb);
                }
            }
        }
        if (rules.dangerFactor > 0) {
            for (int i = 0; i < spec.streams; i++) {
                int at = 20 + ticks * i / spec.streams;
                later(at, () -> stream(Math.max(20, Math.min(spec.streamTicks, ticks - at))));
            }
            for (int i = 0; i < spec.ashClouds; i++) {
                double angle = Math.PI * 2 * i / spec.ashClouds + random.nextDouble();
                later(30, () -> clouds.add(new Ash(this, angle)));
            }
        }
    }

    void cooling(int ticks) {
        cooling = true;
        coolEnd = tick + ticks;
        clouds.clear();
        roar(0.7f);
        volcano.mountain().hot(false);
        int last = Math.round(spec.lastLoot * (float) Math.min(1, rules.lootFactor));
        for (Scatter.Aim a : Scatter.wave(Scatter.Pattern.RING, last, 10, random)) {
            later(5 + a.delay, () -> loot(a.angle, a.far * 0.5));
        }
        if (rules.heart && random.nextDouble() * 100 < spec.heartChance) {
            later(Math.min(80, ticks / 4), () -> { // the lake has to become a crust first
                ItemStack look = Items.parse(spec.heartItem);
                Location at = volcano.mountain().crater();
                heart = new Heart(this, look == null ? new ItemStack(Material.MAGMA_CREAM) : look, at, tick);
                announce(rules.hold ? "heart.appeared-hold" : "heart.appeared", "seconds", String.valueOf(secondsLeft()));
                Compat.sound(at, "block.beacon.power_select", 4f, 0.6f);
            });
        }
    }

    private Location vent() {
        List<Location> all = volcano.mountain().vents();
        return all.get(random.nextInt(all.size()));
    }

    private void roar(float pitch) {
        for (Location l : volcano.mountain().vents()) {
            Compat.sound(l, "entity.generic.explode", 6f, pitch * 0.6f);
            Location up = l.clone();
            dust("lava", up, 40, 1, 0);
            for (int i = 0; i < 10; i++) {
                up.add(0, 1.2, 0);
                dust(trail, up, 6, 0.5, 0.05);
                dust("large_smoke", up, 5, 0.8, 0.02);
            }
        }
    }

    /** Throw one piece. Where it comes down is chosen before it flies. */
    private void loot(double angle, double far) {
        List<LootTable.Prize> rolled = plugin.loot().roll(spec.loot, 1, random);
        if (rolled.isEmpty()) {
            return; // the chance of the line did not pass
        }
        LootTable.Prize z = rolled.get(0);
        ItemStack item = z.entry.item == null ? null : z.entry.item(plugin.loot().saved()::get);
        if (z.entry.item != null && item == null || z.amount <= 0) {
            return; // reported when the file was read
        }
        Location to = landing(angle, far);
        if (to == null) {
            return;
        }
        Location from = vent();
        Arc arc = Arc.between(from.getX(), from.getY() + 1, from.getZ(), to.getX(), to.getY(), to.getZ(), spec.height * (0.8 + random.nextDouble() * 0.5));
        ItemStack look = item != null ? item : plugin.loot().tables().icon(z.entry);
        drops.add(new Drop(this, z, item, look, plugin.loot().name(z.entry, item, z.amount), arc, to, tick));
        thrown++;
        Compat.sound(from, "entity.firework_rocket.launch", 2f, 0.6f);
    }

    /** Free ground on this side of the mountain; other places when there is none. */
    private Location landing(double angle, double far) {
        World w = place.world;
        for (int i = 0; i < 40; i++) {
            double a = angle + (random.nextDouble() - 0.5) * (i < 12 ? 0.05 * i : Math.PI * 2);
            double way = Scatter.distance(place.radius + 2, Math.max(place.radius + 3, place.reach - 1.5), i == 0 ? far : (far + random.nextDouble() * 0.05 * i) % 1);
            Location l = land(w, a, way, i >= 24);
            if (l != null && (i >= 30 || free(l))) {
                return l;
            }
        }
        // no good ground around at all: the slope of the mountain itself
        for (int i = 0; i < 20; i++) {
            Location l = land(w, random.nextDouble() * Math.PI * 2, place.radius * (0.6 + 0.4 * random.nextDouble()), true);
            if (l != null) {
                return l;
            }
        }
        return null;
    }

    private Location land(World w, double angle, double way, boolean water) {
        int x = (int) Math.floor(place.x + 0.5 + Math.cos(angle) * way);
        int z = (int) Math.floor(place.z + 0.5 + Math.sin(angle) * way);
        if (!Ground.loaded(w, x, z)) {
            return null;
        }
        int near = surface(x, z);
        Integer y = Ground.y(w, x, near, z);
        Location l;
        if (y == null) {
            y = water ? Ground.water(w, x, near, z) : null;
            if (y == null) {
                return null;
            }
            l = new Location(w, x + 0.5, y + 1, z + 0.5);
        } else {
            l = Ground.top(w, x, y, z);
        }
        return Math.abs(y - near) <= 30 && plugin.volcanoes().mayLand(l) ? l : null;
    }

    private boolean free(Location l) {
        for (Drop d : drops) {
            if (Math.hypot(d.at().getX() - l.getX(), d.at().getZ() - l.getZ()) < 2) {
                return false;
            }
        }
        return true;
    }

    /** The y of the ground there; the height of the place where nothing is known. */
    int surface(int x, int z) {
        int y = volcano.mountain().surfaceY(x, z);
        return y == Place.NO_GROUND ? place.y : y;
    }

    private void bomb() {
        List<Player> targets = new ArrayList<>();
        for (Player p : near()) {
            if (canTake(p) && volcano.inZone(p.getLocation())) {
                targets.add(p);
            }
        }
        double x;
        double z;
        double a = random.nextDouble() * Math.PI * 2;
        if (!targets.isEmpty() && random.nextInt(5) < 3) { // most of them fall near somebody
            Location l = targets.get(random.nextInt(targets.size())).getLocation();
            double off = random.nextDouble() * 3;
            x = l.getX() + Math.cos(a) * off;
            z = l.getZ() + Math.sin(a) * off;
        } else {
            double way = Scatter.distance(place.radius * 0.5, place.reach - 1, random.nextDouble());
            x = place.x + Math.cos(a) * way;
            z = place.z + Math.sin(a) * way;
        }
        bomb((int) Math.floor(x), (int) Math.floor(z));
    }

    private void bomb(int x, int z) {
        Integer y = Ground.loaded(place.world, x, z) ? Ground.y(place.world, x, surface(x, z), z) : null;
        if (y == null) {
            return;
        }
        Location to = Ground.top(place.world, x, y, z);
        Location from = vent();
        Arc arc = Arc.between(from.getX(), from.getY() + 1, from.getZ(), to.getX(), to.getY(), to.getZ(), spec.height * (0.6 + random.nextDouble() * 0.6));
        Material m = Compat.material(spec.bombBlock);
        BlockData look = (m == null || !m.isBlock() || m.isAir() ? Material.MAGMA_BLOCK : m).createBlockData();
        bombs.add(new Bomb(this, arc, to, look, tick));
    }

    private static long column(int[] c) {
        return (long) c[0] << 32 ^ c[2] & 0xffffffffL;
    }

    private void stream(int ticks) {
        List<List<int[]>> known = new ArrayList<>(volcano.mountain().streams());
        Collections.shuffle(known, random);
        List<int[]> path = null;
        for (List<int[]> k : known) {
            if (path == null && k.size() > 3 && streams.stream().noneMatch(s -> s.isAt(k))) {
                path = new ArrayList<>(k);
            }
        }
        double foot = place.radius + 5;
        StreamPath.Heights heights = (x, z) -> Math.hypot(x - place.x, z - place.z) > place.reach || !Ground.loaded(place.world, x, z)
                ? null : Ground.y(place.world, x, surface(x, z), z);
        if (path == null) { // the mountain names no paths: from the rim down
            double angle = random.nextDouble() * Math.PI * 2;
            double rim = 1;
            int top = Integer.MIN_VALUE;
            for (int d = 1; d < place.radius; d++) {
                int y = surface(place.x + (int) Math.round(Math.cos(angle) * d), place.z + (int) Math.round(Math.sin(angle) * d));
                if (y > top) {
                    top = y;
                    rim = d;
                }
            }
            path = StreamPath.find(heights, place.x, place.z, angle, rim, foot, random);
        } else {
            int[] end = path.get(path.size() - 1);
            double way = Math.hypot(end[0] - place.x, end[2] - place.z);
            if (way < foot) { // it runs on over the land in front of the mountain
                Set<Long> had = new HashSet<>();
                path.forEach(c -> had.add(column(c)));
                for (int[] c : StreamPath.find(heights, place.x, place.z, Math.atan2(end[2] - place.z, end[0] - place.x), way, foot, random)) {
                    if (had.add(column(c))) {
                        path.add(c);
                    }
                }
            }
        }
        if (path.size() > 3) {
            streams.add(new Stream(this, path, tick, ticks));
        }
    }

    // ---------------------------------------------------------------- players

    /** Alive and really playing. */
    boolean canTake(Player p) {
        return p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && p.getCanPickupItems();
    }

    boolean allowed(Player p, Drop d) {
        return owner.ask(volcano, p, d.entry, d.item);
    }

    /** Put as many pieces as fit into the inventory. @return how many */
    static int put(Player p, ItemStack one, int amount) {
        int left = amount;
        while (left > 0) {
            ItemStack part = one.clone();
            int size = Math.min(left, Math.max(1, one.getMaxStackSize()));
            part.setAmount(size);
            int rest = 0;
            for (ItemStack no : p.getInventory().addItem(part).values()) {
                rest += no.getAmount();
            }
            left -= size - rest;
            if (rest > 0) {
                break;
            }
        }
        return amount - left;
    }

    /** @param amount pieces, or money @param first nobody has taken a part of it before */
    void taken(Player p, Drop d, double amount, boolean first) {
        LootTable.Entry e = d.entry;
        Compat.sound(p.getLocation(), "entity.item.pickup", 0.6f, 1f + random.nextFloat() * 0.5f);
        if (e.item == null) {
            LootTable.Prize z = LootTable.prize(e, amount);
            plugin.loot().owe(p.getUniqueId(), p.getName(), Collections.singletonList(z), plugin.messages().plain("loot.source"));
            money(p.getUniqueId(), p.getName(), z);
        }
        Compat.actionBar(p, text(e.item != null ? "loot.got" : "loot.got-one", "item", d.name, "amount", String.valueOf((int) amount)));
        if (first) {
            volcano.score.loot(p.getUniqueId(), p.getName(), 1);
            plugin.stats().add(p.getUniqueId(), p.getName(), Stats.Stat.LOOT, 1);
            if (e.rare) {
                dust("totem_of_undying", p.getLocation().add(0, 1, 0), 25, 0.4, 0.3);
                announce("loot.rare", "player", p.getName(), "item", d.name);
            }
        }
    }

    /** Never in creative; armour helps, fire resistance keeps fire off. @return whether it hurt */
    boolean hurt(Player p, double damage, int burnTicks, boolean fire, String cause) {
        if (p.isDead() || p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE || p.isInvulnerable()) {
            return false;
        }
        PotionEffectType resist = Compat.effect("fire_resistance");
        boolean safe = resist != null && p.hasPotionEffect(resist);
        if (fire && safe) {
            return false;
        }
        double armour = Math.max(0, Math.min(20, Compat.attribute(p, "ARMOR")));
        owner.blame(p, cause);
        p.damage(damage * (1 - armour * 0.03));
        if (burnTicks > 0 && !safe && !p.isDead()) {
            p.setFireTicks(Math.max(p.getFireTicks(), burnTicks));
        }
        return true;
    }

    void heartWon(UUID player, String name) {
        List<LootTable.Prize> prizes = plugin.loot().roll(spec.heartLoot, spec.heartRolls, random);
        plugin.loot().owe(player, name, prizes, plugin.messages().plain("heart.source"));
        volcano.score.heart(player, name);
        plugin.stats().add(player, name, Stats.Stat.HEARTS, 1);
        prizes.forEach(z -> money(player, name, z));
        announce(prizes.isEmpty() ? "heart.won-nothing" : "heart.won", "player", name, "prizes", plugin.loot().describe(prizes));
        owner.tellHeart(volcano, player, name);
    }

    private void money(UUID player, String name, LootTable.Prize z) {
        if (z.entry.money != null) {
            plugin.stats().add(player, name, Stats.Stat.MONEY, z.amount);
        }
    }

    void lose(Player p, Location where) {
        Heart h = heart;
        if (h != null && !ended) {
            h.lose(p.getUniqueId(), where);
        }
    }

    /** Whether the player carries the heart now. Any thread. */
    boolean carries(UUID player) {
        Heart h = heart;
        return h != null && h.state() == Heart.State.CARRIED && player.equals(h.owner());
    }

    // ---------------------------------------------------------------- the end

    void end(boolean aborted) {
        if (ended) {
            return;
        }
        ended = true;
        cancel.run();
        boolean entities = plugin.isEnabled() || !plugin.sched().isFolia();
        tasks.clear();
        Heart h = heart;
        if (h != null) {
            h.end(aborted, entities);
        }
        drops.forEach(d -> d.end(entities));
        drops.clear();
        bombs.forEach(b -> b.end(entities));
        bombs.clear();
        clouds.clear();
        if (entities) {
            List<Player> near = near();
            streams.forEach(s -> s.end(near));
        }
        streams.clear();
        lying = 0;
        finished = true;
        if (!aborted) {
            rewardBest();
        }
    }

    /** Prizes for those who have picked up the most. */
    private void rewardBest() {
        ConfigurationSection places = plugin.getConfig().getConfigurationSection("best.places");
        if (places == null || !plugin.getConfig().getBoolean("best.enabled")) {
            return;
        }
        List<Score.Row> top = volcano.score.top();
        for (String key : places.getKeys(false)) {
            int n = key.matches("\\d{1,3}") ? Integer.parseInt(key) : 0;
            if (n < 1 || n > top.size() || top.get(n - 1).loot < Math.max(1, plugin.getConfig().getInt("best.min-loot"))) {
                continue;
            }
            Score.Row row = top.get(n - 1);
            List<LootTable.Prize> prizes = plugin.loot().roll(places.getString(key + ".loot", ""), Math.max(1, places.getInt(key + ".rolls", 1)), random);
            if (prizes.isEmpty()) {
                continue;
            }
            plugin.loot().owe(row.player, row.name, prizes, plugin.messages().plain("best.source"));
            prizes.forEach(z -> money(row.player, row.name, z));
            announce("best.won", "player", row.name, "place", key, "loot", String.valueOf(row.loot), "prizes", plugin.loot().describe(prizes));
        }
    }

    // ---------------------------------------------------------------- small things

    Displays displays() {
        return owner.displays();
    }

    String text(String key, String... values) {
        return plugin.messages().get(key, values);
    }

    void tell(Player p, String key, String... values) {
        plugin.messages().send(p, key, values);
    }

    /** To everybody in the world of the volcano. */
    void announce(String key, String... values) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().equals(place.world)) {
                plugin.messages().send(p, key, values);
            }
        }
    }

    void dust(String particle, Location at, int count, double spread, double speed) {
        Particle p = particles.get(particle);
        if (p == null) {
            p = Compat.particle(particle);
            p = p == null ? Compat.particle("flame") : p;
            particles.put(particle, p);
        }
        Compat.spawn(place.world, p, at, count, spread, speed, volcano.kind.color);
    }

    void dye(Location at, int[] rgb) {
        Particle p = particles.computeIfAbsent("dust", Compat::particle);
        place.world.spawnParticle(p, at, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.3f), true);
    }
}
