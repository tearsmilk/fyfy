package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.action.Step;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.ItemSpec;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Ranges;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Spawns falling things near players, watches them until they are taken or disappear, and never leaves
 * any behind: entities are marked, not saved with the chunk, limited in number and removed with the rain.
 */
public final class DropEngine {

    private final RainFyPlugin plugin;
    private final NamespacedKey mark;
    private final Map<UUID, Drop> byEntity = new ConcurrentHashMap<>();
    private final AtomicInteger total = new AtomicInteger();

    public DropEngine(RainFyPlugin plugin) {
        this.plugin = plugin;
        this.mark = new NamespacedKey(plugin, "drop");
    }

    /** @return the drop this entity is, or null */
    public Drop of(Entity entity) {
        return entity == null ? null : byEntity.get(entity.getUniqueId());
    }

    /** Whether the entity was ever made by a rain, even if nobody watches it any more. */
    public boolean ours(Entity entity) {
        return entity != null && entity.getPersistentDataContainer().has(mark, PersistentDataType.STRING);
    }

    /** Whether the stack belongs to a falling thing that must not be owned. */
    public boolean ours(ItemStack stack) {
        return stack != null && stack.hasItemMeta() && stack.getItemMeta().getPersistentDataContainer().has(mark, PersistentDataType.STRING);
    }

    public int count() {
        return total.get();
    }

    // ------------------------------------------------------------------ spawning

    /** One pulse of a player under open sky. Player's thread. */
    void rainOn(Player p, PlayerTracker.State s, ActiveRain r) {
        if (r.rain.dropWeight <= 0 || r.rain.rate <= 0 || plugin.service().lagging()) {
            return;
        }
        s.dropBudget = Math.min(5, s.dropBudget + r.rain.rate * PlayerTracker.PULSE / 20D);
        while (s.dropBudget >= 1) {
            s.dropBudget--;
            spawn(p, r, r.rain.rollDrop());
        }
    }

    /**
     * Drop one thing near a player. Player's thread.
     *
     * @return the drop, or null when a limit is reached or there is no open sky at the chosen spot
     */
    public Drop spawn(Player p, ActiveRain r, DropType type) {
        double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
        boolean aimed = type != null && ThreadLocalRandom.current().nextDouble() * 100 < type.options.num("aim", 0);
        double distance = aimed ? 0 : Math.sqrt(ThreadLocalRandom.current().nextDouble()) * r.rain.radius;
        Location at = p.getLocation().add(Math.cos(angle) * distance, r.rain.height, Math.sin(angle) * distance);
        at.setPitch(90f);
        return type == null ? null : spawnAt(p, r, type, at);
    }

