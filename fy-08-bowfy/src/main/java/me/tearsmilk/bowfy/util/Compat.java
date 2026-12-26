package me.tearsmilk.bowfy.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static Method setFreezeTicks;

    static {
        try {
            teleportAsync = Entity.class.getMethod("teleportAsync", Location.class, TeleportCause.class);
        } catch (NoSuchMethodException ignored) {
            // Spigot: the synchronous call is used
        }
        try {
            setFreezeTicks = Entity.class.getMethod("setFreezeTicks", int.class);
        } catch (NoSuchMethodException ignored) {
            // before 1.17 there is no powder snow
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
        teleport(entity, to, TeleportCause.PLUGIN);
    }

    public static void teleport(Entity entity, Location to, TeleportCause cause) {
        teleport(entity, to, cause, () -> { });
    }

    /** @param done runs on the entity's thread, only when the teleport was not refused */
    public static void teleport(Entity entity, Location to, TeleportCause cause, Runnable done) {
        if (teleportAsync != null) {
            try {
                ((CompletableFuture<?>) teleportAsync.invoke(entity, to, cause)).thenAccept(ok -> {
                    if (Boolean.TRUE.equals(ok)) {
                        done.run();
                    }
                });
                return;
            } catch (ReflectiveOperationException ignored) {
                // fall through to the plain teleport
            }
        }
        if (entity.teleport(to, cause)) {
            done.run();
        }
    }

    /** Whether the server runs this Minecraft version (1.20.5, 26.3...) or a newer one. */
    public static boolean atLeast(int major, int minor, int patch) {
        return atLeast(Bukkit.getBukkitVersion(), major, minor, patch);
    }

    static boolean atLeast(String version, int major, int minor, int patch) {
        Matcher m = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(version);
        if (!m.find()) {
            return true;
        }
        int[] now = {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3) == null ? 0 : Integer.parseInt(m.group(3))};
        int[] than = {major, minor, patch};
        for (int i = 0; i < 3; i++) {
            if (now[i] != than[i]) {
                return now[i] > than[i];
            }
        }
        return true;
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
    public static double maxHealth(LivingEntity entity) {
        return entity.getMaxHealth();
    }

    /** The frosty look of 1.17 and newer; the slowness itself comes from a potion. */
    public static void frost(Entity entity, int ticks) {
        if (setFreezeTicks != null) {
            try {
                setFreezeTicks.invoke(entity, ticks);
            } catch (ReflectiveOperationException ignored) {
                // only a look
            }
        }
    }
}
