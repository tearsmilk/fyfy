package me.tearsmilk.startyfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/** Group, prefix and suffix of an online player from LuckPerms, else Yumi, else Vault. Any thread. */
public final class Ranks {

    /** Who answered. */
    public enum Source { NONE, LUCKPERMS, YUMI, VAULT }

    public final String group;
    /** The name of the group for people: Yumi gives a coloured one, the others the id. */
    public final String title;
    public final String prefix;
    public final String suffix;
    /** Of the group, the more the higher in the list; 0 when unknown. */
    public final int weight;
    public final Source source;

    private Ranks(String group, String prefix, String suffix, Source source) {
        this(group, group, prefix, suffix, 0, source);
    }

    Ranks(String group, String title, String prefix, String suffix, int weight, Source source) {
        this.group = group == null ? "" : group;
        this.title = title == null || title.isEmpty() ? this.group : title;
        this.prefix = prefix == null ? "" : prefix;
        this.suffix = suffix == null ? "" : suffix;
        this.weight = weight;
        this.source = source;
    }

    private static final Ranks NONE = new Ranks("", "", "", Source.NONE);

    /** Never null; empty fields when no plugin knows. */
    public static Ranks of(Player p) {
        Ranks luck = luckPerms(p);
        if (luck != null) {
            return luck;
        }
        Ranks yumi = Yumi.of(p.getUniqueId());
        if (yumi != null) {
            return yumi;
        }
        Ranks vault = vault(p);
        return vault != null ? vault : NONE;
    }

    private static Ranks luckPerms(Player p) {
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
                            (String) m.getMethod("getSuffix").invoke(meta), Source.LUCKPERMS);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
        return null;
    }

    private static Ranks vault(Player p) {
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                Object perms = service("net.milkbowl.vault.permission.Permission");
                Object chat = service("net.milkbowl.vault.chat.Chat");
                boolean groups = perms != null && (Boolean) ask(perms, "hasGroupSupport", null);
                return new Ranks(groups ? (String) ask(perms, "getPrimaryGroup", p) : "", chat == null ? "" : (String) ask(chat, "getPlayerPrefix", p),
                        chat == null ? "" : (String) ask(chat, "getPlayerSuffix", p), Source.VAULT);
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
        return null;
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
