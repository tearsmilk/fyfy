package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.economy.Economy;
import me.tearsmilk.totemsfy.hook.Hooks;
import me.tearsmilk.totemsfy.util.Colors;
import me.tearsmilk.totemsfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Everything a totem can do. totems.yml lists any number of these per totem, so
 * new totems are made in the config without touching the code. All of them run on
 * the thread that owns the player.
 */
public final class Abilities {

    /** What an ability knows about the rescue it belongs to. */
    public static final class Context {
        final Player player;
        final Totem totem;
        final LivingEntity attacker; // may be null
        Params p;

        Context(Player player, Totem totem, LivingEntity attacker) {
            this.player = player;
            this.totem = totem;
            this.attacker = attacker;
        }
    }

    public interface Action {
        void run(Context c);
    }

    private final TotemsFyPlugin plugin;
    private final Map<String, Action> actions = new TreeMap<>();

    public Abilities(TotemsFyPlugin plugin) {
        this.plugin = plugin;
        // --- for the owner ---
        actions.put("heal", c -> {
            double max = Compat.maxHealth(c.player);
            String amount = c.p.str("amount", "max");
            c.player.setHealth(amount.equalsIgnoreCase("max") ? max
                    : Math.max(1D, Math.min(max, c.player.getHealth() + c.p.num("amount", 0))));
        });
        actions.put("feed", c -> {
            c.player.setFoodLevel(Math.min(20, c.player.getFoodLevel() + c.p.integer("amount", 20)));
            c.player.setSaturation(Math.min(20f, c.player.getSaturation() + (float) c.p.num("saturation", 10)));
        });
        actions.put("extinguish", c -> c.player.setFireTicks(0));
        actions.put("potion", c -> potion(c.player, c.p));
        actions.put("invulnerable", c -> plugin.statuses().invulnerable(c.player, c.p.ticks("seconds", 5)));
        actions.put("thorns", c -> plugin.statuses().thorns(c.player, c.p.ticks("seconds", 10), c.p.num("percent", 50)));
        actions.put("vanish", c -> plugin.statuses().vanish(c.player, c.p.ticks("seconds", 6)));
        actions.put("launch", c -> c.player.setVelocity(c.player.getVelocity().setY(Math.min(4D, c.p.num("power", 1.6)))));
        actions.put("repair", this::repair);
        actions.put("xp", c -> c.player.giveExp(Math.max(0, c.p.integer("amount", 100))));
        actions.put("money", c -> {
            Economy economy = plugin.economy().resolve(c.p.str("currency", null));
            if (economy != null) {
                economy.deposit(c.player, Math.max(0D, c.p.num("amount", 0)));
            }
        });
        // --- against enemies ---
        actions.put("knockback", c -> each(c, 6, 0.01, e -> push(c.player, e, c.p.num("power", 1.6), c.p.num("lift", 0.5))));
        actions.put("pull", c -> each(c, 10, 0.01, e -> push(c.player, e, -c.p.num("power", 1.2), c.p.num("lift", 0.25))));
        actions.put("explosion", this::explosion);
        actions.put("damage", c -> each(c, 5, 4, e -> { }));
        actions.put("lightning", c -> each(c, 8, 6, e -> {
            e.getWorld().strikeLightningEffect(e.getLocation());
            e.setFireTicks(Math.max(e.getFireTicks(), c.p.ticks("fire-seconds", 2)));
        }));
        actions.put("ignite", c -> each(c, 6, 1, e -> e.setFireTicks(Math.max(e.getFireTicks(), c.p.ticks("seconds", 6)))));
        actions.put("enemy_potion", c -> each(c, 7, 0.01, e -> potion(e, c.p)));
        actions.put("drain", this::drain);
        actions.put("arrows", this::arrows);
        actions.put("summon", this::summon);
        actions.put("swap", this::swap);
        // --- movement ---
        actions.put("random_teleport", this::randomTeleport);
        actions.put("home", c -> go(c, home(c.player)));
        actions.put("rewind", c -> go(c, plugin.tracker().before(c.player, c.p.num("seconds", 8))));
        // --- glue ---
        actions.put("command", c -> {
            String command = Hooks.placeholders(c.player, c.p.str("command", "").replace("{player}", c.player.getName()));
            if (!command.isEmpty()) {
                plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
            }
        });
        actions.put("message", c -> c.player.sendMessage(
                Colors.parse(Hooks.glyphs(Hooks.placeholders(c.player, c.p.str("text", ""))))));
        actions.put("sound", c -> Compat.sound(c.player.getLocation(), c.p.str("sound", ""),
                (float) c.p.num("volume", 1), (float) c.p.num("pitch", 1)));
        actions.put("particles", c -> Compat.spawn(c.player.getWorld(), Compat.particle(c.p.str("particle", "flame")),
                c.player.getLocation().add(0, 1, 0), Math.min(500, c.p.integer("count", 40)), c.p.num("spread", 1),
                c.p.num("speed", 0.1), Colors.rgb(c.p.str("color", c.totem.color))));
        actions.put("ring", this::ring);
    }

