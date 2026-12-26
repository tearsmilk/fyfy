package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.RainFyPlugin;
import me.tearsmilk.rainfy.api.ActionArgs;
import me.tearsmilk.rainfy.api.RainContext;
import me.tearsmilk.rainfy.core.PlayerTracker;
import me.tearsmilk.rainfy.core.Protection;
import me.tearsmilk.rainfy.hook.WorldGuardHook;
import me.tearsmilk.rainfy.util.Ranges;
import me.tearsmilk.rainfy.zone.Zone;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.ToDoubleFunction;

/** Built-in conditions for "if". */
public final class CoreConditions {

    private CoreConditions() {}

    public static void register(RainFyPlugin plugin, ActionRegistry r) {
        r.condition("permission", (c, args) -> c.player() != null && c.player().hasPermission(args.str(c, 0, "node", "")));
        r.condition("world", (c, args) -> {
            Location at = c.location();
            return at != null && at.getWorld() != null && listed(args, c, at.getWorld().getName());
        });
        // WorldGuard regions and zones of zones.yml
        r.condition("region", (c, args) -> {
            Location at = c.location();
            if (at == null) {
                return false;
            }
            for (String id : args.str(c, 0, "id", "").toLowerCase(Locale.ROOT).split(",")) {
                Zone zone = plugin.zones().get(id);
                if (zone != null ? zone.contains(at) : WorldGuardHook.contains(id, at)) {
                    return true;
                }
            }
            return false;
        });
        r.condition("health", number(Player::getHealth));
        r.condition("food", number(Player::getFoodLevel));
        r.condition("level", number(Player::getLevel));
        r.condition("y", number(p -> p.getLocation().getY()));
        r.condition("score", (c, args) -> c.player() != null && test(c, args, c.rain().score(c.player().getUniqueId())));
        r.condition("value", (c, args) -> test(c, args, c.value()));
        r.condition("players", (c, args) -> test(c, args, c.rain().players().size()));
        r.condition("time-left", (c, args) -> test(c, args, c.rain().secondsLeft()));
        // placeholder %some_value% >= 5
        r.condition("placeholder", (c, args) -> ActionArgs.compare(args.str(c, 0, "left", ""), args.str(c, 1, "operator", "=="),
                args.str(c, 2, "right", "")));
        r.condition("chance", (c, args) -> ThreadLocalRandom.current().nextDouble() * 100 < args.num(c, 0, "percent", 50));
        r.condition("wet", (c, args) -> cover(plugin, c) == PlayerTracker.Cover.NONE);
        r.condition("sheltered", (c, args) -> cover(plugin, c) != null && cover(plugin, c) != PlayerTracker.Cover.NONE);
        r.condition("roof", (c, args) -> cover(plugin, c) == PlayerTracker.Cover.ROOF);
        r.condition("umbrella", (c, args) -> cover(plugin, c) == PlayerTracker.Cover.ITEM);
        r.condition("helmet", (c, args) -> c.player() != null && c.player().getInventory().getHelmet() != null
                && c.player().getInventory().getHelmet().getType() != Material.AIR);
        r.condition("holding", (c, args) -> c.player() != null
                && (Protection.matches(plugin, c.player().getInventory().getItemInMainHand(), args.str(c, 0, "item", ""))
                || Protection.matches(plugin, c.player().getInventory().getItemInOffHand(), args.str(c, 0, "item", ""))));
        r.condition("gamemode", (c, args) -> c.player() != null && listed(args, c, c.player().getGameMode().name()));
        r.condition("sneaking", (c, args) -> c.player() != null && c.player().isSneaking());
        r.condition("on-ground", (c, args) -> c.player() != null && ((org.bukkit.entity.Entity) c.player()).isOnGround());
        r.condition("drop", (c, args) -> c.drop() != null && listed(args, c, c.drop().type()));
        r.condition("rain-mob", (c, args) -> c.entity() != null && plugin.drops().ours(c.entity()));
        r.condition("mob", (c, args) -> c.entity() != null && listed(args, c, c.entity().getType().name()));
        r.condition("zone", (c, args) -> listed(args, c, c.rain().zone()));
    }

    private static PlayerTracker.Cover cover(RainFyPlugin plugin, RainContext c) {
        PlayerTracker.State s = c.player() == null ? null : plugin.tracker().state(c.player());
        return s == null || s.rain() == null ? null : s.cover();
    }

    /** "a,b c" */
    private static boolean listed(ActionArgs args, RainContext c, String value) {
        for (String name : args.text(c).split("[,\\s]+")) {
            if (name.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    private static me.tearsmilk.rainfy.api.RainCondition number(ToDoubleFunction<Player> what) {
        return (c, args) -> c.player() != null && test(c, args, what.applyAsDouble(c.player()));
    }

    /** "< 10", ">= 5", or just "5" for equality. */
    private static boolean test(RainContext c, ActionArgs args, double left) {
        String first = args.str(c, 0, "operator", "==");
        boolean operator = ActionArgs.isOperator(first);
        return ActionArgs.compare(Ranges.show(left), operator ? first : "==", operator ? args.str(c, 1, "value", "0") : first);
    }
}
