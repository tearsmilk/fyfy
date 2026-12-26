package me.tearsmilk.rainfy.core;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.action.Step;
import me.tearsmilk.rainfy.action.StepParser;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Colors;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.Conf;
import me.tearsmilk.rainfy.util.ItemSpec;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.util.Times;
import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.concurrent.ThreadLocalRandom;

/** Loads rains/*.yml, one file per rain, and picks random ones. */
public final class Rains {

    private final RainFyPlugin plugin;
    private volatile Map<String, Rain> all = Collections.emptyMap();

    public Rains(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public Collection<Rain> all() {
        return all.values();
    }

    public Rain get(String id) {
        return id == null ? null : all.get(id.toLowerCase(Locale.ROOT));
    }

    /** Coloured name. */
    public static String name(Rain rain) {
        return Messages.format(null, rain.name);
    }

    public void load(File folder) {
        Map<String, Rain> found = new LinkedHashMap<>();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        List<Rain> list = new ArrayList<>();
        for (File file : files == null ? new File[0] : files) {
            String id = file.getName().substring(0, file.getName().length() - 4).toLowerCase(Locale.ROOT);
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.load(file);
                if (yaml.getBoolean("enabled", true)) {
                    list.add(read(id, Conf.of(yaml, plugin.messages()::rainText), problem -> plugin.getLogger().warning(problem)));
                }
            } catch (IOException | InvalidConfigurationException e) {
                plugin.getLogger().severe("rains/" + file.getName() + " has an error, this rain is off until it is fixed: " + e.getMessage());
            }
        }
        list.sort((a, b) -> a.rarity != b.rarity ? a.rarity.compareTo(b.rarity) : a.id.compareTo(b.id));
        for (Rain r : list) {
            found.put(r.id, r);
        }
        all = Collections.unmodifiableMap(found);
    }

    private Rain read(String id, Conf c, Consumer<String> problems) {
        String file = "rains/" + id + ".yml";
        StepParser parser = new StepParser(problems);
        Rain r = new Rain();
        r.id = id;
        r.name = c.str("name", id);
        r.description = c.strings("description");
        r.rarity = Rarity.byKey(c.str("rarity", "common"));
        if (r.rarity == null) {
            problems.accept(file + ": unknown rarity '" + c.str("rarity", "") + "', using common");
            r.rarity = Rarity.COMMON;
        }
        r.weight = Math.max(0, c.num("weight", 1));
        String[] duration = c.str("duration", "3m").split("-");
        r.minDuration = Math.max(20, Times.ticks(duration[0], 3600));
        r.maxDuration = Math.max(r.minDuration, Times.ticks(duration[duration.length - 1], r.minDuration));
        r.zones = c.strings("zones");
        r.minPlayers = c.integer("min-players", 0);
        r.effects = c.strings("effects");
        r.texts = new HashMap<>();
        for (String key : c.sub("texts").map().keySet()) {
            r.texts.put(key, c.sub("texts").str(key, ""));
        }

        Conf look = c.sub("visual");
        r.weather = look.str("weather", "rain").toLowerCase(Locale.ROOT);
        String time = look.str("time", "none").toLowerCase(Locale.ROOT);
        r.time = time.equals("day") ? 6000 : time.equals("night") ? 18000 : time.matches("\\d+") ? Long.parseLong(time) : -1;
        r.barColor = constant(BarColor.class, look.str("bossbar-color", "BLUE"), BarColor.BLUE);
        r.barStyle = constant(BarStyle.class, look.str("bossbar-style", "SOLID"), BarStyle.SOLID);
        Conf particles = look.sub("particles");
        if (particles.has("type")) {
            r.visual = new Rain.Visual();
            r.visual.particle = Compat.particle(particles.str("type", ""));
            r.visual.color = Colors.rgb(particles.str("color", "#FFFFFF"));
            r.visual.count = particles.integer("count", 10);
            r.visual.radius = particles.num("radius", 8);
            if (r.visual.particle == null) {
                problems.accept(file + ": unknown particle '" + particles.str("type", "") + "'");
            }
        }

        Conf protect = c.sub("protection");
        r.protection = new Protection();
        r.protection.helmet = protect.bool("helmet", false);
        r.protection.items = protect.strings("items");
        r.protection.wear = protect.integer("wear", 0);

        Conf drops = c.sub("drops");
        r.rate = Math.max(0, drops.num("rate", 1));
        r.radius = Math.max(1, Math.min(32, drops.num("radius", 10)));
        r.height = Math.max(3, Math.min(60, drops.num("height", 14)));
        r.maxPerPlayer = drops.integer("max-per-player", 15);
        r.maxDrops = drops.integer("max", 150);
        r.pickupLimit = drops.integer("pickup-limit", 0);
        r.drops = new ArrayList<>();
        for (String key : drops.sub("types").map().keySet()) {
            DropType type = drop(key, drops.sub("types").sub(key), parser, file + " drops." + key, problems);
            if (type != null) {
                r.drops.add(type);
                r.dropWeight += type.weight;
            }
        }

        Conf triggers = c.sub("triggers");
        for (String key : triggers.map().keySet()) {
            Trigger trigger = Trigger.byKey(key);
            if (trigger == null) {
                problems.accept(file + ": unknown trigger '" + key + "'");
            } else {
                r.triggers.put(trigger, blocks(trigger, triggers.raw(key), parser, file + " " + key));
            }
        }
        if (!r.triggers.containsKey(Trigger.ON_PLAYER_WET)) { // the event for other plugins still needs a period
            r.triggers.put(Trigger.ON_PLAYER_WET, Collections.singletonList(new Block(20, 0, Collections.<Step>emptyList())));
        }

        Conf shop = c.sub("shop");
        r.sold = shop.bool("sell", false);
        r.price = Math.max(0, shop.num("price", 0));
        r.currency = shop.str("currency", c.str("currency", "default"));
        r.icon = ItemSpec.of(shop.raw("icon"), "WATER_BUCKET");
        return r;
    }

