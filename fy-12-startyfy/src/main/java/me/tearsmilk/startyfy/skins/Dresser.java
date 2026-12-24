package me.tearsmilk.startyfy.skins;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collection;

/** Puts a skin on a player: with the profile API of Paper, elsewhere in the profile itself by reflection. */
final class Dresser {

    private final StartyFyPlugin plugin;
    private Method get;
    private Method set;
    private Method put;
    private Method remove;
    private Constructor<?> property;
    private Method eventGet;
    private Method eventSet;

    Dresser(StartyFyPlugin plugin) {
        this.plugin = plugin;
        try {
            Class<?> profile = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            Class<?> prop = Class.forName("com.destroystokyo.paper.profile.ProfileProperty");
            property = prop.getConstructor(String.class, String.class, String.class);
            put = profile.getMethod("setProperty", prop);
            remove = profile.getMethod("removeProperty", String.class);
            get = Player.class.getMethod("getPlayerProfile");
            set = Player.class.getMethod("setPlayerProfile", profile);
            eventGet = AsyncPlayerPreLoginEvent.class.getMethod("getPlayerProfile");
            eventSet = AsyncPlayerPreLoginEvent.class.getMethod("setPlayerProfile", profile);
        } catch (ReflectiveOperationException e) {
            get = null;
        }
    }

    boolean paper() {
        return get != null;
    }

    /** The picture that the login has given him, or null. */
    Skin worn(AsyncPlayerPreLoginEvent event) {
        try {
            return get == null ? null : read((Iterable<?>) list(eventGet.invoke(event)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("Skin of " + event.getName(), e);
            return null;
        }
    }

    /** The picture he wears now, or null. */
    Skin worn(Player p) {
        try {
            if (get != null) {
                return read((Iterable<?>) list(get.invoke(p)));
            }
            Object profile = p.getClass().getMethod("getProfile").invoke(p);
            Object map = profile.getClass().getMethod("getProperties").invoke(profile);
            return read(cast(map.getClass().getMethod("get", Object.class).invoke(map, "textures")));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.trouble("Skin of " + p.getName(), e);
            return null;
        }
    }

    private static Object list(Object profile) throws ReflectiveOperationException {
        return Class.forName("com.destroystokyo.paper.profile.PlayerProfile").getMethod("getProperties").invoke(profile);
    }

    private static Skin read(Iterable<?> properties) throws ReflectiveOperationException {
        for (Object o : properties) {
            String signature = field(o, "getSignature", "signature");
            if ("textures".equals(field(o, "getName", "name")) && signature != null) {
                return new Skin(field(o, "getValue", "value"), signature);
            }
        }
        return null;
    }

    /** New versions of the profile library have records. */
    private static String field(Object o, String old, String now) throws ReflectiveOperationException {
        try {
            return (String) o.getClass().getMethod(old).invoke(o);
        } catch (NoSuchMethodException e) {
            return (String) o.getClass().getMethod(now).invoke(o);
        }
    }

    /** Before the join: everybody sees it from the first moment. False = it has to be done after the join. */
    boolean before(AsyncPlayerPreLoginEvent event, Skin skin) {
        if (get == null) {
            return false;
        }
        try {
            Object profile = eventGet.invoke(event);
            put.invoke(profile, property.newInstance("textures", skin.value, skin.signature));
            eventSet.invoke(event, profile);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("Skin before the join", e);
            return false;
        }
    }

    /** On the thread of the player. He and the others see it at once (on plain Spigot he himself after the next join). */
    boolean dress(Player p, Skin skin) {
        try {
            if (get != null) {
                Object profile = get.invoke(p);
                if (skin == null) {
                    remove.invoke(profile, "textures");
                } else {
                    put.invoke(profile, property.newInstance("textures", skin.value, skin.signature));
                }
                set.invoke(p, profile);
                return true;
            }
            Object profile = p.getClass().getMethod("getProfile").invoke(p);
            Object map = profile.getClass().getMethod("getProperties").invoke(profile);
            map.getClass().getMethod("removeAll", Object.class).invoke(map, "textures");
            if (skin != null) {
                Class<?> prop = Class.forName("com.mojang.authlib.properties.Property", true, profile.getClass().getClassLoader());
                Object made = prop.getConstructor(String.class, String.class, String.class).newInstance("textures", skin.value, skin.signature);
                Collection<Object> list = cast(map.getClass().getMethod("get", Object.class).invoke(map, "textures"));
                list.add(made);
            }
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o != p && o.canSee(p)) {
                    o.hidePlayer(plugin, p);
                    o.showPlayer(plugin, p);
                }
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.trouble("Skin of " + p.getName(), e);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Collection<Object> cast(Object o) {
        return (Collection<Object>) o;
    }
}