    public Action find(String type) {
        return actions.get(type);
    }

    public Set<String> names() {
        return actions.keySet();
    }

    private interface Hit {
        void on(LivingEntity enemy);
    }

    /** Damage every enemy in range, then apply the effect to those that may be hit. */
    private void each(Context c, double defRadius, double defDamage, Hit hit) {
        int limit = c.p.integer("max-targets", 30);
        double damage = c.p.num("damage", defDamage);
        for (LivingEntity e : plugin.combat().enemies(c.player, c.player.getLocation(), c.p.radius(defRadius))) {
            if (limit-- <= 0) {
                return;
            }
            if (plugin.combat().hurt(c.player, e, damage)) {
                hit.on(e);
            }
        }
    }

    private static void potion(LivingEntity target, Params p) {
        PotionEffectType type = Compat.effect(p.str("effect", "speed"));
        if (type != null) {
            target.addPotionEffect(new PotionEffect(type, p.ticks("seconds", 10), Math.max(0, p.integer("level", 1) - 1)));
        }
    }

    private static void push(Player from, LivingEntity e, double power, double lift) {
        Vector v = e.getLocation().toVector().subtract(from.getLocation().toVector()).setY(0);
        if (v.lengthSquared() < 0.01) {
            v = new Vector(ThreadLocalRandom.current().nextDouble(-1, 1), 0, ThreadLocalRandom.current().nextDouble(-1, 1));
            if (v.lengthSquared() < 0.01) {
                v = new Vector(1, 0, 0);
            }
        }
        double limit = Math.max(-4D, Math.min(4D, power));
        e.setVelocity(v.normalize().multiply(limit).setY(Math.min(2D, lift)));
    }

    private void explosion(Context c) {
        Location at = c.player.getLocation();
        double radius = c.p.radius(5);
        double damage = c.p.num("damage", 12);
        Compat.spawn(at.getWorld(), Compat.particle("explosion_emitter"), at.clone().add(0, 1, 0), 2, 1, 0, Colors.rgb(c.totem.color));
        Compat.sound(at, "entity.generic.explode", 1.5f, 1f);
        for (LivingEntity e : plugin.combat().enemies(c.player, at, radius)) {
            double near = 1D - e.getLocation().distance(at) / (radius + 1D);
            if (plugin.combat().hurt(c.player, e, damage * near)) {
                push(c.player, e, c.p.num("power", 1.2) * near + 0.3, 0.45);
            }
        }
    }

    private void drain(Context c) {
        double stolen = 0;
        double damage = c.p.num("damage", 4);
        for (LivingEntity e : plugin.combat().enemies(c.player, c.player.getLocation(), c.p.radius(6))) {
            double before = e.getHealth();
            if (plugin.combat().hurt(c.player, e, damage)) {
                stolen += Math.max(0D, before - Math.max(0D, e.getHealth()));
                Compat.spawn(e.getWorld(), Compat.particle("dust"), e.getLocation().add(0, 1, 0), 12, 0.3, 0, new int[] {190, 10, 30});
            }
        }
        c.player.setHealth(Math.min(Compat.maxHealth(c.player), c.player.getHealth() + stolen * c.p.num("heal-percent", 100) / 100D));
    }

    private void arrows(Context c) {
        int count = Math.max(1, Math.min(48, c.p.integer("count", 16)));
        for (int i = 0; i < count; i++) {
            double angle = Math.PI * 2 * i / count;
            Vector v = new Vector(Math.cos(angle), c.p.num("lift", 0.12), Math.sin(angle)).multiply(c.p.num("speed", 1.8));
            Arrow arrow = c.player.launchProjectile(Arrow.class, v);
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrow.setDamage(c.p.num("damage", 3));
            arrow.setFireTicks(c.p.str("fire", "false").equals("true") ? 200 : 0);
            plugin.sched().entityLater(arrow, arrow::remove, 200);
        }
    }

