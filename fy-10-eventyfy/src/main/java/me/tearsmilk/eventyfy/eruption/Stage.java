package me.tearsmilk.eventyfy.eruption;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.api.VolcanoLootEvent;
import me.tearsmilk.eventyfy.event.Place;
import me.tearsmilk.eventyfy.event.Score;
import me.tearsmilk.eventyfy.event.Volcano;
import me.tearsmilk.eventyfy.loot.LootTable;
import me.tearsmilk.eventyfy.stats.Stats;
import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.UUID;

/**
 * What every event needs that gives loot away: a clock, the pieces of loot, picking them up, prizes for the best. Lives on
 * the thread that owns the place: one timer moves all of it, and all methods except {@link #finished} are called there.
 * Nothing here is written to the disk: after a crash nothing is left over, and what players have in their hands is what
 * the game has saved.
 */
public abstract class Stage {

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

    protected final EventyFyPlugin plugin;
    public final Volcano volcano;
    public final Place place;
    final Rules rules;
    protected final Random random = new Random();

    private Runnable cancel = () -> { };
    private int tick;
    private int order;
    private final PriorityQueue<Task> tasks = new PriorityQueue<>((a, b) -> a.at != b.at ? Integer.compare(a.at, b.at) : Integer.compare(a.order, b.order));
    protected final List<Drop> drops = new ArrayList<>();
    private final Map<String, Particle> particles = new HashMap<>();
    private volatile boolean finished;
    private volatile boolean ended;
    protected volatile int thrown;
    protected volatile int lying;

    /** @param hot whether the loot lies there a while before it can be taken */
    protected Stage(EventyFyPlugin plugin, Volcano v, boolean hot) {
        this.plugin = plugin;
        this.volcano = v;
        this.place = v.place();
        this.rules = new Rules(plugin.getConfig(), v.place(), hot);
    }

    /** The last line of a constructor. */
    protected final void begin() {
        cancel = plugin.sched().regionTimer(place.at(0), this::tick);
    }

    // ---------------------------------------------------------------- what an event does itself

    /** Every tick, after the loot. */
    protected abstract void step(int now, List<Player> near);

    /** Whether nothing more will come and nothing is left to fight for, apart from the loot that lies around. */
    protected abstract boolean over();

    /** An error in the clock. */
    protected abstract void broken(Throwable why);

    /** Remove everything of this event. @param entities false while Folia stops: no entity and no block may be touched */
    protected abstract void close(boolean aborted, boolean entities);

    /** The key an event uses instead of a common one. */
    protected String key(String common) {
        return common;
    }

    /** Behind a piece of loot in the air. */
    protected void trace(Drop d, Location at) { }

    /** A piece of loot has come down. */
    protected void landed(Drop d) { }

    /** Loot of a volcano burns until it has cooled. */
    protected boolean fiery() {
        return true;
    }

    /** Highest block of the column that carries a player, or null. */
    protected Integer ground(int x, int near, int z) {
        return Ground.y(place.world, x, near, z);
    }

    // ---------------------------------------------------------------- the clock

    public int now() {
        return tick;
    }

