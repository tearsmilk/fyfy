package me.tearsmilk.bowfy.shot;

import me.tearsmilk.bowfy.BowFyPlugin;
import me.tearsmilk.bowfy.api.BowAction;
import me.tearsmilk.bowfy.api.FlightModifier;
import me.tearsmilk.bowfy.api.ShotContext;
import me.tearsmilk.bowfy.hook.Hooks;
import me.tearsmilk.bowfy.mode.ActionSpec;
import me.tearsmilk.bowfy.mode.Mode;
import me.tearsmilk.bowfy.util.Colors;
import me.tearsmilk.bowfy.util.Compat;
import me.tearsmilk.bowfy.util.Params;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.logging.Level;

/** The building blocks: every action and flight type that modes.yml can use. */
public final class Effects {

    private static final int MAX_DEPTH = 3;

    private final BowFyPlugin plugin;
    private final Map<String, BowAction> actions = new ConcurrentHashMap<>();
    private final Map<String, FlightModifier> flights = new ConcurrentHashMap<>();

    public Effects(BowFyPlugin plugin) {
        this.plugin = plugin;
        // --- against enemies; every hit asks the damage event first ---
        register("damage", (c, p) -> harm(c, p, 4, e -> { }));
        register("potion", (c, p) -> {
            PotionEffectType type = Compat.effect(p.str("effect", "slowness"));
            if (type != null) {
                PotionEffect effect = new PotionEffect(type, p.ticks("seconds", 5), p.integer("level", 1, 1, 128) - 1);
                harm(c, p, 0, e -> e.addPotionEffect(effect));
            }
        });
        register("ignite", (c, p) -> harm(c, p, 0, e -> e.setFireTicks(Math.max(e.getFireTicks(), p.ticks("seconds", 5)))));
        register("lightning", this::lightning);
        register("freeze", (c, p) -> {
            PotionEffectType slow = Compat.effect("slowness");
            harm(c, p, 0, e -> {
                int ticks = p.ticks("seconds", 3);
                e.addPotionEffect(new PotionEffect(slow, ticks, p.integer("level", 7, 1, 128) - 1));
                e.setVelocity(new Vector(0, 0, 0));
                Compat.frost(e, 135); // from 140 on the game would add damage of its own
            });
        });
        register("knockback", (c, p) -> harm(c, p, 0, e -> push(c, e, p.num("power", 1.2, -4, 4), p.num("lift", 0.35, -2, 2))));
        register("pull", (c, p) -> harm(c, p, 0, e -> { // to the shooter, or to the point with to: point
            Location to = p.str("to", "shooter").equalsIgnoreCase("point") ? c.location() : c.shooter().getLocation();
            Vector v = to.toVector().subtract(e.getLocation().toVector());
            double power = Math.min(p.num("power", 1.5, 0, 4), v.length() * 0.35);
            if (v.lengthSquared() > 0.01) {
                e.setVelocity(v.normalize().multiply(power).setY(Math.min(1.5, v.getY() * power + p.num("lift", 0.35, -2, 2))));
            }
        }));
        register("launch", (c, p) -> harm(c, p, 0, e -> e.setVelocity(e.getVelocity().setY(p.num("power", 0.9, -3, 3)))));
        register("explosion", this::explosion);
        register("web", this::web);
        // --- for the shooter and friends ---
        register("heal", (c, p) -> each(c, p, "allies", (e, direct) -> true, e -> heal(e, p.num("amount", 4)
                * (p.flag("scale", true) ? c.power() : 1D))));
        register("bless", (c, p) -> {
            PotionEffectType type = Compat.effect(p.str("effect", "regeneration"));
            if (type != null) {
                PotionEffect effect = new PotionEffect(type, p.ticks("seconds", 5), p.integer("level", 1, 1, 128) - 1);
                each(c, p, "allies", (e, direct) -> true, e -> e.addPotionEffect(effect));
            }
        });
        register("extinguish", (c, p) -> each(c, p, "allies", (e, direct) -> true, e -> e.setFireTicks(0)));
        register("drain", (c, p) -> heal(c.shooter(), c.dealt() * p.num("percent", 50, 0, 1000) / 100D));
        // --- movement ---
        register("teleport", this::teleport);
        register("swap", this::swap);
        register("grapple", this::grapple);
        // --- more projectiles and areas ---
        register("spawn", (c, p) -> spawn((Context) c, p));
        register("zone", (c, p) -> { });  // handled in run(), needs the nested list
        register("group", (c, p) -> { }); // handled in run(): several actions under one chance or delay
        // --- show and glue ---
        register("command", this::command);
        register("message", (c, p) -> text(c, p, (who, line) -> who.sendMessage(line)));
        register("actionbar", (c, p) -> text(c, p, (who, line) ->
                who.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(line))));
        register("sound", (c, p) -> Compat.sound(p.str("at", "point").equalsIgnoreCase("shooter") ? c.shooter().getLocation() : c.location(),
                p.str("sound", ""), (float) p.num("volume", 1, 0, 10), (float) p.num("pitch", 1, 0, 2)));
        register("particles", (c, p) -> Compat.spawn(c.location().getWorld(), Compat.particle(p.str("particle", "flame")), c.location(),
                p.integer("count", 20, 1, 300), p.num("spread", 0.4, 0, 8), p.num("speed", 0.05, 0, 5), colour(c, p)));
        register("ring", (c, p) -> {
            double r = p.radius(3);
            int dots = (int) Math.max(8, r * 8);
            for (int i = 0; i < dots; i++) {
                double a = Math.PI * 2 * i / dots;
                Location l = c.location().add(Math.cos(a) * r, 0.1, Math.sin(a) * r);
                Compat.spawn(l.getWorld(), Compat.particle(p.str("particle", "dust")), l, 1, 0, 0, colour(c, p));
            }
        });

