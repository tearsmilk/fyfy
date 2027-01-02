package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.StartyFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.function.Consumer;

/** Events that came after 1.16.5, found by name. */
final class LateEvents {

    private LateEvents() {}

    static void register(Consumer<Listener> listen, ClaimsModule claims, StartyFyPlugin plugin) {
        Listener l = new Listener() {};
        listen.accept(l);
        // copper golems carry things from chest to chest
        on(plugin, l, "io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent", (event, type) -> {
            Entity golem = (Entity) type.getMethod("getEntity").invoke(event);
            Block chest = (Block) type.getMethod("getBlock").invoke(event);
            org.bukkit.Location at = golem.getLocation();
            if (!claims.index().mayReach(chest.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), chest.getX(), chest.getY(), chest.getZ())) {
                type.getMethod("setAllowed", boolean.class).invoke(event, false);
            }
        });
        // a boat or an animal used as a seat without a click on it
        for (String name : new String[] {"org.bukkit.event.entity.EntityMountEvent", "org.spigotmc.event.entity.EntityMountEvent"}) {
            if (on(plugin, l, name, (event, type) -> {
                Object who = type.getMethod("getEntity").invoke(event);
                Entity on = (Entity) type.getMethod("getMount").invoke(event);
                if (who instanceof org.bukkit.entity.Player && on instanceof org.bukkit.entity.LivingEntity) {
                    Flag f = Touch.click(on, (org.bukkit.entity.Player) who);
                    if (f != null && !claims.may((org.bukkit.entity.Player) who, f, on.getLocation())) {
                        ((Cancellable) event).setCancelled(true);
                    }
                }
            })) {
                break;
            }
        }
    }

    private interface Code {
        void run(Event event, Class<?> type) throws ReflectiveOperationException;
    }

    private static boolean on(StartyFyPlugin plugin, Listener l, String name, Code code) {
        Class<? extends Event> type;
        try {
            type = Class.forName(name).asSubclass(Event.class);
        } catch (ClassNotFoundException e) {
            return false;
        }
        Bukkit.getPluginManager().registerEvent(type, l, EventPriority.LOW, (x, event) -> {
            if (type.isInstance(event)) {
                try {
                    code.run(event, type);
                } catch (ReflectiveOperationException e) {
                    plugin.trouble(name, e);
                }
            }
        }, plugin, true);
        return true;
    }
}
