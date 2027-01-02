package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.EndReason;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.core.ActiveRain;
import me.tearsmilk.rainfy.core.Protection;
import me.tearsmilk.rainfy.economy.Economy;
import me.tearsmilk.rainfy.util.Colors;
import me.tearsmilk.rainfy.util.Compat;
import me.tearsmilk.rainfy.util.ItemSpec;
import me.tearsmilk.rainfy.util.Messages;
import me.tearsmilk.rainfy.util.Ranges;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.WeatherType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Built-in actions of the core. More of them are in {@link MoreActions}. */
public final class CoreActions {

    private final RainFyPlugin plugin;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    private CoreActions(RainFyPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(RainFyPlugin plugin, ActionRegistry r) {
        CoreActions a = new CoreActions(plugin);

        // body
        r.action("potion", ActionKind.PLAYER, a::potion, args -> known(args, 0, "type", "effect", v -> Compat.effect(v) != null));
        r.action("clear-potion", ActionKind.PLAYER, a::clearPotion, args -> !args.has(0, "type") ? null
                : known(args, 0, "type", "effect", v -> v.equalsIgnoreCase("all") || Compat.effect(v) != null));
        r.action("damage", ActionKind.PLAYER, (c, args) -> c.player().damage(Math.max(0, args.num(c, 0, "amount", 1))), number("amount"));
        r.action("heal", ActionKind.PLAYER, (c, args) -> {
            Player p = c.player();
            if (!p.isDead()) {
                p.setHealth(Math.max(0, Math.min(Compat.maxHealth(p), p.getHealth() + args.num(c, 0, "amount", 1))));
            }
        }, number("amount"));
        r.action("feed", ActionKind.PLAYER, (c, args) -> c.player().setFoodLevel(
                Math.max(0, Math.min(20, c.player().getFoodLevel() + args.integer(c, 0, "amount", 1)))), number("amount"));
        r.action("ignite", ActionKind.PLAYER, (c, args) -> c.player().setFireTicks(args.ticks(c, 0, "time", 60)));
        r.action("extinguish", ActionKind.PLAYER, (c, args) -> c.player().setFireTicks(0));
        r.action("launch", ActionKind.PLAYER, (c, args) -> {
            Vector forward = c.player().getLocation().getDirection().setY(0);
            double f = args.num(c, 1, "forward", 0);
            Vector v = f == 0 || forward.lengthSquared() == 0 ? new Vector() : forward.normalize().multiply(f);
            c.player().setVelocity(v.setY(args.num(c, 0, "up", 1)));
        });
        r.action("wear", ActionKind.PLAYER, (c, args) -> {
            int points = args.integer(c, 0, "points", 1);
            String slot = args.str(c, 1, "slot", "armor").toUpperCase(Locale.ROOT);
            if (slot.equals("ARMOR")) {
                Protection.wearArmor(c.player(), points);
            } else {
                Protection.wear(c.player(), EquipmentSlot.valueOf(slot), points);
            }
        }, args -> args.written(1, "slot") == null || args.written(1, "slot").matches("(?i)armor|head|chest|legs|feet|hand|off_hand") ? null
                : "unknown slot '" + args.written(1, "slot") + "'");

        // rewards
        r.action("money", ActionKind.PLAYER, (c, args) -> a.money(c, args.num(c, 0, "amount", 1),
                args.str(c, 1, "currency", c.rain() instanceof ActiveRain ? ((ActiveRain) c.rain()).rain().currency : "default")), number("amount"));
        r.action("points", ActionKind.PLAYER, (c, args) -> a.money(c, args.num(c, 0, "amount", 1), "playerpoints"), number("amount"));
        r.action("xp", ActionKind.PLAYER, (c, args) -> c.player().giveExp(args.integer(c, 0, "amount", 1)), number("amount"));
        r.action("item", ActionKind.PLAYER, a::item, args -> {
            String id = args.conf().raw("item") instanceof java.util.Map ? null : args.written(0, "item");
            return id == null || id.indexOf('{') >= 0 || new ItemSpec(me.tearsmilk.rainfy.util.Conf.EMPTY, id).valid() ? null : "unknown item '" + id + "'";
        });
        r.action("score", ActionKind.PLAYER, (c, args) -> c.rain().addScore(c.player().getUniqueId(), args.integer(c, 0, "amount", 1)));

        // texts
        r.action("message", ActionKind.PLAYER, (c, args) -> c.player().sendMessage(Messages.format(null, args.text(c))));
        r.action("broadcast", ActionKind.SERVER, (c, args) -> {
            String text = Messages.format(null, args.text(c));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(text);
            }
        });
        r.action("actionbar", ActionKind.PLAYER, (c, args) -> c.player().spigot().sendMessage(ChatMessageType.ACTION_BAR,
                TextComponent.fromLegacyText(Messages.format(null, args.text(c)))));
        r.action("title", ActionKind.PLAYER, (c, args) -> c.player().sendTitle(
                Messages.format(null, args.str(c, 0, "title", "")), Messages.format(null, args.str(c, 1, "subtitle", "")),
                args.ticks(c, -1, "in", 10), args.ticks(c, -1, "stay", 40), args.ticks(c, -1, "out", 10)));

        // commands
        r.action("command", ActionKind.SERVER, (c, args) -> {
            String line = args.text(c).replaceFirst("^/", "");
            plugin.sched().runGlobal(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line));
        });
        r.action("player-command", ActionKind.PLAYER, (c, args) -> c.player().performCommand(args.text(c).replaceFirst("^/", "")));