    private static List<Block> blocks(Trigger trigger, Object node, StepParser parser, String where) {
        List<Block> out = new ArrayList<>();
        List<?> list = node instanceof List ? (List<?>) node : Collections.singletonList(node);
        List<Object> plain = new ArrayList<>();
        for (Object o : list) {
            Conf c = Conf.from(o);
            // A block has "every" or "at"; anything else in the list is an action by itself.
            if (c.has("every") || c.has("at") || o instanceof Map && !(node instanceof List)) {
                out.add(new Block(c.ticks("every", period(trigger)), c.num("at", 1), parser.list(c.raw("do"), where)));
            } else if (o != null) {
                plain.add(o);
            }
        }
        if (!plain.isEmpty()) {
            out.add(new Block(period(trigger), trigger == Trigger.ON_PHASE ? 50 : 1, parser.list(plain, where)));
        }
        return Collections.unmodifiableList(out);
    }

    private static int period(Trigger trigger) {
        return trigger == Trigger.ON_PLAYER_WET || trigger == Trigger.ON_SECOND ? 20 : trigger == Trigger.ON_INTERVAL ? 200 : 0;
    }

    private DropType drop(String id, Conf c, StepParser parser, String where, Consumer<String> problems) {
        DropType d = new DropType();
        d.id = id;
        d.options = c;
        d.kind = constant(DropType.Kind.class, c.str("type", "item"), null);
        if (d.kind == null) {
            problems.accept(where + ": unknown type '" + c.str("type", "") + "', use item, mob, projectile, block or particle");
            return null;
        }
        d.weight = Math.max(0, c.num("weight", 1));
        d.value = c.str("value", "1");
        d.score = c.integer("score", 1);
        d.name = c.str("name", "");
        d.glow = c.bool("glow", false);
        d.damage = c.str("damage", "0");
        d.color = Colors.rgb(c.str("color", "#FFFFFF"));
        d.speed = Math.max(0.05, c.num("fall-speed", d.kind == DropType.Kind.PROJECTILE ? 1.2 : 0.3));
        d.keep = c.bool("keep", false);
        // Mobs live until the end of the rain unless told otherwise.
        d.lifetime = c.ticks("lifetime", d.kind == DropType.Kind.MOB ? 0 : d.kind == DropType.Kind.ITEM ? 600 : 200);
        d.onSpawn = parser.list(c.raw("on-spawn"), where + " on-spawn");
        d.onLand = parser.list(c.raw("on-land"), where + " on-land");
        d.onPickup = parser.list(c.raw("on-pickup"), where + " on-pickup");
        d.onHit = parser.list(c.raw("on-hit"), where + " on-hit");
        String problem = null;
        switch (d.kind) {
            case ITEM:
                // "name" is the text above the falling item; a kept item takes its own from "item: {name: ...}".
                d.item = ItemSpec.of(c.raw("item"), "GOLD_NUGGET");
                problem = d.item.valid() ? null : "unknown item '" + d.item.item + "'";
                break;
            case MOB:
                d.entity = constant(EntityType.class, c.str("mob", ""), null);
                problem = d.entity != null && d.entity.isAlive() && d.entity.isSpawnable() ? null
                        : "mob '" + c.str("mob", "") + "' does not exist in this version";
                break;
            case PROJECTILE:
                d.entity = constant(EntityType.class, c.str("projectile", "ARROW"), null);
                problem = d.entity != null && d.entity.getEntityClass() != null
                        && org.bukkit.entity.Projectile.class.isAssignableFrom(d.entity.getEntityClass()) ? null
                        : "unknown projectile '" + c.str("projectile", "") + "'";
                break;
            case BLOCK:
                d.block = Material.matchMaterial(c.str("block", "MAGMA_BLOCK"));
                problem = d.block != null && d.block.isBlock() && d.block != Material.AIR ? null : "unknown block '" + c.str("block", "") + "'";
                break;
            default:
                d.particle = Compat.particle(c.str("particle", "falling_water"));
                problem = d.particle != null ? null : "unknown particle '" + c.str("particle", "") + "'";
        }
        if (problem != null) {
            // "optional: true" is for things that newer versions have and older ones do not
            if (!c.bool("optional", false)) {
                problems.accept(where + ": " + problem);
            }
            return null;
        }
        return d;
    }