    private void summon(Context c) {
        EntityType type;
        try {
            type = EntityType.valueOf(c.p.str("entity", "WOLF").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Totem " + c.totem.id + ": unknown entity " + c.p.str("entity", ""));
            return;
        }
        if (!type.isSpawnable() || !type.isAlive()) {
            return;
        }
        int count = Math.max(1, Math.min(10, c.p.integer("count", 1)));
        for (int i = 0; i < count; i++) {
            plugin.summons().summon(c.player, type, c.player.getLocation(), c.attacker, c.p.ticks("seconds", 20));
        }
    }

    private void swap(Context c) {
        List<LivingEntity> near = plugin.combat().enemies(c.player, c.player.getLocation(), c.p.radius(20));
        LivingEntity target = c.attacker != null && near.contains(c.attacker) ? c.attacker : near.isEmpty() ? null : near.get(0);
        if (target != null && plugin.combat().hurt(c.player, target, c.p.num("damage", 0.01)) && !target.isDead()) {
            Location mine = c.player.getLocation();
            Location his = target.getLocation();
            c.player.setFallDistance(0f);
            target.setFallDistance(0f);
            Compat.teleport(c.player, his);
            Compat.teleport(target, mine);
        }
    }

    private void repair(Context c) {
        double percent = Math.max(0D, Math.min(100D, c.p.num("percent", 50))) / 100D;
        ItemStack[] armor = c.player.getInventory().getArmorContents();
        for (ItemStack item : armor) {
            ItemMeta meta = item == null ? null : item.getItemMeta();
            if (meta instanceof Damageable && ((Damageable) meta).hasDamage()) {
                Damageable d = (Damageable) meta;
                d.setDamage((int) Math.max(0, d.getDamage() - item.getType().getMaxDurability() * percent));
                item.setItemMeta(meta);
            }
        }
        c.player.getInventory().setArmorContents(armor);
    }

    private void randomTeleport(Context c) {
        double radius = c.p.radius(16);
        Location from = c.player.getLocation();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 40; i++) {
            Location to = from.clone().add(random.nextDouble(-radius, radius), 0, random.nextDouble(-radius, radius));
            if (from.distanceSquared(to) < radius * radius / 6 || !plugin.sched().owns(to)
                    || !to.getWorld().isChunkLoaded(to.getBlockX() >> 4, to.getBlockZ() >> 4)
                    || !to.getWorld().getWorldBorder().isInside(to)) {
                continue;
            }
            for (int dy = 6; dy >= -8; dy--) { // the nearest floor, so nobody ends up on the Nether roof
                Block feet = to.clone().add(0, dy, 0).getBlock();
                if (safe(feet)) {
                    Location spot = feet.getLocation().add(0.5, 0, 0.5);
                    spot.setYaw(from.getYaw());
                    spot.setPitch(from.getPitch());
                    go(c, spot);
                    return;
                }
            }
        }
    }

    private static boolean safe(Block feet) {
        Block below = feet.getRelative(0, -1, 0);
        String floor = below.getType().name();
        return below.getType().isSolid() && !floor.contains("MAGMA") && !floor.contains("CACTUS") && !floor.contains("CAMPFIRE")
                && feet.isPassable() && !feet.isLiquid() && !feet.getType().name().contains("FIRE")
                && feet.getRelative(0, 1, 0).isPassable() && !feet.getRelative(0, 1, 0).isLiquid();
    }

    private Location home(Player player) {
        Location bed;
        if (plugin.sched().isFolia()) {
            // The normal call checks the bed block, which another region may own.
            bed = Compat.savedBed(player);
        } else {
            bed = player.getBedSpawnLocation();
        }
        return bed != null ? bed : Bukkit.getWorlds().get(0).getSpawnLocation().add(0.5, 0, 0.5);
    }

    private static void go(Context c, Location to) {
        if (to != null) {
            Location from = c.player.getLocation();
            Compat.spawn(from.getWorld(), Compat.particle("portal"), from.add(0, 1, 0), 60, 0.4, 0.4, Colors.rgb(c.totem.color));
            c.player.setFallDistance(0f);
            Compat.teleport(c.player, to);
        }
    }

    /** An expanding circle of particles; purely visual. */
    private void ring(Context c) {
        Particle particle = Compat.particle(c.p.str("particle", "dust"));
        int[] rgb = Colors.rgb(c.p.str("color", c.totem.color));
        double radius = c.p.radius(5);
        int steps = 6;
        Location center = c.player.getLocation().add(0, c.p.num("height", 0.3), 0);
        for (int s = 1; s <= steps; s++) {
            double r = radius * s / steps;
            int dots = (int) Math.max(8, r * 7);
            plugin.sched().entityLater(c.player, () -> {
                if (!center.getWorld().equals(c.player.getWorld()) || !plugin.sched().owns(center)) {
                    return;
                }
                for (int i = 0; i < dots; i++) {
                    double a = Math.PI * 2 * i / dots;
                    Compat.spawn(center.getWorld(), particle, center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 1, 0, 0, rgb);
                }
            }, s * 2L);
        }
    }
}
