package me.tearsmilk.yumi.access;

import me.tearsmilk.yumi.YumiPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Lets the server ask us for the permissions of a player. The server keeps them in an object inside of the player; it is
 * replaced by ours. Where that is not possible (another server, another plugin) the permissions are handed over one by
 * one as an attachment: then a star only covers what is registered.
 */
public final class Access {

    private final YumiPlugin plugin;
    private final Map<UUID, List<PermissionAttachment>> attached = new ConcurrentHashMap<>();
    private boolean told;

    public Access(YumiPlugin plugin) {
        this.plugin = plugin;
    }

    private static Field field(Class<?> type, String name, Class<?> of) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name) && of.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        throw new NoSuchFieldException(name);
    }

    /** What other plugins have given him goes along. */
    @SuppressWarnings("unchecked")
    private static void replace(Field at, Player p, PermissibleBase old, PermissibleBase next) throws ReflectiveOperationException {
        Field list = field(PermissibleBase.class, "attachments", List.class);
        ((List<PermissionAttachment>) list.get(next)).addAll((List<PermissionAttachment>) list.get(old));
        old.clearPermissions();
        at.set(p, next);
        next.recalculatePermissions();
    }

    /** On the thread of the player. */
    public void enter(Player p) {
        if (plugin.getConfig().getBoolean("direct-permissions", true)) {
            try {
                Field at = field(p.getClass(), "perm", PermissibleBase.class);
                PermissibleBase old = (PermissibleBase) at.get(p);
                if (!(old instanceof OwnPermissible)) {
                    replace(at, p, old, new OwnPermissible(p, plugin.service()));
                }
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                if (!told) {
                    told = true;
                    plugin.getLogger().log(Level.WARNING, "This server does not let the plugin answer for permissions itself. They are handed over one by one, and * covers only what plugins have registered", e);
                }
            }
        }
        attach(p);
    }

    private void attach(Player p) {
        detach(p);
        Map<String, Boolean> all = plugin.service().rights(p.getUniqueId()).named();
        for (Permission one : Bukkit.getPluginManager().getPermissions()) {
            String name = one.getName().toLowerCase(Locale.ROOT);
            Boolean says = plugin.service().permission(p.getUniqueId(), name);
            if (says != null) {
                all.put(name, says);
            }
        }
        // the server lets the children of a permission win over what is written by itself, unless that comes in a later attachment
        PermissionAttachment first = p.addAttachment(plugin);
        PermissionAttachment last = p.addAttachment(plugin);
        attached.put(p.getUniqueId(), Arrays.asList(first, last));
        all.forEach((n, v) -> {
            Permission known = Bukkit.getPluginManager().getPermission(n);
            (known != null && !known.getChildren().isEmpty() ? first : last).setPermission(n, v);
        });
    }

    private void detach(Player p) {
        List<PermissionAttachment> old = attached.remove(p.getUniqueId());
        if (old != null) {
            old.forEach(PermissionAttachment::remove);
        }
    }

    /** Something of his is different. On his thread. */
    public void refresh(Player p) {
        if (attached.containsKey(p.getUniqueId())) {
            attach(p);
        } else {
            p.recalculatePermissions();
        }
        p.updateCommands();
    }

    public void leave(Player p) {
        attached.remove(p.getUniqueId());
    }

    /** The plugin is switched off: the server answers itself again. */
    public void restore(Player p) {
        detach(p);
        try {
            Field at = field(p.getClass(), "perm", PermissibleBase.class);
            PermissibleBase old = (PermissibleBase) at.get(p);
            if (old instanceof OwnPermissible) {
                replace(at, p, old, new PermissibleBase(p));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "The permissions of " + p.getName() + " could not be given back to the server", e);
        }
    }
}