    protected void later(int ticks, Runnable run) {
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
            step(tick, near);
            if (tick % 40 == 0) {
                near.forEach(p -> displays().clean(p.getInventory()));
            }
            lying = drops.size();
            finished = tasks.isEmpty() && drops.isEmpty() && over();
        } catch (RuntimeException | LinkageError e) {
            broken(e);
        }
    }

    public boolean finished() {
        return finished;
    }

    protected boolean ended() {
        return ended;
    }

    /** Players around, all of them owned by this thread. */
    public List<Player> near() {
        List<Player> out = new ArrayList<>();
        for (Player p : place.world.getPlayers()) {
            if (place.flatDistance(p.getLocation()) < place.reach + 48 && plugin.sched().owns(p)) {
                out.add(p);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- loot

    /** Throw one prize. @return false when this server cannot make it */
    protected boolean add(LootTable.Prize z, Arc arc, Location to) {
        ItemStack item = z.entry.item == null ? null : z.entry.item(plugin.loot().saved()::get);
        if (z.entry.item != null && item == null || z.amount <= 0) {
            return false;
        }
        ItemStack look = item != null ? item : plugin.loot().tables().icon(z.entry);
        drops.add(new Drop(this, z, item, look, plugin.loot().name(z.entry, item, z.amount), arc, to, tick));
        return true;
    }

    /** Alive and really playing. */
    public boolean canTake(Player p) {
        return p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && p.getCanPickupItems();
    }

    boolean allowed(Player p, Drop d) {
        VolcanoLootEvent event = new VolcanoLootEvent(volcano, p, d.item == null ? null : d.item.clone(), d.entry.rare);
        Bukkit.getPluginManager().callEvent(event);
        return !event.isCancelled();
    }

    /** Put as many pieces as fit into the inventory. @return how many */
    public static int put(Player p, ItemStack one, int amount) {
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
            plugin.loot().owe(p.getUniqueId(), p.getName(), Collections.singletonList(z), plugin.messages().raw(volcano.kind.event, key("loot.source"), ""));
            money(p.getUniqueId(), p.getName(), z);
        }
        Compat.actionBar(p, text(e.item != null ? "loot.got" : "loot.got-one", "item", d.name, "amount", String.valueOf((int) amount)));
        if (first) {
            volcano.score.loot(p.getUniqueId(), p.getName(), 1);
            plugin.stats().add(p.getUniqueId(), p.getName(), Stats.Stat.LOOT, 1);
            if (e.rare) {
                dust("totem_of_undying", p.getLocation().add(0, 1, 0), 25, 0.4, 0.3);
                announce(key("loot.rare"), "player", p.getName(), "item", d.name);
            }
        }
    }

    protected void money(UUID player, String name, LootTable.Prize z) {
        if (z.entry.money != null) {
            plugin.stats().add(player, name, Stats.Stat.MONEY, z.amount);
        }
    }

    // ---------------------------------------------------------------- the end

    public void end(boolean aborted) {
        if (ended) {
            return;
        }
        ended = true;
        cancel.run();
        boolean entities = plugin.isEnabled() || !plugin.sched().isFolia();
        tasks.clear();
        close(aborted, entities);
        drops.forEach(d -> d.end(entities));
        drops.clear();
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
            plugin.loot().owe(row.player, row.name, prizes, plugin.messages().raw(volcano.kind.event, key("best.source"), ""));
            prizes.forEach(z -> money(row.player, row.name, z));
            announce(key("best.won"), "player", row.name, "place", key, "loot", String.valueOf(row.loot), "prizes", plugin.loot().describe(prizes));
        }
    }

    // ---------------------------------------------------------------- small things

    public Displays displays() {
        return plugin.eruptions().displays();
    }

    public String text(String key, String... values) {
        return Messages.format(null, plugin.messages().raw(volcano.kind.event, key, key), values);
    }

    public void tell(Player p, String key, String... values) {
        plugin.messages().send(p, volcano.kind.event, key, values);
    }

    /** To everybody in the world of the volcano. */
    public void announce(String key, String... values) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().equals(place.world)) {
                plugin.messages().send(p, volcano.kind.event, key, values);
            }
        }
    }

    public void dust(String particle, Location at, int count, double spread, double speed) {
        Particle p = particles.get(particle);
        if (p == null) {
            p = Compat.particle(particle);
            p = p == null ? Compat.particle("flame") : p;
            particles.put(particle, p);
        }
        Compat.spawn(place.world, p, at, count, spread, speed, volcano.kind.color);
    }

    public void dust(String particle, Location at, int count, double spread, double speed, int[] rgb) {
        Compat.spawn(place.world, particles.computeIfAbsent(particle, Compat::particle), at, count, spread, speed, rgb);
    }

    protected double lootFactor() {
        return rules.lootFactor;
    }

    public void dye(Location at, int[] rgb) {
        Particle p = particles.computeIfAbsent("dust", Compat::particle);
        place.world.spawnParticle(p, at, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.3f), true);
    }
}
