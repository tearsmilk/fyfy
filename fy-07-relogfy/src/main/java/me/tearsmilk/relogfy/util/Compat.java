package me.tearsmilk.relogfy.util;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandMap;
import org.bukkit.command.FormattedCommandAlias;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Names and methods that changed between 1.16.5 and current versions. */
public final class Compat {

    private static final String[][] EFFECTS = {
            {"speed", "SPEED"}, {"slowness", "SLOW"}, {"haste", "FAST_DIGGING"}, {"mining_fatigue", "SLOW_DIGGING"},
            {"strength", "INCREASE_DAMAGE"}, {"jump_boost", "JUMP"}, {"nausea", "CONFUSION"},
            {"resistance", "DAMAGE_RESISTANCE"}, {"instant_health", "HEAL"}, {"instant_damage", "HARM"}};

    private static final Method TELEPORT_ASYNC = find(Entity.class, "teleportAsync", Location.class);
    private static final Method SET_KILLER = find(LivingEntity.class, "setKiller", Player.class);
    private static final Method QUIT_REASON = find(PlayerQuitEvent.class, "getReason");
    private static final Method KICK_CAUSE = find(PlayerKickEvent.class, "getCause");
    private static final Method STOPPING = find(Bukkit.class, "isStopping");

    private static final Method TOTEM_HAND = find(EntityResurrectEvent.class, "getHand");

    private Compat() {}

    private static Method find(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            return null; // not on this server
        }
    }

    private static Object call(Method method, Object target, Object... args) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target, args);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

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

    /** Sounds are addressed by key ("entity.blaze.shoot"), which never changed, unlike the enum. Format: "key volume pitch". */
    public static void sound(Player player, String spec) {
        if (spec == null || spec.trim().isEmpty()) {
            return;
        }
        String[] p = spec.trim().split("\\s+");
        player.playSound(player.getLocation(), p[0].toLowerCase(Locale.ROOT), number(p, 1, 1F), number(p, 2, 1F));
    }

    private static float number(String[] parts, int index, float def) {
        try {
            return parts.length > index ? Float.parseFloat(parts[index]) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static void actionBar(Player player, String text) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text));
    }

    public static void teleport(Entity entity, Location to) {
        if (TELEPORT_ASYNC == null || call(TELEPORT_ASYNC, entity, to) == null) {
            entity.teleport(to);
        }
    }

    @SuppressWarnings("deprecation")
    public static double maxHealth(LivingEntity entity) {
        return entity.getMaxHealth();
    }

    public static int ping(Player player) {
        try {
            return player.getPing();
        } catch (NoSuchMethodError e) {
            return 0; // early 1.16.5 builds
        }
    }

    /** @return false when the server has no way to do it (Spigot) */
    public static boolean setKiller(Player victim, Player killer) {
        if (SET_KILLER == null) {
            return false;
        }
        call(SET_KILLER, victim, killer);
        try {
            return killer.equals(victim.getKiller());
        } catch (RuntimeException e) {
            return false; // Folia: the killer is in another region
        }
    }

    /** DISCONNECTED, KICKED, TIMED_OUT, ERRONEOUS_STATE; empty on servers that do not tell. */
    public static String quitReason(PlayerQuitEvent event) {
        Object reason = call(QUIT_REASON, event);
        return reason == null ? "" : ((Enum<?>) reason).name();
    }

    public static String kickCause(PlayerKickEvent event) {
        Object cause = call(KICK_CAUSE, event);
        return cause == null ? "" : ((Enum<?>) cause).name();
    }

    public static boolean stopping() {
        return Boolean.TRUE.equals(call(STOPPING, null));
    }

    /** Game rules were renamed to snake_case in 1.21.11. */
    @SuppressWarnings("deprecation")
    public static boolean keepInventory(World world) {
        for (String name : new String[] {"keepInventory", "keep_inventory", "minecraft:keep_inventory"}) {
            try {
                String value = world.getGameRuleValue(name);
                if (value != null && !value.isEmpty()) {
                    return Boolean.parseBoolean(value);
                }
            } catch (RuntimeException ignored) {
                // unknown name on this version
            }
        }
        return false;
    }

    /** The item spent by the event, null when nothing was in the hands. The game looks at the main hand first. */
    public static ItemStack usedTotem(Player player, EntityResurrectEvent event) {
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();
        if (TOTEM_HAND != null) { // newer versions: any item can be a totem
            Object hand = call(TOTEM_HAND, event);
            return hand == EquipmentSlot.HAND ? main : hand == EquipmentSlot.OFF_HAND ? off : null;
        }
        return main.getType() == Material.TOTEM_OF_UNDYING ? main : off.getType() == Material.TOTEM_OF_UNDYING ? off : null;
    }

    public static CommandMap commandMap() {
        try {
            return (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** On hard difficulty a hurt zombie calls others for help. */
    public static void noReinforcements(LivingEntity zombie) {
        for (String name : new String[] {"ZOMBIE_SPAWN_REINFORCEMENTS", "SPAWN_REINFORCEMENTS"}) { // an enum before 1.21.3
            try {
                Class<?> type = Class.forName("org.bukkit.attribute.Attribute");
                Object value = LivingEntity.class.getMethod("getAttribute", type).invoke(zombie, type.getField(name).get(null));
                Class.forName("org.bukkit.attribute.AttributeInstance").getMethod("setBaseValue", double.class).invoke(value, 0D);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the other name
            }
        }
    }

    /** What an alias from commands.yml runs; the list is private in Bukkit. */
    public static List<String> aliasTargets(FormattedCommandAlias alias) {
        List<String> out = new ArrayList<>();
        try {
            java.lang.reflect.Field field = FormattedCommandAlias.class.getDeclaredField("formatStrings");
            field.setAccessible(true);
            out.addAll(Arrays.asList((String[]) field.get(alias)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            // another server: only the alias itself is checked then
        }
        return out;
    }

    public static boolean vanishes(ItemStack item) {
        return item.getEnchantmentLevel(Enchantment.VANISHING_CURSE) > 0;
    }
}
