package me.tearsmilk.totemsfy.totem;

import me.tearsmilk.totemsfy.TotemsFyPlugin;
import me.tearsmilk.totemsfy.hook.Hooks;
import me.tearsmilk.totemsfy.util.Colors;
import me.tearsmilk.totemsfy.util.Compat;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/** Picks the totem in a player's hands, spends charges and runs the abilities. */
public final class TotemService {

    private final TotemsFyPlugin plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    public TotemService(TotemsFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Whether this totem may save the player right now. */
    public boolean usable(Player player, Totem totem) {
        return totem != null && player.hasPermission("totemsfy.use")
                && !plugin.getConfig().getStringList("disabled-worlds").contains(player.getWorld().getName())
                && cooldownLeft(player, totem) <= 0;
    }

    public boolean handAllowed(boolean main) {
        String hand = plugin.getConfig().getString("trigger-hand", "any");
        return main ? !hand.equalsIgnoreCase("offhand") : !hand.equalsIgnoreCase("mainhand");
    }

    public long cooldownLeft(Player player, Totem totem) {
        Long until = cooldowns.getOrDefault(player.getUniqueId(), java.util.Collections.emptyMap()).get(totem.id);
        return until == null ? 0L : Math.max(0L, (until - System.currentTimeMillis() + 999L) / 1000L);
    }

    /** Spend one charge of the totem in the given hand. @return charges left */
    public int spend(Player player, Totem totem, boolean mainHand) {
        PlayerInventory inv = player.getInventory();
        ItemStack stack = mainHand ? inv.getItemInMainHand() : inv.getItemInOffHand();
        int charges = plugin.items().charges(stack);
        boolean free = ThreadLocalRandom.current().nextDouble(100D) < totem.freeChargeChance;
        int left = free ? charges : charges - 1;
        ItemStack next = left > 0 ? plugin.items().withCharges(stack, totem, left) : new ItemStack(Material.AIR);
        if (stack.getAmount() > 1) { // only possible with items cloned in creative
            ItemStack rest = stack.clone();
            rest.setAmount(stack.getAmount() - 1);
            if (left > 0) {
                ItemStack used = next;
                for (ItemStack drop : inv.addItem(used).values()) {
                    player.getWorld().dropItem(player.getLocation(), drop);
                }
            }
            next = rest;
        }
        set(inv, mainHand, next);
        if (totem.cooldownSeconds > 0) {
            cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>())
                    .put(totem.id, System.currentTimeMillis() + (long) (totem.cooldownSeconds * 1000));
        }
        if (free) {
            plugin.messages().send(player, "use.lucky");
        }
        return left;
    }

    public static void set(PlayerInventory inv, boolean mainHand, ItemStack item) {
        if (mainHand) {
            inv.setItemInMainHand(item);
        } else {
            inv.setItemInOffHand(item);
        }
    }

    /**
     * Runs one tick after the rescue: the server first restores one heart, clears
     * effects and adds the vanilla ones.
     */
    public void activateLater(Player player, Totem totem, LivingEntity attacker, int left) {
        plugin.sched().entityLater(player, () -> {
            if (player.isOnline() && !player.isDead()) {
                activate(player, totem, attacker, left);
            }
        }, 1L);
    }

    private void activate(Player player, Totem totem, LivingEntity attacker, int left) {
        if (!totem.vanillaEffects) {
            for (PotionEffect e : player.getActivePotionEffects()) {
                player.removePotionEffect(e.getType());
            }
        }
        Location at = player.getLocation();
        Compat.sound(at, totem.sound, 1f, totem.pitch);
        if (totem.particleCount > 0) {
            Compat.spawn(at.getWorld(), Compat.particle(totem.particle), at.clone().add(0, 1, 0), totem.particleCount, 0.7, 0.15,
                    Colors.rgb(totem.color));
        }
        LivingEntity near = attacker != null && !attacker.isDead() && attacker.getWorld().equals(at.getWorld())
                && plugin.sched().owns(attacker.getLocation()) ? attacker : null;
        for (Totem.Ability ability : totem.abilities) {
            Abilities.Context c = new Abilities.Context(player, totem, near);
            c.p = ability.params;
            try {
                ability.action.run(c);
            } catch (RuntimeException e) { // one broken ability must not stop the others
                plugin.getLogger().log(Level.WARNING, "Totem " + totem.id + ": ability " + ability.type + " failed", e);
            }
        }
        screen(player, totem.screen);
        String text = plugin.messages().get(left > 0 ? "use.actionbar" : "use.actionbar-last",
                "totem", plugin.items().displayName(totem), "charges", String.valueOf(left), "max", String.valueOf(totem.charges));
        if (!text.isEmpty()) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text));
        }
    }

    /** Shows the glyph a resource pack or core shader reacts to. */
    public void screen(Player player, Totem.Screen s) {
        if (!s.enabled) {
            return;
        }
        String glyph = Hooks.glyphs(s.glyph);
        if (glyph.isEmpty()) {
            return;
        }
        if (s.channel.equals("actionbar")) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(colored(s, glyph)));
            return;
        }
        boolean sub = s.channel.equals("subtitle");
        if (!s.font.isEmpty() && Hooks.fontTitle(player, sub ? "" : glyph, sub ? glyph : "", s.font, s.color,
                s.fadeIn, s.stay, s.fadeOut)) {
            return;
        }
        String text = colored(s, glyph);
        player.sendTitle(sub ? " " : text, sub ? text : "", s.fadeIn, s.stay, s.fadeOut);
    }

    private static String colored(Totem.Screen s, String glyph) {
        return Colors.parse("<" + s.color + ">" + glyph);
    }

    /** The player has a new id: his cooldowns go with him. */
    public boolean move(UUID from, UUID to) {
        Map<String, Long> old = cooldowns.remove(from);
        if (old != null) {
            old.forEach((id, until) -> cooldowns.computeIfAbsent(to, k -> new ConcurrentHashMap<>()).merge(id, until, Math::max));
        }
        return old != null;
    }

    public void forget(UUID id) {
        Map<String, Long> map = cooldowns.get(id);
        if (map != null) {
            map.values().removeIf(until -> until < System.currentTimeMillis());
            if (map.isEmpty()) {
                cooldowns.remove(id);
            }
        }
    }
}
