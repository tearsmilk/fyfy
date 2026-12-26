package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Compat;
import me.tearsmilk.bowfy.util.Params;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * A web that never touches the world. Everybody sees pictures of cobwebs. Those who may be
 * hurt get real cobwebs on their own client, which slows itself down in them. Whoever is
 * protected (region, team, creative mode) walks through.
 */
final class Web implements ShotManager.Live {

    private static final int STEP = 5;
    private static final int PICTURES = 7;

    private final BowFyPlugin plugin;
    private final Context base;
    private final World world;
    private final double radius;
    private final int ticks;
    private final int level;
    private final double damage;
    private final Map<Location, BlockData> places = new HashMap<>();
    private final List<Carrier> pictures = new ArrayList<>();
    private final Set<Player> caught = new HashSet<>();
    private final Set<UUID> asked = new HashSet<>();
    private int age;
    private boolean over;

    Web(Context base, Params p) {
        this.plugin = base.plugin;
        this.base = base;
        this.world = base.at.getWorld();
        this.radius = Math.min(4D, p.radius(2));
        this.ticks = p.ticks("seconds", 4);
        this.level = p.integer("level", 4, 1, 128) - 1;
        this.damage = p.num("damage", 0, 0, 10_000) * base.power;
        weave(p.num("density", 60, 0, 100));
    }

    private void weave(double density) {
        int r = (int) Math.ceil(radius);
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z <= radius * radius && ThreadLocalRandom.current().nextDouble(100) < density) {
                        add(base.at.clone().add(x, y, z));
                    }
                }
            }
        }
    }

    private void add(Location l) {
        if (places.size() < 80 && plugin.sched().owns(l)) {
            Block block = l.getBlock();
            if (block.isPassable() && !block.isLiquid()) {
                places.put(block.getLocation(), block.getBlockData());
            }
        }
    }

    void start() {
        if (!plugin.shots().add(this)) {
            return;
        }
        for (Location l : places.keySet()) {
            if (pictures.size() >= PICTURES) {
                break;
            }
            Carrier c = new Carrier(plugin, Mode.Look.BLOCK, "COBWEB", 1D);
            c.move(l.clone().add(0.5D, 0.5D, 0.5D), new Vector(0, 0, 1e-3));
            pictures.add(c);
        }
        tick();
    }

    private void tick() {
        if (over) {
            return;
        }
        if (age >= ticks || !base.alive() || !plugin.sched().ownsAround(base.at, radius + 1D)) {
            end();
            return;
        }
        try {
            for (LivingEntity e : base.enemies(radius + 0.5D)) {
                if (asked.add(e.getUniqueId()) && base.hurt(e, damage) && !e.isDead()) { // region plugins are asked once per target
                    hold(e);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Web of mode " + base.root.id + " stopped by an error", e);
            end();
            return;
        }
        age += STEP;
        plugin.sched().regionLater(base.at, this::tick, STEP);
    }

    private void hold(LivingEntity e) {
        PotionEffectType slow = Compat.effect("slowness");
        e.setVelocity(new Vector(0, 0, 0));
        e.addPotionEffect(new PotionEffect(slow, Math.max(STEP, ticks - age), level));
        if (e instanceof Player) {
            add(e.getLocation());
            add(e.getLocation().add(0, 1, 0));
            BlockData web = Material.COBWEB.createBlockData();
            for (Location l : places.keySet()) {
                ((Player) e).sendBlockChange(l, web);
            }
            caught.add((Player) e);
        }
    }

    private void end() {
        plugin.shots().remove(this);
        for (Map.Entry<Location, BlockData> e : places.entrySet()) {
            if (plugin.sched().owns(e.getKey())) {
                e.setValue(e.getKey().getBlock().getBlockData()); // it may have changed meanwhile
            }
        }
        for (Carrier c : pictures) {
            c.remove();
        }
        release();
    }

    @Override
    public Player owner() {
        return base.shooter;
    }

    @Override
    public void dispose() {
        for (Carrier c : pictures) {
            c.removeNow();
        }
        release();
    }

    private void release() {
        over = true;
        for (Player p : caught) {
            if (p.isOnline() && world.equals(p.getWorld())) {
                for (Map.Entry<Location, BlockData> e : places.entrySet()) {
                    p.sendBlockChange(e.getKey(), e.getValue());
                }
            }
        }
        caught.clear();
    }
}
