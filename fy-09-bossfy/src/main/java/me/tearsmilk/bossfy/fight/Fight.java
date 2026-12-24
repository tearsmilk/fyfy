package me.tearsmilk.bossfy.fight;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.api.BossFightEndEvent;
import me.tearsmilk.bossfy.api.BossPhaseEvent;
import me.tearsmilk.bossfy.api.BossSpawnEvent;
import me.tearsmilk.bossfy.arena.Arena;
import me.tearsmilk.bossfy.boss.AbilitySlot;
import me.tearsmilk.bossfy.boss.BossBody;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.boss.PhaseType;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Weighted;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * One fight in one arena, from the countdown to the empty arena. It has its own clock: a task on the
 * thread that owns the middle of the arena. All chunks of the arena are held loaded, so on Folia that
 * thread owns the whole arena, and everything here except the methods marked "any thread" runs on it.
 */
public final class Fight {

    public enum State { COUNTDOWN, SPAWNING, ACTIVE, COLLECTING, ENDED }

    private static final class Planned implements Comparable<Planned> {
        long at;
        long order;
        AbilityContext ctx;
        Runnable task;

        @Override
        public int compareTo(Planned o) {
            return at != o.at ? Long.compare(at, o.at) : Long.compare(order, o.order);
        }
    }

    /** What an ability has done in this fight. */
    private static final class Use {
        long readyAt;
        int errors;
    }

    public final String id = UUID.randomUUID().toString();
    public final Arena arena;
    public final BossType type;
    public final FightRequest request;
    /** Health and damage. Any thread. */
    public final DamageLedger ledger;

    private final BossFyPlugin plugin;
    private final Random random = new Random();
    private final BossBody body;
    private final Location center;
    private Runnable clock;

    private volatile State state = State.COUNTDOWN;
    private volatile int secondsLeft;
    private volatile int phase = -1;
    private volatile FightResult result;
    private volatile String stopReason;

    private int countdown;
    private long tick;
    private int waited;
    private int errors;
    private int limit;
    private int empty;
    private int collect;
    private long phaseSince;
    private long busyUntil;
    private long order;

    private final PriorityQueue<Planned> plans = new PriorityQueue<>();
    private final List<AbilityContext> casts = new ArrayList<>();
    private final Map<AbilitySlot, Use> uses = new HashMap<>();
    private final List<Hit.Filter> filters = new ArrayList<>();
    private final List<LivingEntity> guards = new ArrayList<>();
    private final Map<UUID, Double> guardDamage = new ConcurrentHashMap<>();
    private final Map<UUID, Breakable> breakables = new HashMap<>();
    private final List<Entity> parts = new ArrayList<>();

    private List<Player> present = Collections.emptyList();
    /** Ids of {@link #present}. Any thread. */
    private final Set<UUID> presentIds = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> unreachable = new ConcurrentHashMap<>();
    private final Map<UUID, Long> told = new HashMap<>();
    private Reach reach;
    private BossBar bar;
    private double ownDamage = -1;
    private boolean ownAccepted;
    private UUID lastHit;

    private final List<int[]> chunks = new ArrayList<>();
    private int asked;
    private int held;
    private volatile boolean chunksFailed;
    private boolean loading;

    Fight(BossFyPlugin plugin, Arena arena, BossType type, FightRequest request) {
        this.plugin = plugin;
        this.arena = arena;
        this.type = type;
        this.request = request;
        this.center = arena.center();
        this.ledger = new DamageLedger(type.health * healthFactor());
        this.body = new BossBody(plugin, this);
        int seconds = request.countdown >= 0 ? request.countdown : conf().getInt("fight.countdown-seconds");
        this.countdown = Math.max(1, seconds) * 20;
        this.secondsLeft = Math.max(1, seconds);
        for (int x = arena.box.minX >> 4; x <= arena.box.maxX >> 4; x++) {
            for (int z = arena.box.minZ >> 4; z <= arena.box.maxZ >> 4; z++) {
                chunks.add(new int[] {x, z});
            }
        }
    }

    private FileConfiguration conf() {
        return plugin.getConfig();
    }

    private double healthFactor() {
        return Math.max(0.01, conf().getDouble("fight.health-multiplier"));
    }