        // looks
        r.action("sound", ActionKind.PLACE, (c, args) -> {
            String key = args.str(c, 0, "sound", "");
            float volume = (float) args.num(c, 1, "volume", 1);
            float pitch = (float) args.num(c, 2, "pitch", 1);
            if (c.placed()) {
                Compat.sound(c.location(), key, volume, pitch);
            } else {
                Compat.sound(c.player(), c.location(), key, volume, pitch);
            }
        });
        r.action("particles", ActionKind.PLACE, (c, args) -> {
            Location at = c.location().add(0, args.num(c, -1, "up", c.placed() ? 0.2 : 1), 0);
            Compat.spawn(null, Compat.particle(args.str(c, 0, "type", "dust")), at, args.integer(c, 1, "count", 10),
                    args.num(c, 2, "spread", 0.4), args.num(c, -1, "speed", 0), Colors.rgb(args.str(c, 3, "color", "#FFFFFF")));
        }, args -> known(args, 0, "type", "particle", v -> Compat.particle(v) != null));
        r.action("lightning", ActionKind.PLACE, (c, args) -> c.location().getWorld().strikeLightningEffect(c.location()));
        r.action("weather", ActionKind.PLAYER, (c, args) -> plugin.tracker().weather(c.player(),
                args.str(c, 0, "type", "rain").equalsIgnoreCase("clear") ? WeatherType.CLEAR : WeatherType.DOWNFALL));
        r.action("time", ActionKind.PLAYER, (c, args) -> {
            String t = args.str(c, 0, "time", "18000");
            plugin.tracker().time(c.player(), t.equalsIgnoreCase("day") ? 6000 : t.equalsIgnoreCase("night") ? 18000 : (long) Ranges.roll(t, 18000));
        });

        // the rain itself
        r.action("remove-drop", ActionKind.SERVER, (c, args) -> {
            if (c.drop() != null) {
                c.drop().remove();
            }
        });
        r.action("stop", ActionKind.SERVER, (c, args) -> {
            if (c.rain() instanceof ActiveRain) {
                plugin.sched().runGlobal(() -> plugin.service().stop((ActiveRain) c.rain(), EndReason.STOPPED));
            }
        });
    }

    /** A check that the argument is there and known; values with placeholders are only known later. */
    static String known(ActionArgs args, int index, String name, String what, java.util.function.Predicate<String> test) {
        String v = args.written(index, name);
        return v == null ? "no " + what + " given" : v.indexOf('{') >= 0 || test.test(v) ? null : "unknown " + what + " '" + v + "'";
    }

    static java.util.function.Function<ActionArgs, String> number(String name) {
        return args -> {
            String v = args.written(0, name);
            return v == null || v.indexOf('{') >= 0 || v.indexOf('%') >= 0 || Ranges.valid(v) ? null : "'" + v + "' is not a number";
        };
    }

    private void potion(RainContext c, ActionArgs args) {
        PotionEffectType type = Compat.effect(args.str(c, 0, "type", ""));
        if (type != null && !c.player().isDead()) {
            boolean show = args.flag(c, "particles", true);
            c.player().addPotionEffect(new PotionEffect(type, Math.max(1, args.ticks(c, 2, "time", 200)),
                    Math.max(0, args.integer(c, 1, "level", 1) - 1), args.flag(c, "ambient", true), show, args.flag(c, "icon", true)));
        }
    }

    private void clearPotion(RainContext c, ActionArgs args) {
        String name = args.str(c, 0, "type", "all");
        if (!name.equalsIgnoreCase("all")) {
            c.player().removePotionEffect(Compat.effect(name));
            return;
        }
        for (PotionEffect e : c.player().getActivePotionEffects()) {
            c.player().removePotionEffect(e.getType());
        }
    }

    /** Adds {money}: the paid sum as text. A negative amount is taken away as far as the balance allows. */
    private void money(RainContext c, double amount, String currency) {
        Economy economy = plugin.economy().resolve(currency);
        if (economy == null) {
            if (reported.add(currency)) {
                plugin.getLogger().warning("Rain " + c.rain().id() + ": currency '" + currency + "' is not available, players get no money");
            }
            c.var("money", "0");
            return;
        }
        boolean done;
        if (amount < 0) {
            amount = -Math.min(-amount, economy.balance(c.player()));
            done = amount != 0 && economy.withdraw(c.player(), -amount);
        } else {
            done = economy.deposit(c.player(), amount);
        }
        if (!done && amount > 0 && reported.add(economy.id() + " failed")) {
            plugin.getLogger().warning("Economy " + economy.id() + " refused to pay " + amount + " to " + c.player().getName());
        }
        c.var("money", plugin.economy().money(economy, done ? economy.whole() ? Math.floor(amount) : amount : 0));
    }

    private void item(RainContext c, ActionArgs args) {
        Object node = args.conf().raw("item");
        ItemSpec spec = node instanceof java.util.Map ? ItemSpec.of(node, "STONE")
                : new ItemSpec(args.conf(), args.str(c, 0, "item", "STONE"));
        ItemStack stack = spec.create(c::fill);
        if (args.has(1, "amount")) {
            stack.setAmount(Math.max(1, Math.min(stack.getMaxStackSize(), args.integer(c, 1, "amount", 1))));
        }
        for (ItemStack left : c.player().getInventory().addItem(stack).values()) {
            c.player().getWorld().dropItemNaturally(c.player().getLocation(), left);
        }
    }
}
