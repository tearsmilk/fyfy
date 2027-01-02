package me.tearsmilk.meteorfy.util;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.Locale;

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
}