    /** Any thread. */
    void begin() {
        plugin.fights().observe("announced", o -> o.announced(this));
        clock = plugin.sched().regionTimer(center, this::run);
    }

    // ================================================================ any thread

    public State state() {
        return state;
    }

    /** The boss can be fought now. */
    public boolean active() {
        return state == State.ACTIVE;
    }

    /** Seconds to the end of the current state. */
    public int secondsLeft() {
        return secondsLeft;
    }

    /** Index of the phase, 0 is the first; 0 also before the boss appears. */
    public int phaseIndex() {
        return Math.max(0, phase);
    }

    public PhaseType phase() {
        return type.phases.get(phaseIndex());
    }

    public boolean isPresent(UUID player) {
        return presentIds.contains(player);
    }

    /** How many players are in the arena. */
    public int players() {
        return presentIds.size();
    }

    /** Null until the fight has ended with a boss in the world. */
    public FightResult result() {
        return result;
    }

    /** Ends the fight on its own thread, without a winner. */
    public void stop(String reason) {
        stopReason = reason;
    }

    /** Pairs for messages: {boss} {arena} {phase} {health} {max} {percent} {time} {players} {summoner}. */
    public String[] values() {
        PhaseType p = phase();
        return new String[] {"boss", type.name, "arena", arena.id, "phase", p.name, "phase-number", String.valueOf(phaseIndex() + 1),
                "phases", String.valueOf(type.phases.size()), "health", plugin.messages().number(ledger.health()),
                "max", plugin.messages().number(ledger.max()), "percent", String.valueOf((int) Math.ceil(ledger.fraction() * 100)),
                "time", plugin.messages().time(secondsLeft), "players", String.valueOf(players()),
                "summoner", request.summonerName == null ? "" : request.summonerName};
    }

    // ================================================================ the clock

