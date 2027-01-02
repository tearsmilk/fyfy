package me.tearsmilk.yumi.access;

import me.tearsmilk.yumi.core.Rights;
import me.tearsmilk.yumi.core.Service;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Asks the groups first. What they say nothing about is answered by the server as always: attachments of other plugins, defaults, op. */
final class OwnPermissible extends PermissibleBase {

    private final Permissible player;
    private final UUID id;
    /** Null while the class above is being made. */
    private final Service service;
    /** So that Bukkit.broadcast with a permission finds him. */
    private final Set<String> subscribed = new HashSet<>();

    OwnPermissible(Player player, Service service) {
        super(player);
        this.player = player;
        this.id = player.getUniqueId();
        this.service = service;
    }

    @Override
    public boolean hasPermission(String node) {
        Boolean says = node == null ? null : service.rights(id).check(node.toLowerCase(Locale.ROOT));
        return says == null ? super.hasPermission(node) : says;
    }

    @Override
    public boolean hasPermission(Permission node) {
        Boolean says = node == null ? null : service.rights(id).check(node.getName().toLowerCase(Locale.ROOT));
        return says == null ? super.hasPermission(node) : says;
    }

    @Override
    public boolean isPermissionSet(String node) {
        return node != null && service.rights(id).check(node.toLowerCase(Locale.ROOT)) != null || super.isPermissionSet(node);
    }

    @Override
    public boolean isPermissionSet(Permission node) {
        return node != null && isPermissionSet(node.getName()) || super.isPermissionSet(node);
    }

    private Map<String, Boolean> all() {
        Rights r = service.rights(id);
        Map<String, Boolean> out = r.named();
        for (Permission p : Bukkit.getPluginManager().getPermissions()) {
            String name = p.getName().toLowerCase(Locale.ROOT);
            Boolean says = r.check(name);
            if (says != null) {
                out.put(name, says);
            }
        }
        return out;
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        Map<String, PermissionAttachmentInfo> out = new LinkedHashMap<>();
        super.getEffectivePermissions().forEach(i -> out.put(i.getPermission().toLowerCase(Locale.ROOT), i));
        all().forEach((n, v) -> out.put(n, new PermissionAttachmentInfo(player, n, null, v)));
        return new HashSet<>(out.values());
    }

    @Override
    public synchronized void clearPermissions() {
        if (service != null) {
            subscribed.forEach(n -> Bukkit.getPluginManager().unsubscribeFromPermission(n, player));
            subscribed.clear();
        }
        super.clearPermissions();
    }

    @Override
    public synchronized void recalculatePermissions() {
        super.recalculatePermissions();
        if (service != null) {
            subscribed.forEach(n -> { // the server has just subscribed again to what it knows itself
                if (!super.isPermissionSet(n)) {
                    Bukkit.getPluginManager().unsubscribeFromPermission(n, player);
                }
            });
            subscribed.clear();
            all().forEach((n, v) -> {
                if (v) {
                    Bukkit.getPluginManager().subscribeToPermission(n, player);
                    subscribed.add(n);
                }
            });
        }
    }
}
