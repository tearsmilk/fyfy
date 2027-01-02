package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.DropType;
import me.tearsmilk.rainfy.core.PlayerTracker;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.util.Colors;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.Ranges;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Further built-in actions and conditions, registered after those of the core. */
public final class MoreActions {

    private static final int TRIES = 12;

    private final RainFyPlugin plugin;

    private MoreActions(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(RainFyPlugin plugin, ActionRegistry r) {
        MoreActions a = new MoreActions(plugin);
        Freeze freeze = new Freeze(plugin);
        plugin.getServer().getPluginManager().registerEvents(freeze, plugin);

        r.action("freeze", ActionKind.PLAYER, (c, args) -> {
            if (c.rain() instanceof ActiveRain) {
                freeze.freeze(c.player(), (ActiveRain) c.rain(), args.ticks(c, 0, "time", 40));
            }
        });
        r.action("random-potion", ActionKind.PLAYER, a::randomPotion, MoreActions::checkPotions);
        r.action("spawn-mob", ActionKind.PLACE, a::spawnMob, args -> CoreActions.known(args, 0, "mob", "mob", v -> mob(v) != null
                || args.conf().bool("optional", false)));
        r.action("spawn-drop", ActionKind.PLACE, a::spawnDrop, args -> args.has(0, "type") ? null : "no drop type given");
        r.action("teleport", ActionKind.PLAYER, a::teleport, MoreActions::checkTeleport);
        r.action("explosion", ActionKind.PLACE, a::explosion, CoreActions.number("damage"));

        r.condition("biome", (c, args) -> {
            Location at = c.location();
            if (at == null || at.getWorld() == null) {
                return false;
            }
            Keyed biome = at.getBlock().getBiome(); // an enum that later became an interface
            return listed(args.text(c), biome.getKey().getKey());
        });
        r.condition("daytime", (c, args) -> {
            Location at = c.location();
            boolean night = at != null && at.getWorld() != null && at.getWorld().getTime() >= 13000 && at.getWorld().getTime() < 23000;
            return at != null && night == args.str(c, 0, "part", "day").equalsIgnoreCase("night");
        });
        r.condition("effect", (c, args) -> {
            PotionEffectType type = Compat.effect(args.str(c, 0, "type", ""));
            return c.player() != null && type != null && c.player().hasPotionEffect(type);
        });
        r.condition("money", (c, args) -> {
            Economy economy = c.player() == null ? null : plugin.economy().resolve(args.str(c, 2, "currency",
                    c.rain() instanceof ActiveRain ? ((ActiveRain) c.rain()).rain().currency : "default"));
            return economy != null && test(c, args, economy.balance(c.player()));
        });
        // place in the top right now; a player without points has none
        r.condition("place", (c, args) -> {
            int place = c.player() == null || !(c.rain() instanceof ActiveRain) ? 0
                    : ((ActiveRain) c.rain()).top().indexOf(c.player().getUniqueId()) + 1;
            return place > 0 && test(c, args, place);
        });
        // percent of the duration that has passed
        r.condition("progress", (c, args) -> c.rain().durationSeconds() > 0
                && test(c, args, 100D - 100D * c.rain().secondsLeft() / c.rain().durationSeconds()));
        // how many pieces of armour are on, or of one material: "armor >= 2 leather"
        r.condition("armor", (c, args) -> {
            if (c.player() == null) {
                return false;
            }
            String material = args.str(c, 2, "material", "").toUpperCase(Locale.ROOT);
            int worn = 0;
            for (ItemStack piece : c.player().getInventory().getArmorContents()) {
                worn += piece != null && piece.getType() != Material.AIR && piece.getType().name().startsWith(material) ? 1 : 0;
            }
            return test(c, args, worn);
        });
        r.condition("in-water", (c, args) -> c.player() != null && c.player().getLocation().getBlock().getType() == Material.WATER);
        r.condition("burning", (c, args) -> c.player() != null && c.player().getFireTicks() > 0);
        r.condition("frozen", (c, args) -> c.player() != null && freeze.frozen(c.player()));
        r.condition("sprinting", (c, args) -> c.player() != null && c.player().isSprinting());
    }

    /** The same writing as for the numbers of the core: "< 10", ">= 5" or just "5". */
    private static boolean test(RainContext c, ActionArgs args, double left) {
        String first = args.str(c, 0, "operator", "==");
        boolean operator = ActionArgs.isOperator(first);
        return ActionArgs.compare(Ranges.show(left), operator ? first : "==", operator ? args.str(c, 1, "value", "0") : first);
    }

    private static boolean listed(String list, String value) {
        for (String name : list.toLowerCase(Locale.ROOT).split("[,\\s]+")) {
            if (name.replace("minecraft:", "").equals(value)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ potions

    /** Entries of "effects": 'speed 2 10s "&bName" weight=3', or the short "speed,haste,luck" with a common level and time. */
    private static List<ActionArgs> potions(ActionArgs args) {
        List<ActionArgs> out = new ArrayList<>();
        if (args.conf().raw("effects") instanceof List) {
            for (String line : args.conf().strings("effects")) {
                out.add(new ActionArgs(line, Conf.EMPTY));
            }
        } else {
            for (String name : String.valueOf(args.written(0, "effects")).split(",")) {
                out.add(new ActionArgs(name, Conf.EMPTY));
            }
        }
        return out;
    }

    private static String checkPotions(ActionArgs args) {
        if (!args.has(0, "effects") && !args.conf().has("effects")) {
            return "no effects given";
        }
        for (ActionArgs e : potions(args)) {
            String problem = CoreActions.known(e, 0, "type", "effect", v -> Compat.effect(v) != null);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    /** Adds {effect}: the name of what was given. */
    private void randomPotion(RainContext c, ActionArgs args) {
        List<ActionArgs> all = potions(args);
        all.removeIf(e -> Compat.effect(e.str(c, 0, "type", "")) == null || e.num(c, -1, "weight", 1) <= 0);
        if (all.isEmpty() || c.player().isDead()) {
            return;
        }
        double at = 0;
        for (ActionArgs e : all) {
            at += e.num(c, -1, "weight", 1);
        }
        at *= ThreadLocalRandom.current().nextDouble();
        ActionArgs chosen = all.get(all.size() - 1);
        for (ActionArgs e : all) {
            at -= e.num(c, -1, "weight", 1);
            if (at < 0) {
                chosen = e;
                break;
            }
        }
        int level = chosen.integer(c, 1, "level", args.integer(c, 1, "level", 1));
        int time = chosen.ticks(c, 2, "time", args.ticks(c, 2, "time", 200));
        c.player().addPotionEffect(new PotionEffect(Compat.effect(chosen.str(c, 0, "type", "")), Math.max(1, time), Math.max(0, level - 1)));
        c.var("effect", chosen.str(c, 3, "name", chosen.str(c, 0, "type", "").replace('_', ' ')));
    }

    // ------------------------------------------------------------------ mobs and drops

    private static EntityType mob(String name) {
        try {
            EntityType type = EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", ""));
            return type.isAlive() && type.isSpawnable() ? type : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Whose limit a new thing counts against: the player of the moment, or the one the drop was made for.
     * On Folia he must be in the same region as the place.
     */
    private Player owner(RainContext c) {
        Player p = c.player() != null ? c.player() : c.drop() == null ? null : Bukkit.getPlayer(c.drop().owner());
        return p != null && plugin.sched().owns(p) ? p : null;
    }

    /** The long form has them as they are, the short one as lifetime=60s health=10. */
    private static Conf options(ActionArgs args) {
        Map<String, Object> all = new HashMap<>(args.conf().map());
        for (String key : new String[] {"health", "baby", "lifetime", "name", "glow", "target", "silent", "score", "value", "loot", "xp", "burn", "fall-damage"}) {
            String v = args.written(-1, key);
            if (v != null) {
                all.put(key, v);
            }
        }
        return new Conf(all);
    }

    private void spawnMob(RainContext c, ActionArgs args) {
        EntityType type = mob(args.str(c, 0, "mob", ""));
        if (type != null) {
            spawn(c, DropType.mob(type, options(args)), args.integer(c, 1, "amount", 1), args.num(c, 2, "radius", c.placed() ? 1.5 : 5),
                    args.num(c, -1, "height", 1));
        }
    }

    private void spawnDrop(RainContext c, ActionArgs args) {
        String id = args.str(c, 0, "type", "");
        if (c.rain() instanceof ActiveRain) {
            for (DropType type : ((ActiveRain) c.rain()).rain().drops()) {
                if (type.id().equalsIgnoreCase(id)) {
                    // Without a place it falls from the sky like the rest, only lower.
                    spawn(c, type, args.integer(c, 1, "amount", 1), args.num(c, 2, "radius", c.placed() ? 1 : 5),
                            args.num(c, -1, "height", c.placed() ? 1.2 : 10));
                }
            }
        }
    }

    /** Things watched like any other drop: limited, not saved, gone with the rain. Only under open sky. */
    private void spawn(RainContext c, DropType type, int amount, double radius, double height) {
        Player p = owner(c);
        if (p == null || !(c.rain() instanceof ActiveRain) || c.trigger() == Trigger.ON_DROP_SPAWN) { // that one would never stop
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < Math.min(amount, 50); i++) {
            for (int attempt = 0; attempt < TRIES; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = c.placed() ? random.nextDouble() * radius : radius * (0.5 + random.nextDouble() / 2);
                Location at = c.location().add(Math.cos(angle) * distance, height, Math.sin(angle) * distance);
                if (height < 3 && plugin.sched().owns(at) && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                    double ground = at.getWorld().getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.MOTION_BLOCKING) + 1;
                    if (Math.abs(ground - at.getY()) > 6) {
                        continue; // the roof of a house or the bottom of a cliff
                    }
                    at.setY(Math.max(at.getY(), ground));
                }
                at.setPitch(90f);
                if (plugin.drops().spawnAt(p, (ActiveRain) c.rain(), type, at) != null) {
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ teleport

    private static String checkTeleport(ActionArgs args) {
        String mode = args.written(0, "to");
        return mode == null ? "no place given: random <blocks>, up <blocks>, spawn, drop or x y z [world]"
                : mode.matches("(?i)random|up|spawn|drop") || mode.indexOf('{') >= 0 || args.has(2, "z") ? null
                : "unknown place '" + mode + "'";
    }

    private void teleport(RainContext c, ActionArgs args) {
        Player p = c.player();
        Location from = p.getLocation();
        Location to = null;
        switch (args.str(c, 0, "to", "").toLowerCase(Locale.ROOT)) {
            case "random":
                to = randomPlace(c, from, args.num(c, 1, "radius", 10));
                break;
            case "up":
                to = from.clone().add(0, args.num(c, 1, "blocks", 10), 0);
                for (double y = from.getY() + 2; y <= to.getY() + 1; y++) { // not into a ceiling
                    if (!at(from, y).isPassable()) {
                        to.setY(Math.max(from.getY(), Math.floor(y) - 2));
                        break;
                    }
                }
                break;
            case "spawn":
                to = p.getWorld().getSpawnLocation().add(0.5, 0, 0.5);
                break;
            case "drop":
                to = c.placed() ? c.location() : null;
                break;
            default:
                World world = args.has(3, "world") ? Bukkit.getWorld(args.str(c, 3, "world", "")) : p.getWorld();
                if (world != null) {
                    to = new Location(world, args.num(c, 0, "x", from.getX()), args.num(c, 1, "y", from.getY()), args.num(c, 2, "z", from.getZ()));
                }
        }
        if (to != null && !p.isDead()) {
            to.setYaw(from.getYaw());
            to.setPitch(from.getPitch());
            p.leaveVehicle();
            p.setFallDistance(0);
            Compat.teleport(p, to);
        }
    }

    private static Block at(Location column, double y) {
        return column.getWorld().getBlockAt(column.getBlockX(), (int) Math.floor(y), column.getBlockZ());
    }

    /** Solid harmless ground under open sky inside the rain; null when there is none near. */
    private Location randomPlace(RainContext c, Location from, double radius) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        World w = from.getWorld();
        for (int i = 0; i < TRIES * 2 && w.getEnvironment() != World.Environment.NETHER; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = Math.min(radius, 3) + Math.sqrt(random.nextDouble()) * Math.max(0, radius - 3);
            Location at = from.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
            if (!plugin.sched().owns(at) || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue;
            }
            Block ground = w.getBlockAt(at.getBlockX(), w.getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.MOTION_BLOCKING), at.getBlockZ());
            if (!ground.getType().isSolid() || ground.getType().name().matches("CACTUS|MAGMA_BLOCK|.*CAMPFIRE|POINTED_DRIPSTONE")
                    || !ground.getRelative(0, 1, 0).isPassable() || ground.getRelative(0, 1, 0).getType().name().matches(".*FIRE|.*BERRY_BUSH|WITHER_ROSE")) {
                continue;
            }
            Location to = ground.getLocation().add(0.5, 1, 0.5);
            if (c.rain().contains(to)) {
                return to;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ explosion

    /** Looks and sounds like an explosion, but only hurts players of this rain who are under open sky. No block or item suffers. */
    private void explosion(RainContext c, ActionArgs args) {
        Location at = c.location();
        double damage = args.num(c, 0, "damage", 4);
        double radius = Math.max(0.5, Math.min(16, args.num(c, 1, "radius", 3)));
        double push = args.num(c, 2, "push", 0.6);
        Compat.spawn(null, Compat.particle("explosion"), at.clone().add(0, 0.5, 0), (int) Math.ceil(radius), radius / 4, 0, Colors.rgb("#FFFFFF"));
        Compat.sound(at, args.str(c, -1, "sound", "entity.generic.explode"), 1f, 1f);
        for (Entity e : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (!(e instanceof Player)) {
                continue;
            }
            Player p = (Player) e;
            PlayerTracker.State s = plugin.tracker().state(p);
            double distance = p.getLocation().distance(at);
            if (s == null || s.rain() != c.rain() || s.cover() != PlayerTracker.Cover.NONE || distance > radius || p.isDead()
                    || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            double share = 1 - 0.7 * distance / radius;
            if (damage > 0) {
                p.damage(damage * share);
            }
            if (push > 0) {
                Vector away = p.getLocation().toVector().subtract(at.toVector()).setY(0);
                away = away.lengthSquared() < 0.01 ? new Vector() : away.normalize().multiply(push * share);
                p.setVelocity(away.setY(0.35 * Math.min(2, push / 0.6) * share));
            }
        }
    }
}
