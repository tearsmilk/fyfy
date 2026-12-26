package me.tearsmilk.startyfy.motd;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Whether somebody who is only knocking has a permission. He is not a player yet, so the plugin with the permissions is asked. */
final class Pass {

    private Pass() {}

    /** It may take a moment: only on the thread of a login. */
    static boolean has(UUID id, String permission) {
        OfflinePlayer who = Bukkit.getOfflinePlayer(id);
        if (who.isOp()) {
            return true;
        }
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
                Object api = Class.forName("net.luckperms.api.LuckPermsProvider").getMethod("get").invoke(null);
                Object users = Class.forName("net.luckperms.api.LuckPerms").getMethod("getUserManager").invoke(api);
                Future<?> loading = (Future<?>) Class.forName("net.luckperms.api.model.user.UserManager").getMethod("loadUser", UUID.class).invoke(users, id);
                Object user = loading.get(5, TimeUnit.SECONDS);
                Object data = Class.forName("net.luckperms.api.model.PermissionHolder").getMethod("getCachedData").invoke(user);
                Object all = Class.forName("net.luckperms.api.cacheddata.CachedDataManager").getMethod("getPermissionData").invoke(data);
                Object answer = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData").getMethod("checkPermission", String.class).invoke(all, permission);
                return (Boolean) Class.forName("net.luckperms.api.util.Tristate").getMethod("asBoolean").invoke(answer);
            }
            if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                ClassLoader loader = Bukkit.getPluginManager().getPlugin("Vault").getClass().getClassLoader();
                Class<?> type = Class.forName("net.milkbowl.vault.permission.Permission", true, loader);
                Object service = Bukkit.getServicesManager().load(type);
                return service != null && (Boolean) type.getMethod("playerHas", String.class, OfflinePlayer.class, String.class).invoke(service, null, who, permission);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError e) {
            return false; // nobody gets in by an error
        }
        return false;
    }
}