    private void run() {
        if (state == State.ENDED) {
            return;
        }
        try {
            String stop = stopReason;
            if (stop != null) {
                if (state == State.COUNTDOWN || state == State.SPAWNING) {
                    abort(stop);
                } else if (state == State.ACTIVE) {
                    end(ledger.dead() ? FightResult.Outcome.KILLED : FightResult.Outcome.STOPPED);
                } else {
                    finish();
                }
                return;
            }
            switch (state) {
                case COUNTDOWN: countdown(); break;
                case SPAWNING: spawning(); break;
                case ACTIVE: fighting(); break;
                default: collecting();
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.trouble("Fight with " + type.id + " in " + arena.id, e);
            if (++errors > 20) {
                plugin.getLogger().severe("The fight in " + arena.id + " is stopped after too many errors.");
                stopReason = "error";
                if (errors > 25) { // even the stop does not work
                    finish();
                }
            }
        }
    }

    private void countdown() {
        if (countdown % 20 == 0) {
            int seconds = countdown / 20;
            secondsLeft = seconds;
            boolean first = seconds == (request.countdown >= 0 ? Math.max(1, request.countdown) : Math.max(1, conf().getInt("fight.countdown-seconds")));
            if (first) {
                plugin.fights().announce(this, request.summoner == null ? "announce.coming" : "announce.summoned");
            } else if (seconds > 0 && conf().getIntegerList("fight.announce-at").contains(seconds)) { // at 0 the fight may wait for its chunks
                plugin.fights().announce(this, "announce.countdown");
            }
            if (seconds <= 15 && !loading) {
                loading = true;
                nextChunk();
            }
        }
        if (countdown > 0) {
            countdown--;
            return;
        }
        if (chunksFailed) {
            abort("chunks");
        } else if (held == chunks.size() && owned() && plugin.tempBlocks().ready()) {
            appear();
        } else if (++waited > 20 * 60) {
            abort("chunks");
        }
    }

    /** One chunk after another, each kept loaded until {@link #finish}. */
    private void nextChunk() {
        if (state == State.ENDED || asked >= chunks.size()) {
            return;
        }
        int[] c = chunks.get(asked++);
        World w = center.getWorld();
        plugin.chunks().load(w, c[0], c[1], true, ok -> chunkLoaded(w, c, ok));
    }

    private synchronized void chunkLoaded(World w, int[] c, boolean ok) {
        if (!ok) {
            chunksFailed = true;
        } else if (state == State.ENDED) {
            plugin.chunks().release(w, c[0], c[1]);
        } else {
            held++;
            nextChunk();
        }
    }

    /** On Folia the held chunks grow together into one region within a few ticks. */
    private boolean owned() {
        for (int[] c : chunks) {
            if (!plugin.sched().owns(new Location(center.getWorld(), (c[0] << 4) + 8, center.getY(), (c[1] << 4) + 8))) {
                return false;
            }
        }
        return true;
    }

    private void appear() {
        World w = center.getWorld();
        if (w.getDifficulty() == Difficulty.PEACEFUL) {
            abort("peaceful");
            return;
        }
        Location at = arena.bossSpot();
        if (at == null || !arena.ready()) {
            abort("no-arena");
            return;
        }
        reach = new Reach(arena, at);
        if (!body.spawn(at)) {
            abort("spawn");
            return;
        }
        waited = 0;
        state = State.SPAWNING;
    }

    private void spawning() {
        if (!body.valid()) { // another plugin has refused it, or the server needs a moment
            if (++waited > 40) {
                abort("spawn");
            }
            return;
        }
        limit = type.timeLimit > 0 ? type.timeLimit : conf().getInt("fight.time-limit-seconds") * 20;
        secondsLeft = limit / 20;
        bar = Bukkit.createBossBar("", BarColor.RED, type.bar);
        state = State.ACTIVE;
        request.spawned(this);
        plugin.fights().observe("spawned", o -> o.spawned(this));
        call(new BossSpawnEvent(this));
        plugin.fights().announce(this, "announce.appeared");
        effect(body.location(), type.sounds.getOrDefault("spawn", "entity.wither.spawn"));
        refresh();
        say(type.texts.get("spawn"));
        phase(0);
    }

    private void fighting() {
        tick++;
        if (tick % 5 == 0) {
            refresh();
            plugin.tempBlocks().expire(id, tick);
        }
        if (ledger.dead()) {
            end(FightResult.Outcome.KILLED);
            return;
        }
        if (!body.tick(tick)) {
            stopReason = "error";
            return;
        }
        int now = phaseFor(ledger.fraction());
        if (now > phase) {
            phase(now);
        }
        runPlans();
        if (state == State.ACTIVE && !ledger.dead()) {
            choose();
        }
        if (tick % 10 == 0) {
            showBar();
        }
        if (tick % 20 == 0) {
            second();
        }
    }

    private int phaseFor(double fraction) {
        int n = 0;
        for (int i = 1; i < type.phases.size(); i++) {
            if (fraction <= type.phases.get(i).at) {
                n = i;
            }
        }
        return n;
    }

    /** Phases only go forward: a healed boss stays in the one it has reached. */
    private void phase(int index) {
        closeCasts();
        phase = index;
        phaseSince = tick;
        PhaseType p = type.phases.get(index);
        body.stopPush();
        body.speed(p.speed);
        busyUntil = tick + Math.max(p.immune, index == 0 ? 40 : 20);
        if (p.immune > 0) {
            body.hold(p.immune);
        }
        if (index > 0) {
            effect(body.middle(), p.sound.isEmpty() ? "entity.evoker.prepare_summon" : p.sound);
            plugin.fights().observe("phase", o -> o.phase(this, index));
            call(new BossPhaseEvent(this, index));
        } else if (!p.sound.isEmpty()) {
            effect(body.middle(), p.sound);
        }
        say(p.say);
        for (AbilitySlot s : p.abilities) {
            uses.computeIfAbsent(s, k -> new Use()).readyAt = tick + s.firstDelay;
        }
        for (AbilitySlot s : p.abilities) {
            if (s.onEnter) {
                cast(s, pick(s));
            }
        }
        showBar();
    }

    /** The pause at the beginning of a phase: no damage to the boss, no plain hits. */
    public boolean resting() {
        return tick < phaseSince + phase().immune;
    }

    private void second() {
        limit -= 20;
        secondsLeft = Math.max(0, limit / 20);
        empty = targets().isEmpty() ? empty + 1 : 0;
        int emptyLimit = conf().getInt("fight.leave-when-empty-seconds");
        if (limit <= 0 || emptyLimit > 0 && empty >= emptyLimit) {
            end(FightResult.Outcome.LEFT);
            return;
        }
        Location home = arena.bossSpot();
        guards.removeIf(g -> !g.isValid());
        for (LivingEntity g : guards) {
            if (!arena.contains(g)) {
                Compat.teleport(g, home);
            } else if (g instanceof Mob && !(((Mob) g).getTarget() instanceof Player && canTarget((Player) ((Mob) g).getTarget()))) {
                ((Mob) g).setTarget(nearest(g.getLocation()));
            }
        }
        parts.removeIf(e -> !e.isValid());
        breakables.values().removeIf(b -> !b.alive());
        targets().forEach(this::checkPlace);
        if (conf().getBoolean("fight.show-share")) {
            for (Player p : present) {
                DamageLedger.Share s = ledger.share(p.getUniqueId());
                String line = s == null ? plugin.messages().raw("fight.share-none", "") : plugin.messages().raw("fight.share", "");
                if (!line.isEmpty()) {
                    Compat.actionBar(p, Messages.format(p, line, "percent", s == null ? "0" : plugin.messages().percent(s.part),
                            "damage", s == null ? "0" : plugin.messages().number(s.damage), "place", s == null ? "-" : String.valueOf(s.place)));
                }
            }
        }
    }

    private void collecting() {
        collect--;
        if (collect % 5 == 0) {
            refresh();
        }
        secondsLeft = collect / 20;
        if (collect <= 0) {
            finish();
        }
    }

    // ================================================================ abilities

    private void choose() {
        if (tick < busyUntil || body.pushed()) {
            return;
        }
        int players = targets().size();
        if (players == 0) {
            return;
        }
        Location at = body.location();
        Weighted<AbilitySlot> ready = new Weighted<>();
        Map<AbilitySlot, Player> chosen = new HashMap<>();
        for (AbilitySlot s : phase().abilities) {
            Use u = uses.get(s);
            if (s.onEnter || tick < u.readyAt || u.errors >= 3 || players < s.minPlayers) {
                continue;
            }
            Player p = pick(s);
            double d = p == null ? -1 : p.getLocation().distance(at);
            if (d >= s.minRange && d <= s.maxRange) {
                ready.add(s, s.weight);
                chosen.put(s, p);
            }
        }
        AbilitySlot s = ready.pick(random);
        if (s != null) {
            cast(s, chosen.get(s));
        }
    }

    private void cast(AbilitySlot s, Player target) {
        AbilityContext ctx = new AbilityContext(plugin, this, s, target);
        casts.add(ctx);
        uses.get(s).readyAt = tick + s.cooldown;
        busyUntil = Math.max(busyUntil, tick + phase().pause);
        say(s.say);
        guarded(ctx, () -> s.ability.cast(ctx), false);
    }

    private void guarded(AbilityContext ctx, Runnable task, boolean planned) {
        try {
            task.run();
            ctx.settle(planned);
        } catch (RuntimeException | LinkageError e) {
            abilityError(ctx.slot(), e);
            ctx.close();
        }
    }

    /** For {@link AbilityContext}. */
    public void abilityError(AbilitySlot s, Throwable e) {
        Use u = uses.computeIfAbsent(s, k -> new Use());
        if (++u.errors <= 3) {
            plugin.trouble(s.where + (u.errors == 3 ? " (switched off for this fight)" : ""), e);
        }
    }

    /** For {@link AbilityContext}. */
    public void plan(AbilityContext ctx, int ticks, Runnable task) {
        Planned p = new Planned();
        p.at = tick + ticks;
        p.order = order++;
        p.ctx = ctx;
        p.task = task;
        plans.add(p);
    }

    private void runPlans() {
        while (!plans.isEmpty() && plans.peek().at <= tick) {
            Planned p = plans.poll();
            if (p.ctx.open()) {
                guarded(p.ctx, p.task, true);
            }
        }
    }

    /** For {@link AbilityContext}. */
    public void closed(AbilityContext ctx) {
        casts.remove(ctx);
    }

    private void closeCasts() {
        new ArrayList<>(casts).forEach(AbilityContext::close);
        plans.clear();
    }

    public void busy(int ticks) {
        busyUntil = Math.max(busyUntil, tick + ticks + phase().pause);
    }

    public void addFilter(Hit.Filter f) {
        filters.add(f);
    }

    public void removeFilter(Hit.Filter f) {
        filters.remove(f);
    }

    private Player pick(AbilitySlot s) {
        List<Player> all = targets();
        if (all.isEmpty()) {
            return null;
        }
        Location at = body.location();
        switch (s.target) {
            case RANDOM:
                return all.get(random.nextInt(all.size()));
            case FARTHEST:
                all.sort((a, b) -> Double.compare(b.getLocation().distanceSquared(at), a.getLocation().distanceSquared(at)));
                return all.get(0);
            case WEAKEST:
                all.sort((a, b) -> Double.compare(a.getHealth(), b.getHealth()));
                return all.get(0);
            case TOP:
                return top(all);
            default:
                return nearest(at);
        }
    }

    private Player top(List<Player> all) {
        for (DamageLedger.Share s : ledger.ranking()) {
            for (Player p : all) {
                if (p.getUniqueId().equals(s.id)) {
                    return p;
                }
            }
        }
        return nearest(body.location());
    }

    private Player nearest(Location at) {
        Player best = null;
        double d = Double.MAX_VALUE;
        for (Player p : targets()) {
            double x = p.getLocation().distanceSquared(at);
            if (x < d) {
                d = x;
                best = p;
            }
        }
        return best;
    }

    /** Whom the boss chases next: usually the nearest, sometimes the one who hurts it most. */
    public Player aggro() {
        List<Player> all = targets();
        return all.isEmpty() ? null : random.nextInt(100) < 35 ? top(all) : nearest(body.location());
    }

    // ================================================================ players

    private void refresh() {
        List<Player> now = new ArrayList<>();
        for (Entity e : center.getWorld().getNearbyEntities(arena.bounds(), x -> x instanceof Player)) {
            if (plugin.sched().owns(e) && arena.contains(e)) {
                now.add((Player) e);
            }
        }
        present = now;
        Set<UUID> ids = new HashSet<>();
        now.forEach(p -> ids.add(p.getUniqueId()));
        presentIds.retainAll(ids);
        presentIds.addAll(ids);
        unreachable.keySet().retainAll(ids);
    }

    /** May be touched and hit right now. */
    public boolean canTarget(Player p) {
        return p.isOnline() && plugin.sched().owns(p) && !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && arena.contains(p) && !(p.hasMetadata("vanished") && p.getMetadata("vanished").get(0).asBoolean());
    }

    /** A fresh list the caller may change. */
    public List<Player> targets() {
        List<Player> out = new ArrayList<>(present);
        out.removeIf(p -> !canTarget(p));
        return out;
    }

    /** Damage of the boss to a player, exact whatever the difficulty is; armour and shields of the player work. */
    public boolean hurt(Player p, double amount, double push, Location from) {
        if (state != State.ACTIVE || amount <= 0 || !body.valid() || !canTarget(p)) {
            return false;
        }
        ownDamage = amount * phase().damage * Math.max(0, conf().getDouble("fight.damage-multiplier"));
        ownAccepted = false;
        try {
            p.setNoDamageTicks(0);
            p.damage(ownDamage, body.entity());
        } finally {
            ownDamage = -1;
        }
        if (ownAccepted && push > 0 && from != null && canTarget(p)) {
            Vector v = p.getLocation().toVector().subtract(from.toVector()).setY(0);
            v = v.lengthSquared() < 0.01 ? new Vector(random.nextDouble() - 0.5, 0, random.nextDouble() - 0.5) : v;
            v.normalize().multiply(Math.min(3.5, push)).setY(Math.min(1.2, 0.2 + push * 0.25));
            p.setVelocity(v);
        }
        return ownAccepted;
    }

    /** For the listener: the damage being dealt right now by {@link #hurt}, or below zero. */
    double ownDamage() {
        return ownDamage;
    }

    void ownAccepted() {
        ownAccepted = true;
    }

    /** Null when the damage of this guard is not ours to change. */
    Double guardDamage(Entity guard) {
        return guardDamage.get(guard.getUniqueId());
    }

    Breakable breakable(Entity e) {
        return breakables.get(e.getUniqueId());
    }

    private void checkPlace(Player p) {
        boolean flies = p.isGliding() || p.isFlying();
        boolean bad = flies || type.movement == BossType.Movement.WALK && !reach.near(p.getLocation());
        if (!bad) {
            unreachable.remove(p.getUniqueId());
            return;
        }
        int seconds = unreachable.merge(p.getUniqueId(), 1, Integer::sum);
        int pull = conf().getInt("anti-cheese.pull-seconds");
        if (seconds == 2) {
            plugin.messages().send(p, "fight.unreachable", "time", plugin.messages().time(Math.max(1, pull - seconds)));
        }
        if (pull > 0 && seconds >= Math.max(2, pull)) {
            unreachable.remove(p.getUniqueId());
            Location to = place(body.location(), 1.5, 5);
            if (to != null) {
                if (p.isGliding()) {
                    p.setGliding(false);
                }
                p.setFallDistance(0);
                p.setVelocity(new Vector());
                Compat.teleport(p, to);
                plugin.messages().send(p, "fight.pulled");
            }
        }
    }

    /** Tell a player something at most once in two seconds. */
    private void tell(Player p, String key) {
        Long last = told.get(p.getUniqueId());
        if (last == null || tick - last >= 40 || tick < last) {
            told.put(p.getUniqueId(), tick);
            plugin.messages().send(p, key);
        }
    }

    // ================================================================ damage to the boss

    /**
     * A hit of a player. @param damage what the entity would lose, after its armour
     *
     * @return the damage that was counted; 0 when the hit has to be cancelled
     */
    double takeHit(Player p, Entity source, double damage) {
        if (state != State.ACTIVE || ledger.dead()) {
            return 0;
        }
        if (!arena.contains(p)) {
            tell(p, "fight.outside");
            return 0;
        }
        if (!canTarget(p)) {
            if (p.getGameMode() == GameMode.CREATIVE) {
                tell(p, "fight.creative");
            }
            return 0;
        }
        if (unreachable.containsKey(p.getUniqueId())) {
            tell(p, "fight.no-damage-from-there");
            return 0;
        }
        if (resting()) {
            return 0;
        }
        Hit hit = new Hit(p, source, damage);
        for (Hit.Filter f : new ArrayList<>(filters)) {
            f.apply(hit);
        }
        double max = conf().getDouble("fight.max-hit-percent") / 100 * ledger.max();
        double amount = max > 0 ? Math.min(max, hit.damage) : hit.damage;
        if (!(amount > 0)) {
            return 0;
        }
        if (!ledger.has(p.getUniqueId())) {
            int fighters = ledger.ranking().size() + 1;
            ledger.grow((type.healthFor(fighters) - type.healthFor(fighters - 1)) * healthFactor());
        }
        double real = ledger.hit(p.getUniqueId(), p.getName(), amount);
        if (ledger.dead() && real > 0) {
            lastHit = p.getUniqueId();
        }
        if (type.sounds.containsKey("hurt") && real > 0) {
            Compat.sound(body.location(), type.sounds.get("hurt"), 1, 1);
        }
        return real;
    }

    public double heal(double amount) {
        return state == State.ACTIVE ? ledger.heal(amount) : 0;
    }

    // ================================================================ things of abilities

    public BossBody body() {
        return body;
    }

    public Random random() {
        return random;
    }

    public long tick() {
        return tick;
    }

    public void tempBlocks(Map<Location, BlockData> blocks, int ticks) {
        Map<Location, BlockData> inside = new HashMap<>(blocks);
        inside.keySet().removeIf(l -> !arena.contains(l));
        if (state == State.ACTIVE && !inside.isEmpty()) {
            plugin.tempBlocks().place(this, inside, tick + Math.max(1, ticks));
        }
    }

    public void restoreBlocks(Collection<Location> blocks) {
        plugin.tempBlocks().restore(id, blocks);
    }

    public LivingEntity guard(Location at, EntityType entity, String name, double health, double damage) {
        guards.removeIf(g -> !g.isValid());
        if (state != State.ACTIVE || guards.size() >= conf().getInt("fight.max-guards")) {
            return null;
        }
        Entity e = plugin.entities().spawn(arena.clamp(at, 0.5), entity, id, Entities.Role.GUARD);
        if (!(e instanceof LivingEntity)) {
            e.remove();
            return null;
        }
        LivingEntity g = (LivingEntity) e;
        Compat.attribute(g, "MAX_HEALTH", Math.min(1024, Math.max(1, health)));
        g.setHealth(Compat.attribute(g, "MAX_HEALTH"));
        if (name != null && !name.isEmpty()) {
            g.setCustomName(Messages.name(name));
            g.setCustomNameVisible(true);
        }
        if (g instanceof Mob) {
            ((Mob) g).setTarget(nearest(g.getLocation()));
        }
        guardDamage.put(g.getUniqueId(), damage);
        guards.add(g);
        return g;
    }

    public List<LivingEntity> guards() {
        guards.removeIf(g -> !g.isValid());
        return new ArrayList<>(guards);
    }

    public Breakable breakable(Location at, EntityType entity, String name, double health, Consumer<Player> onBroken) {
        if (state != State.ACTIVE) {
            return null;
        }
        Entity e = plugin.entities().spawn(arena.clamp(at, 0.3), entity, id, Entities.Role.OBJECT);
        if (name != null && !name.isEmpty()) {
            e.setCustomName(Messages.name(name));
            e.setCustomNameVisible(true);
        }
        if (e instanceof Mob) {
            ((Mob) e).setAware(false);
        }
        Breakable b = new Breakable(e, health, onBroken);
        breakables.put(e.getUniqueId(), b);
        parts.add(e);
        return b;
    }

    public Entity prop(Location at, EntityType entity) {
        Entity e = plugin.entities().spawn(at, entity, id, Entities.Role.PART);
        e.setInvulnerable(true);
        parts.add(e);
        return e;
    }

    public Location floor(Location at) {
        int x = at.getBlockX();
        int z = at.getBlockZ();
        int y = Math.min(arena.box.maxY, at.getBlockY());
        World w = center.getWorld();
        for (int up = 0; up < 3 && !w.getBlockAt(x, y, z).isPassable(); up++) {
            y++;
        }
        for (int down = 0; down < 13 && y > arena.box.minY - 1; down++, y--) {
            Block b = w.getBlockAt(x, y, z);
            if (!b.isPassable()) {
                return new Location(w, at.getX(), b.getBoundingBox().getMaxY(), at.getZ(), at.getYaw(), at.getPitch());
            }
        }
        return null;
    }

    public Location place(Location around, double min, double max) {
        Location best = null;
        double off = Double.MAX_VALUE;
        for (int i = 0; i < 200; i++) { // the place may be a small part of a wide arena
            int[] c = reach.pick(random);
            if (c == null) {
                return null;
            }
            Location l = new Location(center.getWorld(), c[0] + 0.5, c[1], c[2] + 0.5);
            double d = l.distance(around);
            double miss = d < min ? min - d : d > max ? d - max : 0;
            if (miss < off) {
                off = miss;
                best = l;
            }
            if (off == 0) {
                break;
            }
        }
        if (best != null) {
            best.setDirection(around.toVector().subtract(best.toVector()).setY(0).add(new Vector(0, 0, 1e-4)));
        }
        return best;
    }

    /** Text for everybody in the arena; null and "" say nothing. */
    public void say(String text) {
        if (text != null && !text.isEmpty()) {
            String line = Messages.shared(text, values());
            present.forEach(p -> p.sendMessage(line));
        }
    }

    public void effect(Location at, String sound) {
        Compat.sound(at, sound, 2, 1);
        Compat.spawn(at.getWorld(), Compat.particle("large_smoke"), at.clone().add(0, 1, 0), 25, 0.6, 0.05, type.color);
    }

    private void showBar() {
        if (!conf().getBoolean("fight.bossbar")) {
            return;
        }
        PhaseType p = phase();
        bar.setTitle(Messages.shared(plugin.messages().raw(p.name.isEmpty() ? "boss.bar" : "boss.bar-phase", "{boss}"), values()));
        bar.setProgress(Math.max(0, Math.min(1, ledger.fraction())));
        bar.setColor(p.color);
        for (Player old : bar.getPlayers()) {
            if (!presentIds.contains(old.getUniqueId())) {
                bar.removePlayer(old);
            }
        }
        present.forEach(bar::addPlayer);
    }

    private void call(Event event) {
        try {
            Bukkit.getPluginManager().callEvent(event);
        } catch (RuntimeException e) {
            plugin.trouble("Event", e);
        }
    }

    // ================================================================ the end

    /** The boss was in the world: exactly one result is made. */
    private void end(FightResult.Outcome outcome) {
        if (state != State.ACTIVE) {
            return;
        }
        state = State.COLLECTING;
        result = new FightResult(id, outcome, type, arena.id, ledger.ranking(), outcome == FightResult.Outcome.KILLED ? lastHit : null,
                ledger.max(), tick / 20, request.summoner);
        quietly("clear", this::clear);
        boolean killed = outcome == FightResult.Outcome.KILLED;
        if (killed) {
            quietly("death", () -> {
                say(type.texts.get("death"));
                effect(body.middle(), type.sounds.getOrDefault("death", "entity.wither.death"));
                body.die();
            });
        } else {
            quietly("leave", () -> {
                say(type.texts.get("leave"));
                effect(body.middle(), type.sounds.getOrDefault("leave", "entity.enderman.teleport"));
                body.remove();
            });
        }
        plugin.fights().observe("ended", o -> o.ended(this, result));
        call(new BossFightEndEvent(this, result));
        String key = killed ? "announce.killed" : outcome == FightResult.Outcome.LEFT ? "announce.left" : "announce.stopped";
        plugin.fights().announce(this, key);
        collect = killed ? Math.max(1, conf().getInt("fight.collect-seconds")) * 20 : 1;
        secondsLeft = collect / 20;
        if (killed) {
            present.forEach(p -> plugin.messages().send(p, "fight.collect", "time", plugin.messages().time(secondsLeft)));
        }
    }

    /** Whatever goes wrong here, the rewards of the fight are not lost. */
    private void quietly(String what, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException | LinkageError e) {
            plugin.trouble("End of the fight in " + arena.id + ", " + what, e);
        }
    }