    private static <E extends Enum<E>> E constant(Class<E> type, String name, E def) {
        try {
            return Enum.valueOf(type, name.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace("MINECRAFT:", ""));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    /** Names of actions may come from plugins enabled after us, so this runs after the server has started. */
    public void validate(Consumer<String> problems) {
        for (Rain r : all.values()) {
            for (List<Block> blocks : r.triggers.values()) {
                for (Block b : blocks) {
                    plugin.registry().validate(b.steps, problems);
                }
            }
            for (DropType d : r.drops) {
                for (List<Step> steps : Arrays.asList(d.onSpawn, d.onLand, d.onPickup, d.onHit)) {
                    plugin.registry().validate(steps, problems);
                }
            }
            for (String effect : r.effects) {
                if (plugin.registry().effect(effect) == null) {
                    problems.accept("rains/" + r.id + ".yml: unknown effect '" + effect + "'");
                }
            }
        }
    }

    /**
     * First the rarity by its chance among those that have a suitable rain, then a rain by weight.
     *
     * @return null when nothing suits
     */
    public Rain random(Predicate<Rain> filter) {
        Map<Rarity, List<Rain>> groups = new java.util.EnumMap<>(Rarity.class);
        double total = 0;
        for (Rain r : all.values()) {
            if (r.weight > 0 && chance(r.rarity) > 0 && filter.test(r)) {
                if (!groups.containsKey(r.rarity)) {
                    groups.put(r.rarity, new ArrayList<>());
                    total += chance(r.rarity);
                }
                groups.get(r.rarity).add(r);
            }
        }
        double at = ThreadLocalRandom.current().nextDouble() * total;
        List<Rain> chosen = null;
        for (Map.Entry<Rarity, List<Rain>> e : groups.entrySet()) {
            chosen = e.getValue();
            at -= chance(e.getKey());
            if (at < 0) {
                break;
            }
        }
        if (chosen == null) {
            return null;
        }
        double sum = 0;
        for (Rain r : chosen) {
            sum += r.weight;
        }
        double pick = ThreadLocalRandom.current().nextDouble() * sum;
        for (Rain r : chosen) {
            pick -= r.weight;
            if (pick < 0) {
                return r;
            }
        }
        return chosen.get(chosen.size() - 1);
    }

    /** Chance of a rarity from config.yml. */
    public double chance(Rarity rarity) {
        return Math.max(0, Ranges.roll(plugin.getConfig().getString("rarity-chances." + rarity.key(), "0"), 0));
    }
}
