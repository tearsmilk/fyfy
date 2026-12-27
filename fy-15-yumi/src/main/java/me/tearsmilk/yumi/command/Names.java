package me.tearsmilk.yumi.command;

import me.tearsmilk.yumi.core.Service;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Who is meant by a name, also when he is away or has never been here. Never asks the internet. */
public final class Names {

    public static final class Who {
        public final UUID id;
        public final String name;
        /** He has never been here: on a server without licences his id follows from his name. */
        public final boolean fresh;

        Who(UUID id, String name, boolean fresh) {
            this.id = id;
            this.name = name;
            this.fresh = fresh;
        }
    }

    private Names() {}

    /** Null when nobody can know. */
    public static Who find(Service service, String text) {
        try {
            UUID id = text.length() == 36 ? UUID.fromString(text) : null;
            if (id != null) {
                Player p = Bukkit.getPlayer(id);
                String name = p != null ? p.getName() : service.person(id).name;
                return new Who(id, name.isEmpty() ? text : name, false);
            }
        } catch (IllegalArgumentException e) {
            // then it is a name
        }
        Player p = Bukkit.getPlayerExact(text);
        if (p != null) {
            return new Who(p.getUniqueId(), p.getName(), false);
        }
        if (!text.matches("[^\\s;=@/]{1,32}")) {
            return null;
        }
        UUID licence = starty("licenceOf", String.class, text);
        if (licence != null) {
            return new Who(licence, text, false);
        }
        UUID known = service.find(text);
        if (known != null) {
            return new Who(known, service.person(known).name.isEmpty() ? text : service.person(known).name, false);
        }
        OfflinePlayer cached = cached(text);
        if (cached != null) {
            UUID now = starty("current", UUID.class, cached.getUniqueId());
            return new Who(now == null ? cached.getUniqueId() : now, cached.getName() == null ? text : cached.getName(), false);
        }
        if (Bukkit.getOnlineMode() || proxy()) {
            return null;
        }
        return new Who(UUID.nameUUIDFromBytes(("OfflinePlayer:" + text).getBytes(StandardCharsets.UTF_8)), text, true);
    }

    /** Behind a proxy the ids come from there, also in offline mode. */
    private static boolean proxy() {
        try {
            return Bukkit.spigot().getConfig().getBoolean("settings.bungeecord", false);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static OfflinePlayer cached(String name) {
        try {
            return (OfflinePlayer) Bukkit.class.getMethod("getOfflinePlayerIfCached", String.class).invoke(null, name); // Paper
        } catch (ReflectiveOperationException e) {
            for (OfflinePlayer p : Bukkit.getOfflinePlayers()) {
                if (name.equalsIgnoreCase(p.getName())) {
                    return p;
                }
            }
            return null;
        }
    }

    private static UUID starty(String method, Class<?> type, Object arg) {
        Plugin owner = Bukkit.getPluginManager().getPlugin("StartyFy");
        if (owner == null || !owner.isEnabled()) {
            return null;
        }
        try {
            Method m = Class.forName("me.tearsmilk.startyfy.api.StartyApi", true, owner.getClass().getClassLoader()).getMethod(method, type);
            return (UUID) m.invoke(null, arg);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null; // an older one
        }
    }
}
