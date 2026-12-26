package me.tearsmilk.startyfy.util;

import me.tearsmilk.startyfy.brand.Brand;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Names and methods that changed between 1.16.5 and current versions. */
public final class Compat {

    private static final String[][] PARTICLES = {
            {"dust", "REDSTONE"}, {"totem_of_undying", "TOTEM"}, {"explosion_emitter", "EXPLOSION_HUGE"},
            {"explosion", "EXPLOSION_LARGE"}, {"firework", "FIREWORKS_SPARK"}, {"enchanted_hit", "CRIT_MAGIC"},
            {"witch", "SPELL_WITCH"}, {"effect", "SPELL"}, {"instant_effect", "SPELL_INSTANT"}, {"smoke", "SMOKE_NORMAL"},
            {"large_smoke", "SMOKE_LARGE"}, {"happy_villager", "VILLAGER_HAPPY"}, {"angry_villager", "VILLAGER_ANGRY"},
            {"enchant", "ENCHANTMENT_TABLE"}, {"splash", "WATER_SPLASH"}, {"bubble", "WATER_BUBBLE"},
            {"snowflake", "SNOWFLAKE", "SNOWBALL", "SNOW_SHOVEL"}, {"item_snowball", "SNOWBALL"}, {"poof", "EXPLOSION_NORMAL"},
            {"sonic_boom", "SONIC_BOOM", "FLASH"}, {"electric_spark", "ELECTRIC_SPARK", "CRIT_MAGIC"}};

    private static Method teleportAsync;
    private static Method setItemModel;

    static {
        try {
            teleportAsync = Entity.class.getMethod("teleportAsync", Location.class);
        } catch (NoSuchMethodException ignored) {
            // Spigot: the synchronous call is used
        }
        try {
            setItemModel = ItemMeta.class.getMethod("setItemModel", NamespacedKey.class);
        } catch (NoSuchMethodException ignored) {
            // before 1.21.2 there is no item_model component
        }
    }

    private Compat() {}