        registerFlight("wave", (c, v, age, p) -> { // snakes left and right around its way
            Vector side = v.clone().crossProduct(new Vector(0, 1, 0));
            return side.lengthSquared() < 1e-6 ? v
                    : v.add(side.normalize().multiply(Math.cos(age * 0.9) * p.num("wave-size", 0.35, 0, 3)));
        });
        registerFlight("accelerate", (c, v, age, p) -> v.multiply(p.num("acceleration", 1.08, 0.5, 1.5)));
    }

    public void register(String type, BowAction action) {
        actions.put(type.toLowerCase(Locale.ROOT).replace('-', '_'), action);
    }

    public void registerFlight(String type, FlightModifier modifier) {
        flights.put(type.toLowerCase(Locale.ROOT), modifier);
    }

    public BowAction find(String type) {
        return actions.get(type);
    }

    public FlightModifier flight(String type) {
        return flights.get(type.toLowerCase(Locale.ROOT));
    }

    public Set<String> names() {
        return new TreeSet<>(actions.keySet());
    }

    // ------------------------------------------------------------------ running

    void run(List<ActionSpec> list, Context c) {
        for (ActionSpec a : list) {
            run(a, c);
        }
    }

    void run(ActionSpec a, Context c) {
        if (a.chance < 100D && ThreadLocalRandom.current().nextDouble(100D) >= a.chance || !c.alive()) {
            return;
        }
        if (a.delay > 0) {
            plugin.sched().regionLater(c.at, () -> {
                if (c.alive()) {
                    if (c.target != null && (!c.target.isValid() || !plugin.sched().owns(c.target))) {
                        c.target = null;
                    }
                    now(a, c);
                }
            }, a.delay);
        } else {
            now(a, c);
        }
    }

    private void now(ActionSpec a, Context c) {
        try {
            if (a.type.equals("group")) {
                run(a.nested, c);
            } else if (a.type.equals("zone")) {
                new Zone(c.copy(c.at, c.dir), a.params, a.nested).start();
            } else {
                BowAction action = find(a.type);
                if (action != null) {
                    action.run(c, a.params);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Action '" + a.type + "' of mode " + c.root.id + " failed", e);
        }
    }

    // ------------------------------------------------------------------ targets

    /**
     * target: hit (default when something was hit), shooter, around (default otherwise).
     * who: enemies, allies, all - only for around.
     */
    private void each(ShotContext c, Params p, String who, BiPredicate<LivingEntity, Boolean> gate, Consumer<LivingEntity> effect) {
        String target = p.str("target", c.target() != null ? "hit" : "around").toLowerCase(Locale.ROOT);
        if (target.equals("shooter")) {
            effect.accept(c.shooter());
        } else if (target.equals("hit")) {
            if (c.target() != null && c.target().isValid() && gate.test(c.target(), true)) {
                effect.accept(c.target());
            }
        } else {
            int limit = p.integer("max-targets", 30, 1, 200);
            boolean allies = p.str("who", who).equalsIgnoreCase("allies");
            for (LivingEntity e : allies ? c.allies(p.radius(4)) : c.enemies(p.radius(4))) {
                if (limit-- <= 0) {
                    return;
                }
                if (gate.test(e, false)) {
                    effect.accept(e);
                }
            }
        }
    }

    /** Apply something hostile. A target that was just hit directly has already passed the damage event. */
    private void harm(ShotContext c, Params p, double defDamage, Consumer<LivingEntity> effect) {
        double damage = p.num("damage", defDamage, 0, 10_000) * c.power();
        each(c, p, "enemies", (e, direct) -> direct && damage <= 0 || c.hurt(e, damage), e -> {
            if (!e.isDead()) {
                effect.accept(e);
            }
        });
    }

    private static int[] colour(ShotContext c, Params p) {
        return p.has("color") ? Colors.rgb(p.str("color", "")) : ((Context) c).root.rgb;
    }

    private static void heal(LivingEntity e, double amount) {
        if (e.isDead() || amount <= 0) {
            return;
        }
        // Healing is announced like damage is, so combat plugins can forbid or reduce it.
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(e, amount, EntityRegainHealthEvent.RegainReason.CUSTOM);
        Bukkit.getPluginManager().callEvent(event);
        if (!event.isCancelled() && !e.isDead() && event.getAmount() > 0) {
            e.setHealth(Math.min(Compat.maxHealth(e), e.getHealth() + event.getAmount()));
        }
    }

    private static void push(ShotContext c, LivingEntity e, double power, double lift) {
        Vector v = e.equals(c.target()) ? c.direction().setY(0) : Combat.middle(e).toVector().subtract(c.location().toVector()).setY(0);
        if (v.lengthSquared() < 0.001) {
            v = new Vector(1, 0, 0);
        }
        e.setVelocity(v.normalize().multiply(power).setY(lift));
    }

    // ------------------------------------------------------------------ bigger ones

    private void lightning(ShotContext c, Params p) {
        boolean flash = p.flag("flash", true);
        if (c.target() == null && !p.has("target") && flash) {
            c.location().getWorld().strikeLightningEffect(c.location());
        }
        harm(c, p, 5, e -> {
            if (flash) {
                e.getWorld().strikeLightningEffect(e.getLocation());
            }
            e.setFireTicks(Math.max(e.getFireTicks(), p.ticks("fire-seconds", 1)));
        });
    }

    private void explosion(ShotContext c, Params p) {
        Location at = c.location();
        double radius = p.radius(4);
        if (p.flag("break-blocks", false)) {
            plugin.combat().blast(c.shooter(), at, (float) Math.min(8, radius));
            return;
        }
        Compat.spawn(at.getWorld(), Compat.particle(radius > 3 ? "explosion_emitter" : "explosion"), at, 1, 0, 0, colour(c, p));
        Compat.sound(at, "entity.generic.explode", 1.5f, (float) p.num("pitch", 1.1, 0, 2));
        double damage = p.num("damage", 8, 0, 10_000) * c.power();
        boolean walls = p.flag("through-walls", false);
        for (LivingEntity e : c.enemies(radius)) {
            Vector to = Combat.middle(e).toVector().subtract(at.toVector());
            double distance = to.length();
            if (!walls && distance > 0.6 && at.getWorld().rayTraceBlocks(at, to.clone().normalize(), distance,
                    FluidCollisionMode.NEVER, true) != null) {
                continue; // behind a wall
            }
            double near = Math.max(0.15, 1D - Math.max(0D, distance - 0.8D) / (radius + 0.5D));
            if (c.hurt(e, damage * near) && !e.isDead()) {
                Vector v = to.setY(0);
                v = v.lengthSquared() < 0.01 ? new Vector(0, 0, 0) : v.normalize().multiply(p.num("power", 0.9, -4, 4) * near);
                e.setVelocity(v.setY(0.2 + 0.25 * near));
            }
        }
    }

    private void web(ShotContext c, Params p) {
        new Web(((Context) c).copy(c.location(), c.direction()), p).start();
    }

    /** The shooter goes to the hit, like with an ender pearl, but only where a body fits. */
    private void teleport(ShotContext c, Params p) {
        Location hit = c.location();
        Vector back = c.direction().multiply(-0.4);
        Location to = hit.clone();
        for (int i = 0; i < 6; i++, to.add(back)) {
            for (int dy : new int[] {0, -1, 1}) {
                Location feet = to.clone().add(0, dy, 0);
                if (dy == 0 && c.block() != null && feet.getY() - feet.getBlockY() > 0.9) {
                    feet.setY(feet.getBlockY() + 0.9);
                }
                if (fits(feet)) {
                    Player s = c.shooter();
                    feet.setYaw(s.getLocation().getYaw());
                    feet.setPitch(s.getLocation().getPitch());
                    Compat.spawn(feet.getWorld(), Compat.particle("portal"), s.getLocation().add(0, 1, 0), 40, 0.4, 0.4, colour(c, p));
                    // regions that forbid pearls forbid this too
                    Compat.teleport(s, feet, TeleportCause.ENDER_PEARL, () -> {
                        s.setFallDistance(0f);
                        plugin.shooter().softLanding(s, 60);
                        Compat.sound(feet, "entity.enderman.teleport", 1f, 1f);
                    });
                    return;
                }
            }
        }
    }

    private boolean fits(Location feet) {
        if (!plugin.sched().owns(feet) || !feet.getWorld().getWorldBorder().isInside(feet)) {
            return false;
        }
        // The body is 0.6 wide: look at its corners, not only at the middle.
        for (double x : new double[] {-0.3, 0.3}) {
            for (double z : new double[] {-0.3, 0.3}) {
                Block low = feet.clone().add(x, 0, z).getBlock();
                Block high = feet.clone().add(x, 1.75, z).getBlock();
                Block mid = feet.clone().add(x, 1, z).getBlock();
                if (!low.isPassable() || !mid.isPassable() || !high.isPassable() || low.getType().name().contains("LAVA")) {
                    return false;
                }
            }
        }
        return true;
    }

    private void swap(ShotContext c, Params p) {
        LivingEntity target = c.target();
        if (target == null || target.isDead()) {
            return;
        }
        Player s = c.shooter();
        Location mine = s.getLocation();
        Location his = target.getLocation();
        // The target moves only when the shooter was allowed to: half a swap would be a way to pull others out.
        Compat.teleport(s, his, TeleportCause.ENDER_PEARL, () -> {
            s.setFallDistance(0f);
            plugin.sched().entity(target, () -> {
                if (target.isValid() && !target.isDead()) {
                    Compat.teleport(target, mine, TeleportCause.ENDER_PEARL, () -> target.setFallDistance(0f));
                    Compat.sound(mine, "entity.enderman.teleport", 1f, 1.2f);
                }
            });
        });
    }

    /** Pull the shooter to the point. */
    private void grapple(ShotContext c, Params p) {
        Player s = c.shooter();
        Vector v = c.location().toVector().subtract(s.getLocation().toVector());
        double distance = v.length();
        if (distance < 1) {
            return;
        }
        double power = Math.min(p.num("power", 2.4, 0.1, 5), 0.5 + distance * 0.16);
        double up = v.getY() / distance * power + p.num("lift", 0.4, 0, 2);
        s.setVelocity(v.normalize().multiply(power).setY(Math.min(2.2, up)));
        plugin.shooter().softLanding(s, 100);
    }

    private void spawn(Context c, Params p) {
        Mode part = plugin.modes().projectile(p.str("use", ""));
        if (part == null || c.depth >= MAX_DEPTH) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int count = p.integer("count", part.count, 1, 40);
        double spread = p.num("spread", part.spread, 0, 360);
        double area = p.num("area", 0, 0, 12);
        double height = p.num("height", 0, 0, 40);
        double factor = p.num("power", 1, 0, 100);
        String way = p.str("direction", "forward").toLowerCase(Locale.ROOT);
        Vector side = c.dir.clone().multiply(-0.15);
        for (int i = 0; i < count; i++) {
            Vector v;
            double angle = Math.PI * 2 * i / count;
            switch (way) {
                case "up":
                    v = new Vector(0, 1, 0);
                    break;
                case "down":
                    v = new Vector(0, -1, 0);
                    break;
                case "ring":
                    v = new Vector(Math.cos(angle), p.num("lift", 0.2, -2, 2), Math.sin(angle));
                    break;
                case "random":
                    v = new Vector(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
                    break;
                case "back":
                    v = c.dir.clone().multiply(-1);
                    break;
                default:
                    v = c.dir.clone();
            }
            Location from = c.at.clone().add(side).add(random.nextDouble(-1, 1) * area, height, random.nextDouble(-1, 1) * area);
            if (!plugin.sched().owns(from)) {
                continue;
            }
            Context sub = c.sub(part, factor);
            sub.at = from;
            new Shot(sub, scatter(v, way.equals("ring") ? 0 : spread).multiply(part.speed), part.damage * sub.power).start();
        }
    }

    /** A random direction inside a cone of this many degrees; keeps nothing but the direction. */
    static Vector scatter(Vector dir, double degrees) {
        Vector v = dir.lengthSquared() < 1e-9 ? new Vector(0, 1, 0) : dir.clone().normalize();
        if (degrees <= 0) {
            return v;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Vector side = Math.abs(v.getY()) < 0.95 ? new Vector(0, 1, 0) : new Vector(1, 0, 0);
        Vector axis = v.clone().crossProduct(side).normalize().rotateAroundAxis(v, random.nextDouble(Math.PI * 2));
        return v.rotateAroundAxis(axis, Math.toRadians(degrees / 2) * Math.sqrt(random.nextDouble()));
    }

    private static String fill(ShotContext c, String text) {
        Location l = c.location();
        LivingEntity t = c.target();
        return text.replace("{player}", c.shooter().getName())
                .replace("{target}", t == null ? "" : t instanceof Player ? t.getName() : t.getType().name().toLowerCase(Locale.ROOT))
                .replace("{world}", l.getWorld().getName())
                .replace("{x}", String.valueOf(l.getBlockX())).replace("{y}", String.valueOf(l.getBlockY()))
                .replace("{z}", String.valueOf(l.getBlockZ())).replace("{mode}", c.mode());
    }

    private void command(ShotContext c, Params p) {
        if (p.flag("players-only", false) && !(c.target() instanceof Player)) {
            return;
        }
        String line = Hooks.placeholders(c.shooter(), fill(c, p.str("command", "")));
        if (line.isEmpty()) {
            return;
        }
        if (p.str("as", "console").equalsIgnoreCase("player")) {
            c.shooter().performCommand(line);
        } else {
            plugin.sched().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line));
        }
    }

    private interface Sender {
        void send(Player to, String line);
    }

    private void text(ShotContext c, Params p, Sender sender) {
        LivingEntity to = p.str("to", "shooter").equalsIgnoreCase("target") ? c.target() : c.shooter();
        if (to instanceof Player) {
            Player who = (Player) to;
            for (String line : p.strings("text")) {
                sender.send(who, Colors.parse(Hooks.glyphs(Hooks.placeholders(who, fill(c, line)))));
            }
        }
    }

}
