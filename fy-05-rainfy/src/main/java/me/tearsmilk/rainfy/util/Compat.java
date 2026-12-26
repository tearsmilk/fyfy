package me.tearsmilk.rainfy.util;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attributable;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Method;
import java.util.ArrayList;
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
            {"witch", "SPELL_WITCH"}, {"effect", "SPELL"}, {"instant_effect", "SPELL_INSTANT"}, {"smoke", "SMOKE_NORMAL"}, {"dripping_water", "DRIP_WATER"}, {"dripping_lava", "DRIP_LAVA"},
            {"rain", "WATER_DROP"}, {"fishing", "WATER_WAKE"}, {"item_slime", "SLIME"}, {"entity_effect", "SPELL_MOB"},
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

    /** @param name one name, or several as "darkness|blindness": the first that this version has */
    @SuppressWarnings("deprecation")
    public static PotionEffectType effect(String name) {
        for (int bar = name.indexOf('|'); bar >= 0; bar = name.indexOf('|')) {
            PotionEffectType first = effect(name.substring(0, bar));
            if (first != null) {
                return first;
            }
            name = name.substring(bar + 1);
        }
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

    /**
     * Spawn a particle; ones that need extra data we do not have are drawn as coloured dust.
     *
     * @param only the one player who sees it, or null for everybody around
     */
    public static void spawn(Player only, Particle particle, Location at, int count, double spread, double speed, int[] rgb) {
        spawn(only, particle, at, count, spread, spread, speed, rgb);
    }

    public static void spawn(Player only, Particle particle, Location at, int count, double spreadXZ, double spreadY,
                             double speed, int[] rgb) {
        World world = at.getWorld();
        if (particle == null || world == null) {
            return;
        }
        Object data = null;
        if (particle.getDataType() == Particle.DustOptions.class) {
            data = new Particle.DustOptions(org.bukkit.Color.fromRGB(rgb[0], rgb[1], rgb[2]), 1.4f);
        } else if (particle.getDataType() != Void.class) {
            spawn(only, particle("dust"), at, count, spreadXZ, spreadY, speed, rgb);
            return;
        }
        if (only != null) {
            only.spawnParticle(particle, at, count, spreadXZ, spreadY, spreadXZ, speed, data);
        } else {
            world.spawnParticle(particle, at, count, spreadXZ, spreadY, spreadXZ, speed, data);
        }
    }

    /** Sounds are addressed by key ("entity.blaze.shoot"), which never changed, unlike the enum. */
    public static void sound(Location at, String key, float volume, float pitch) {
        String sound = soundKey(key);
        if (sound != null && at.getWorld() != null) {
            at.getWorld().playSound(at, sound, volume, pitch);
        }
    }

    /** The same, heard by one player only. */
    public static void sound(Player only, Location at, String key, float volume, float pitch) {
        String sound = soundKey(key);
        if (sound != null) {
            only.playSound(at, sound, volume, pitch);
        }
    }

    /** @return null for a text the server would throw an exception at */
    private static String soundKey(String key) {
        String k = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        return k.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+") ? k : null;
    }

    /** Zombies call others when hurt on hard difficulty; nobody would watch those. */
    public static void noReinforcements(LivingEntity mob) {
        for (String name : new String[] {"SPAWN_REINFORCEMENTS", "ZOMBIE_SPAWN_REINFORCEMENTS"}) { // renamed in 1.21.3
            try {
                Class<?> type = Class.forName("org.bukkit.attribute.Attribute");
                Object value = Attributable.class.getMethod("getAttribute", type).invoke(mob, type.getField(name).get(null));
                if (value != null) {
                    AttributeInstance now = (AttributeInstance) value;
                    new ArrayList<>(now.getModifiers()).forEach(now::removeModifier);
                    now.setBaseValue(0);
                }
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the other name
            }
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