    /** The first material of "A|B|C" this server knows, or null. Newer blocks get an older fallback this way. */
    public static Material material(String names) {
        for (String name : names == null ? new String[0] : names.split("\\|")) {
            Material m = Material.matchMaterial(name.trim());
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    public static void actionBar(Player player, String text) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text));
    }

    public static Particle particle(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim().replace("minecraft:", "");
        for (String[] alias : PARTICLES) {
            for (String a : alias) {
                if (a.equalsIgnoreCase(n)) {
                    for (String candidate : alias) {
                        Particle p = particleExact(candidate);
                        if (p != null) {
                            return p;
                        }
                    }
                }
            }
        }
        return particleExact(n);
    }

    private static Particle particleExact(String name) {
        try {
            return Particle.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Spawn a particle seen from afar; ones that need extra data we do not have are drawn as coloured dust. */
    public static void spawn(World world, Particle particle, Location at, int count, double spread, double speed, int[] rgb) {
        if (particle == null) {
            return;
        }
        if (particle.getDataType() == Particle.DustOptions.class) {
            world.spawnParticle(particle, at, count, spread, spread, spread, speed,
                    new Particle.DustOptions(org.bukkit.Color.fromRGB(rgb[0], rgb[1], rgb[2]), 3f), true);
        } else if (particle.getDataType() == Void.class) {
            world.spawnParticle(particle, at, count, spread, spread, spread, speed, null, true);
        } else {
            spawn(world, particle("dust"), at, count, spread, speed, rgb);
        }
    }

    /** Sounds are addressed by key ("entity.blaze.shoot"), which never changed, unlike the enum. */
    public static void sound(Location at, String key, float volume, float pitch) {
        if (key != null && !key.isEmpty() && at.getWorld() != null) {
            at.getWorld().playSound(at, key.toLowerCase(Locale.ROOT), volume, pitch);
        }
    }

    /** Players we are teleporting now: on Paper the event of it comes some ticks later. */
    private static final java.util.Map<java.util.UUID, Integer> ON_THE_WAY = new java.util.concurrent.ConcurrentHashMap<>();

    /** Whether a teleport of this player is ours, asked in the event of it. */
    public static boolean teleporting(org.bukkit.entity.Player player) {
        return ON_THE_WAY.containsKey(player.getUniqueId());
    }

    /** On the thread of the entity. The future ends on some thread of the server: come back with sched().with(entity, ...). */
    public static CompletableFuture<Boolean> teleport(Entity entity, Location to) {
        if (!(entity instanceof org.bukkit.entity.Player)) {
            return send(entity, to);
        }
        java.util.UUID id = entity.getUniqueId();
        ON_THE_WAY.merge(id, 1, Integer::sum);
        CompletableFuture<Boolean> way;
        try {
            way = send(entity, to);
        } catch (RuntimeException | Error e) {
            ON_THE_WAY.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null);
            throw e;
        }
        return way.whenComplete((ok, error) -> ON_THE_WAY.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null));
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Boolean> send(Entity entity, Location to) {
        if (teleportAsync != null) {
            try {
                return (CompletableFuture<Boolean>) teleportAsync.invoke(entity, to);
            } catch (java.lang.reflect.InvocationTargetException e) { // Folia has no plain teleport to fall back to
                org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.WARNING, "[" + Brand.NAME + "] The teleport of " + entity.getName() + " to " + to + " failed", e.getCause());
                return CompletableFuture.completedFuture(false);
            } catch (ReflectiveOperationException ignored) {
                // fall through to the plain teleport
            }
        }
        return CompletableFuture.completedFuture(entity.teleport(to));
    }

    public static void itemModel(ItemMeta meta, String key) {
        String[] parts = key.toLowerCase(Locale.ROOT).split(":", 2);
        if (setItemModel == null || parts.length != 2) {
            return;
        }
        try {
            setItemModel.invoke(meta, new NamespacedKey(parts[0], parts[1]));
        } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
            // bad key: keep the base item look
        }
    }

    private static final String[][] ENTITIES = {{"SNOW_GOLEM", "SNOWMAN"}, {"MOOSHROOM", "MUSHROOM_COW"},
            {"ZOMBIFIED_PIGLIN", "PIG_ZOMBIE"}, {"TNT", "PRIMED_TNT"}, {"END_CRYSTAL", "ENDER_CRYSTAL"},
            {"LIGHTNING_BOLT", "LIGHTNING"}, {"FIREWORK_ROCKET", "FIREWORK"}, {"ITEM", "DROPPED_ITEM"}};
    private static final String[][] EFFECTS = {{"slowness", "SLOW"}, {"mining_fatigue", "SLOW_DIGGING"}, {"haste", "FAST_DIGGING"},
            {"strength", "INCREASE_DAMAGE"}, {"instant_health", "HEAL"}, {"instant_damage", "HARM"}, {"jump_boost", "JUMP"},
            {"nausea", "CONFUSION"}, {"resistance", "DAMAGE_RESISTANCE"}};

    /** The first entity type of "A|B|C" this server knows, or null. Old and new names both work. */
    public static EntityType entity(String names) {
        for (String name : names == null ? new String[0] : names.split("\\|")) {
            String n = name.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
            EntityType found = entityExact(n);
            for (String[] pair : ENTITIES) {
                if (found == null && (pair[0].equals(n) || pair[1].equals(n))) {
                    found = entityExact(pair[0]) == null ? entityExact(pair[1]) : entityExact(pair[0]);
                }
            }
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static EntityType entityExact(String name) {
        try {
            return EntityType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** @param key the current name, for example "slowness"; null when the server has no such effect */
    public static PotionEffectType effect(String key) {
        String k = key.toLowerCase(Locale.ROOT).trim().replace("minecraft:", "");
        for (String[] pair : EFFECTS) {
            if (pair[1].equalsIgnoreCase(k)) {
                k = pair[0];
            }
        }
        try {
            Object found = PotionEffectType.class.getMethod("getByKey", NamespacedKey.class).invoke(null, NamespacedKey.minecraft(k));
            if (found != null) {
                return (PotionEffectType) found;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 1.16.5 knows the old names only
        }
        for (String[] pair : EFFECTS) {
            if (pair[0].equals(k)) {
                return PotionEffectType.getByName(pair[1]);
            }
        }
        return PotionEffectType.getByName(k.toUpperCase(Locale.ROOT));
    }

    /** Attribute turned from an enum into an interface, so its constants are read by reflection. */
    private static Attribute attribute(String name) {
        for (String n : new String[] {name, "GENERIC_" + name, "PLAYER_" + name, "ZOMBIE_" + name}) {
            try {
                return (Attribute) Attribute.class.getField(n).get(null);
            } catch (ReflectiveOperationException ignored) {
                // another version, another name
            }
        }
        return null;
    }

    /** @param name the current name without a prefix, for example "MAX_HEALTH" or "SCALE". False when the entity has no such attribute. */
    public static boolean attribute(LivingEntity entity, String name, double value) {
        Attribute a = attribute(name.toUpperCase(Locale.ROOT));
        AttributeInstance i = a == null ? null : entity.getAttribute(a);
        if (i == null) {
            return false;
        }
        i.setBaseValue(value);
        return true;
    }

    /** The value with all modifiers, or -1 when the entity has no such attribute. */
    public static double attribute(LivingEntity entity, String name) {
        Attribute a = attribute(name.toUpperCase(Locale.ROOT));
        AttributeInstance i = a == null ? null : entity.getAttribute(a);
        return i == null ? -1 : i.getValue();
    }

    private static Method pathfinder;
    private static Method moveTo;

    /** Walk to a place with the navigation of Paper. False on Spigot, there the caller has to push the mob itself. */
    public static boolean walk(Mob mob, Location to, double speed) {
        try {
            if (pathfinder == null) {
                pathfinder = Mob.class.getMethod("getPathfinder");
                moveTo = pathfinder.getReturnType().getMethod("moveTo", Location.class, double.class);
            }
            return (Boolean) moveTo.invoke(pathfinder.invoke(mob), to, speed);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