    /** The world goes away now: everything has to be back in it before it is saved. On the thread of the arena. */
    void worldGone() {
        if (state == State.COUNTDOWN || state == State.SPAWNING) {
            abort("no-arena");
        } else {
            end(ledger.dead() ? FightResult.Outcome.KILLED : FightResult.Outcome.STOPPED);
            finish();
        }
    }

    /** Everything abilities have left behind. */
    private void clear() {
        closeCasts();
        filters.clear();
        breakables.clear();
        guards.forEach(Entity::remove);
        guards.clear();
        parts.forEach(Entity::remove);
        parts.clear();
        plugin.tempBlocks().restoreAll(id);
        if (bar != null) {
            bar.removeAll();
        }
    }

    /** No boss has appeared. */
    private void abort(String reason) {
        body.remove();
        state = State.ENDED;
        plugin.getLogger().warning("The boss " + type.id + " did not appear in " + arena.id + ": " + plugin.messages().raw("fail." + reason, reason));
        plugin.fights().announce(this, "announce.cancelled");
        release();
        request.failed(reason);
        plugin.fights().finished(this);
    }

    private void finish() {
        if (state == State.ENDED) {
            return;
        }
        state = State.ENDED;
        body.remove();
        if (conf().getBoolean("fight.teleport-out")) {
            refresh();
            for (Player p : present) {
                if (!p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.hasPermission("bossfy.admin")) {
                    plugin.fights().leave(p, arena);
                }
            }
        }
        presentIds.clear();
        release();
        plugin.fights().finished(this);
    }

    private synchronized void release() {
        if (clock != null) {
            clock.run();
        }
        for (int i = 0; i < held; i++) {
            plugin.chunks().release(center.getWorld(), chunks.get(i)[0], chunks.get(i)[1]);
        }
        held = 0;
    }

    /**
     * The server or the plugin goes down. On Folia no thread owns the arena any more, so there only the
     * bookkeeping is done: the entities are not saved, blocks come back at the next start.
     */
    void shutdown() {
        State was = state;
        if (was == State.ENDED) {
            return;
        }
        if (was == State.COUNTDOWN || was == State.SPAWNING) {
            state = State.ENDED;
            request.failed("stopped");
        } else if (was == State.ACTIVE) {
            state = State.ENDED;
            result = new FightResult(id, ledger.dead() ? FightResult.Outcome.KILLED : FightResult.Outcome.STOPPED, type, arena.id, ledger.ranking(),
                    ledger.dead() ? lastHit : null, ledger.max(), tick / 20, request.summoner);
            plugin.fights().observe("ended", o -> o.ended(this, result));
        }
        if (!plugin.sched().isFolia()) {
            clear();
            body.remove();
        } else if (bar != null) {
            bar.removeAll();
        }
    }
}
