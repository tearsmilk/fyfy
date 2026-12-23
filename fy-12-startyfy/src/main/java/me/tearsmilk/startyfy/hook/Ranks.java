package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/** Group, prefix and suffix of an online player from LuckPerms, else from Vault. Any thread. */
public final class Ranks {

    public final String group;
    public final String prefix;
    public final String suffix;

    private Ranks(String group, String prefix, String suffix) {
        this.group = group == null ? "" : group;
        this.prefix = prefix == null ? "" : prefix;
        this.suffix = suffix == null ? "" : suffix;
    }

    private static final Ranks NONE = new Ranks("", "", "");

    /** Never null; empty fields when no plugin knows. */
    public static Ranks of(Player p) {
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
                Object api = Class.forName("net.luckperms.api.LuckPermsProvider").getMethod("get").invoke(null);
                Object users = Class.forName("net.luckperms.api.LuckPerms").getMethod("getUserManager").invoke(api);
                Object user = Class.forName("net.luckperms.api.model.user.UserManager").getMethod("getUser", UUID.class).invoke(users, p.getUniqueId());
                if (user != null) {
                    Class<?> type = Class.forName("net.luckperms.api.model.user.User");
                    Object data = type.getMethod("getCachedData").invoke(user);
                    Object meta = Class.forName("net.luckperms.api.cacheddata.CachedDataManager").getMethod("getMetaData").invoke(data);
                    Class<?> m = Class.forName("net.luckperms.api.cacheddata.CachedMetaData");
                    return new Ranks((String) type.getMethod("getPrimaryGroup").invoke(user), (String) m.getMethod("getPrefix").invoke(meta),
                            (String) m.getMethod("getSuffix").invoke(meta));
                }
            }
            if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                Object perms = service("net.milkbowl.vault.permission.Permission");
                Object chat = service("net.milkbowl.vault.chat.Chat");
                boolean groups = perms != null && (Boolean) ask(perms, "hasGroupSupport", null);
                return new Ranks(groups ? (String) ask(perms, "getPrimaryGroup", p) : "", chat == null ? "" : (String) ask(chat, "getPlayerPrefix", p),
                        chat == null ? "" : (String) ask(chat, "getPlayerSuffix", p));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return NONE;
        }
        return NONE;
    }

    private static Object service(String type) throws ReflectiveOperationException {
        ClassLoader loader = Bukkit.getPluginManager().getPlugin("Vault").getClass().getClassLoader();
        return Bukkit.getServicesManager().load(Class.forName(type, true, loader));
    }

    private static Object ask(Object service, String name, Player p) throws ReflectiveOperationException {
        Method m = p == null ? service.getClass().getMethod(name) : service.getClass().getMethod(name, Player.class);
        m.setAccessible(true);
        return p == null ? m.invoke(service) : m.invoke(service, p);
    }
}