    /** The same at an exact place in the air. The current thread must own both the player and the place. */
    public Drop spawnAt(Player p, ActiveRain r, DropType type, Location at) {
        World w = at.getWorld();
        UUID owner = p.getUniqueId();
        boolean random = type.weight > 0; // what an action calls on purpose and the usual drops do not crowd each other out
        if (r.ended() || r.drops.size() >= r.rain.maxDrops || random && r.dropCount(owner) >= r.rain.maxPerPlayer
                || total.get() >= plugin.getConfig().getInt("limits.max-drops", 400)
                || !plugin.sched().owns(at) || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return null;
        }
        Location level = at.clone();
        level.setY(p.getLocation().getY());
        int ground = w.getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.MOTION_BLOCKING);
        if (!r.contains(level) || ground >= at.getBlockY() || at.getY() - ground > r.rain.height + 40
                || w.getBlockAt(at.getBlockX(), ground, at.getBlockZ()).getType().isAir()) {
            return null; // outside the zone, no sky, too deep below or void
        }
        double value = Ranges.roll(type.value, 1);
        Entity e = type.kind == DropType.Kind.PARTICLE ? null : entity(type, at, value, r, p);
        // Not isValid(): in 1.16 an entity made while others tick (a rock lands) becomes valid a moment later.
        if (type.kind != DropType.Kind.PARTICLE && (e == null || e.isDead())) {
            return null; // forbidden by another plugin
        }
        Drop d = new Drop(this, r, type, owner, e, at, value);
        d.ground = ground + 1;
        r.drops.add(d);
        total.incrementAndGet();
        if (random) {
            r.dropsOf.computeIfAbsent(owner, k -> new AtomicInteger()).incrementAndGet();
        }
        if (e != null) {
            byEntity.put(e.getUniqueId(), d);
        }
        if (r.ended()) { // stopped on another thread in between
            d.remove();
            return null;
        }
        RainContext ctx = new RainContext(r, Trigger.ON_DROP_SPAWN).drop(d).at(at);
        if (!plugin.dispatcher().event(ctx)) {
            d.remove();
            return null;
        }
        finish(d, ctx, type.onSpawn);
        next(d);
        return d;
    }

    private Entity entity(DropType type, Location at, double value, ActiveRain r, Player p) {
        World w = at.getWorld();
        Entity e;
        switch (type.kind) {
            case ITEM: {
                ItemStack stack = type.item.create(text -> text.replace("{value}", Ranges.show(value)));
                if (!type.keep) {
                    ItemMeta meta = stack.getItemMeta();
                    meta.getPersistentDataContainer().set(mark, PersistentDataType.STRING, UUID.randomUUID().toString()); // never stacks
                    stack.setItemMeta(meta);
                }
                Item item = w.dropItem(at, stack);
                // 32767 means "nobody can pick it up" and also stops merging. Such drops are taken by our own check.
                item.setPickupDelay(type.keep ? 5 : 32767);
                item.setInvulnerable(true);
                e = item;
                break;
            }
            case BLOCK: {
                FallingBlock block = w.spawnFallingBlock(at, type.block.createBlockData());
                block.setDropItem(false);
                block.setHurtEntities(false);
                e = block;
                break;
            }
            default:
                e = w.spawnEntity(at, type.entity);
        }
        e.getPersistentDataContainer().set(mark, PersistentDataType.STRING, r.id());
        e.setPersistent(false);
        e.setGlowing(type.glow);
        if (e instanceof LivingEntity) {
            mob((LivingEntity) e, type, p);
        } else {
            e.setVelocity(new Vector(0, -type.speed, 0));
        }
        if (e instanceof AbstractArrow) {
            ((AbstractArrow) e).setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
        if (e instanceof Fireball) {
            ((Fireball) e).setDirection(new Vector(0, -type.speed, 0));
            ((Fireball) e).setIsIncendiary(false);
            ((Fireball) e).setYield(0f);
        }
        if (!type.name.isEmpty()) {
            e.setCustomName(Messages.format(null, type.name, "value", Ranges.show(value)));
            e.setCustomNameVisible(true);
        }
        return e;
    }

    private void mob(LivingEntity e, DropType type, Player target) {
        Conf o = type.options;
        Entity mount = e.getVehicle();
        if (mount != null) { // jockeys: only the mob itself is ours
            e.leaveVehicle();
            if (mount.getTicksLived() <= 1) { // a small zombie may also have sat down on somebody's chicken
                mount.remove();
            }
        }
        for (Entity rider : e.getPassengers()) {
            rider.remove();
        }
        e.setCanPickupItems(false);
        Compat.noReinforcements(e);
        e.setSilent(o.bool("silent", false));
        if (o.has("baby") && e instanceof Ageable) {
            if (o.bool("baby", false)) {
                ((Ageable) e).setBaby();
            } else {
                ((Ageable) e).setAdult();
            }
        }
        if (o.has("health")) {
            health(e, Math.max(1, o.num("health", 20)));
        }
        EntityEquipment gear = e.getEquipment();
        if (gear != null) {
            Conf c = o.sub("equipment");
            if (c.has("hand")) {
                gear.setItemInMainHand(ItemSpec.of(c.raw("hand"), "AIR").create(null));
            }
            if (c.has("offhand")) {
                gear.setItemInOffHand(ItemSpec.of(c.raw("offhand"), "AIR").create(null));
            }
            if (c.has("head")) {
                gear.setHelmet(ItemSpec.of(c.raw("head"), "AIR").create(null));
            }
            if (c.has("chest")) {
                gear.setChestplate(ItemSpec.of(c.raw("chest"), "AIR").create(null));
            }
            if (c.has("legs")) {
                gear.setLeggings(ItemSpec.of(c.raw("legs"), "AIR").create(null));
            }
            if (c.has("feet")) {
                gear.setBoots(ItemSpec.of(c.raw("feet"), "AIR").create(null));
            }
        }
        if (e instanceof Mob && o.bool("target", true) && target.getGameMode() != GameMode.CREATIVE) {
            ((Mob) e).setTarget(target);
        }
    }

    @SuppressWarnings("deprecation")
    private static void health(LivingEntity e, double health) {
        e.setMaxHealth(health);
        e.setHealth(health);
    }

    // ------------------------------------------------------------------ watching

    private void next(Drop d) {
        if (d.gone.get()) {
            return;
        }
        int period = d.landed ? 5 : 2;
        if (d.entity == null) {
            plugin.sched().regionLater(d.at, () -> particle(d), period);
        } else {
            plugin.sched().entityLater(d.entity, () -> watch(d, period), () -> lost(d), period);
        }
    }

    private void watch(Drop d, int period) {
        if (d.gone.get()) {
            return;
        }
        if (!d.entity.isValid()) {
            lost(d);
            return;
        }
        d.age += period;
        d.at = d.entity.getLocation();
        if (d.type.lifetime > 0 && d.age >= d.type.lifetime || !d.rain.contains(d.at) && d.type.kind == DropType.Kind.MOB && d.age > 60) {
            d.remove();
            return;
        }
        if (!d.landed && d.type.kind != DropType.Kind.BLOCK && d.type.kind != DropType.Kind.PROJECTILE
                && (d.entity.isOnGround() || d.at.getBlock().isLiquid())) {
            land(d);
        }
        if (d.type.kind == DropType.Kind.ITEM && !d.type.keep) {
            for (Entity e : d.entity.getNearbyEntities(1, 0.8, 1)) {
                if (e instanceof Player && take(d, (Player) e)) {
                    return;
                }
            }
        } else if (d.type.kind == DropType.Kind.BLOCK) {
            for (Entity e : d.entity.getNearbyEntities(0.3, 0.5, 0.3)) {
                if (e instanceof Player && strike(d, (Player) e)) {
                    d.remove();
                    return;
                }
            }
        }
        next(d);
    }

    /** The entity is gone without us. A block that fell on a torch or a slab just breaks, that is still a landing. */
    private void lost(Drop d) {
        if (!d.gone.get() && d.type.kind == DropType.Kind.BLOCK && !d.landed) {
            Location at = d.at;
            plugin.sched().run(at, () -> {
                if (at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                    land(d);
                }
                forget(d);
            });
            return;
        }
        forget(d);
    }

    /** Particles have no entity: move the point down and draw it. Thread of that place. */
    private void particle(Drop d) {
        if (d.gone.get()) {
            return;
        }
        d.at = d.at.clone().subtract(0, Math.max(0.2, d.type.speed * 4), 0);
        d.age += 2;
        World w = d.at.getWorld();
        if (d.at.getY() <= d.ground) {
            d.at.setY(d.ground + 0.1);
        }
        Compat.spawn(null, d.type.particle, d.at, 2, 0.05, 0, d.type.color);
        for (Entity e : w.getNearbyEntities(d.at, 0.7, 1.2, 0.7)) {
            if (e instanceof Player && strike(d, (Player) e)) {
                d.remove();
                return;
            }
        }
        if (d.at.getY() <= d.ground + 0.2 || d.age > 200) {
            land(d);
            d.remove();
            return;
        }
        next(d);
    }

    /** Thread of the drop. */
    void land(Drop d) {
        if (d.landed || d.rain.ended()) {
            return;
        }
        d.landed = true;
        RainContext ctx = new RainContext(d.rain, Trigger.ON_DROP_LAND).drop(d).at(d.at);
        if (plugin.dispatcher().event(ctx)) {
            finish(d, ctx, d.type.onLand);
        }
    }

    /** Whether the player is in the rain and below its pickup-limit. */
    boolean mayTake(Drop d, Player p) {
        AtomicInteger taken = d.rain.pickups.get(p.getUniqueId());
        return !d.rain.ended() && !p.isDead() && plugin.tracker().rainOf(p) == d.rain
                && (d.rain.rain.pickupLimit <= 0 || taken == null || taken.get() < d.rain.rain.pickupLimit);
    }

    /** A player takes the drop. @return false when it stays where it is */
    boolean take(Drop d, Player p) {
        if (!mayTake(d, p)) {
            return false;
        }
        RainContext ctx = new RainContext(d.rain, Trigger.ON_DROP_PICKUP).player(p).drop(d).at(d.entity.getLocation());
        if (!plugin.dispatcher().event(ctx) || !forget(d)) {
            return false;
        }
        d.rain.pickups.computeIfAbsent(p.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
        if (!d.type.keep) {
            d.entity.remove();
        }
        d.rain.addScore(p.getUniqueId(), d.type.score);
        finish(d, ctx.value(d.value), d.type.onPickup);
        return true;
    }

    /** The drop falls on a player. @return whether it counts: not for people outside the rain or under an umbrella */
    boolean strike(Drop d, Player p) {
        if (!canStrike(d, p)) {
            return false;
        }
        RainContext ctx = new RainContext(d.rain, Trigger.ON_DROP_HIT_PLAYER).player(p).drop(d).at(d.at);
        if (!plugin.dispatcher().event(ctx)) {
            return false;
        }
        double damage = Ranges.roll(d.type.damage, 0);
        if (damage > 0) {
            p.damage(damage);
        }
        finish(d, ctx.value(d.value), d.type.onHit);
        return true;
    }

    boolean canStrike(Drop d, Player p) {
        PlayerTracker.State s = plugin.tracker().state(p);
        return !d.landed && !d.rain.ended() && !p.isDead() && s != null && s.rain() == d.rain && s.cover() != PlayerTracker.Cover.ITEM
                && p.getGameMode() != GameMode.CREATIVE;
    }

    /** Actions of the drop type itself, then those of the rain. */
    void finish(Drop d, RainContext ctx, List<Step> own) {
        plugin.actions().run(own, ctx);
        plugin.dispatcher().actions(d.rain, ctx, d.rain.rain.blocks(ctx.trigger()));
    }

    // ------------------------------------------------------------------ the end

    /** Stop counting it. @return false when somebody else already did */
    boolean forget(Drop d) {
        if (!d.gone.compareAndSet(false, true)) {
            return false;
        }
        total.decrementAndGet();
        d.rain.drops.remove(d);
        AtomicInteger of = d.type.weight > 0 ? d.rain.dropsOf.get(d.owner) : null;
        if (of != null) {
            of.decrementAndGet();
        }
        if (d.entity != null) {
            byEntity.remove(d.entity.getUniqueId());
        }
        return true;
    }

    void discard(Entity entity) {
        plugin.sched().run(entity, entity::remove);
    }
}
