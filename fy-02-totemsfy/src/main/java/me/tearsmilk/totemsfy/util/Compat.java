package me.tearsmilk.totemsfy.util;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Method;
import java.util.Locale;

/** Names and methods that changed between 1.16.5 and current versions. */
public final class Compat {

    private static final String[][] EFFECTS = {
            {"speed", "SPEED"}, {"slowness", "SLOW"}, {"haste", "FAST_DIGGING"}, {"mining_fatigue", "SLOW_DIGGING"},
            {"strength", "INCREASE_DAMAGE"}, {"jump_boost", "JUMP"}, {"nausea", "CONFUSION"},
            {"resistance", "DAMAGE_RESISTANCE"}, {"instant_health", "HEAL"}, {"instant_damage", "HARM"}};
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

    @SuppressWarnings("deprecation")
    public static PotionEffectType effect(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim().replace("minecraft:", "");
        for (String[] alias : EFFECTS) {
            if (n.equals(alias[0]) || n.equalsIgnoreCase(alias[1])) {
                PotionEffectType old = PotionEffectType.getByName(alias[1]);
                return old != null ? old : PotionEffectType.getByName(alias[0].toUpperCase(Locale.ROOT));
            }
        }
        return PotionEffectType.getByName(n.toUpperCase(Locale.ROOT));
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

    /** Spawn a particle; ones that need extra data we do not have are drawn as coloured dust. */
    public static void spawn(World world, Particle particle, Location at, int count, double spread, double speed, int[] rgb) {
        if (particle == null) {
            return;
        }
        if (particle.getDataType() == Particle.DustOptions.class) {
            world.spawnParticle(particle, at, count, spread, spread, spread, speed,
                    new Particle.DustOptions(org.bukkit.Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.4f));
        } else if (particle.getDataType() == Void.class) {
            world.spawnParticle(particle, at, count, spread, spread, spread, speed);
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

    public static void teleport(Entity entity, Location to) {
        if (teleportAsync != null) {
            try {
                teleportAsync.invoke(entity, to);
                return;
            } catch (ReflectiveOperationException ignored) {
                // fall through to the plain teleport
            }
        }
        entity.teleport(to);
    }

    /** The stored bed / anchor position without loading its chunk (Paper and Folia), or null. */
    public static Location savedBed(Player player) {
        Location at = null;
        try {
            at = (Location) Player.class.getMethod("getRespawnLocation", boolean.class).invoke(player, false);
        } catch (ReflectiveOperationException e) {
            try { // before 1.21.4
                at = (Location) Player.class.getMethod("getPotentialBedLocation").invoke(player);
            } catch (ReflectiveOperationException ignored) {
                // unknown server
            }
        }
        return at == null ? null : new Location(at.getWorld(), at.getBlockX() + 0.5, at.getBlockY() + 0.6, at.getBlockZ() + 0.5);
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

    @SuppressWarnings("deprecation")
    public static double maxHealth(Player player) {
        return player.getMaxHealth();
    }
}
