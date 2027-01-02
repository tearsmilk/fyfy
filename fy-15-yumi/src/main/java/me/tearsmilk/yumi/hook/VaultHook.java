package me.tearsmilk.yumi.hook;

import me.tearsmilk.yumi.YumiPlugin;
import me.tearsmilk.yumi.command.Names;
import me.tearsmilk.yumi.core.GroupFile;
import me.tearsmilk.yumi.core.Guard;
import me.tearsmilk.yumi.core.Nodes;
import me.tearsmilk.yumi.core.Service;
import me.tearsmilk.yumi.core.Span;
import net.milkbowl.vault.chat.Chat;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Vault asks us. Worlds make no difference. Loaded only when Vault is installed. */
public final class VaultHook {

    private static final String BY = "Vault";

    private VaultHook() {}

    public static void register(YumiPlugin plugin) {
        Permission permission = new Permissions(plugin);
        plugin.getServer().getServicesManager().register(Permission.class, permission, plugin, ServicePriority.High);
        plugin.getServer().getServicesManager().register(Chat.class, new Prefixes(plugin, permission), plugin, ServicePriority.High);
    }

    /** Another plugin on the server is trusted like the console; what it does is in the journal. */
    private static final Guard.Actor PLUGIN = new Guard.Actor() {
        @Override
        public boolean full() {
            return true;
        }

        @Override
        public boolean operator() {
            return true;
        }

        @Override
        public boolean has(String node) {
            return true;
        }

        @Override
        public Set<String> deniedBelow(String star) {
            return Collections.emptySet();
        }

        @Override
        public int weight() {
            return Integer.MAX_VALUE;
        }
    };

    private static final class Permissions extends Permission {

        private final YumiPlugin yumi;

        Permissions(YumiPlugin plugin) {
            this.yumi = plugin;
        }

        private Service service() {
            return yumi.service();
        }

        private static UUID id(Service s, String name) {
            Names.Who w = name == null ? null : Names.find(s, name);
            return w == null ? null : w.id;
        }

        @Override
        public String getName() {
            return "Yumi";
        }

        @Override
        public boolean isEnabled() {
            return yumi.isEnabled();
        }

        @Override
        public boolean hasSuperPermsCompat() {
            return true;
        }

        private boolean has(UUID id, String node) {
            if (id == null) {
                return false;
            }
            Boolean says = service().permission(id, node);
            if (says != null) {
                return says;
            }
            if (Bukkit.getPlayer(id) != null) { // attachments of other plugins, op
                return Bukkit.getPlayer(id).hasPermission(node);
            }
            org.bukkit.permissions.Permission p = Bukkit.getPluginManager().getPermission(node);
            return (p == null ? org.bukkit.permissions.Permission.DEFAULT_PERMISSION : p.getDefault()).getValue(Bukkit.getOfflinePlayer(id).isOp());
        }

        @Override
        public boolean playerHas(String world, String player, String node) {
            return has(id(service(), player), node);
        }

        @Override
        public boolean playerHas(String world, OfflinePlayer player, String node) {
            return has(player.getUniqueId(), node);
        }

        private boolean add(UUID id, String name, String node) {
            return id != null && Nodes.valid(node) && done(service().node(null, id, name, node, true, Span.FOREVER, BY));
        }

        /** What was so already is as good as done. */
        private static boolean done(Service.Result r) {
            return r.ok() || r.no == Service.No.NOTHING;
        }

        @Override
        public boolean playerAdd(String world, String player, String node) {
            return add(id(service(), player), player, node);
        }

        @Override
        public boolean playerAdd(String world, OfflinePlayer player, String node) {
            return add(player.getUniqueId(), player.getName(), node);
        }

        @Override
        public boolean playerRemove(String world, String player, String node) {
            UUID id = id(service(), player);
            return id != null && service().unset(null, id, node, BY).ok();
        }

        @Override
        public boolean playerRemove(String world, OfflinePlayer player, String node) {
            return service().unset(null, player.getUniqueId(), node, BY).ok();
        }

        @Override
        public boolean groupHas(String world, String group, String node) {
            return service().groups().line(group.toLowerCase(Locale.ROOT)).stream().map(g -> g.nodes.check(node.toLowerCase(Locale.ROOT))).filter(v -> v != null).findFirst().orElse(false);
        }

        private boolean edit(String group, String node, Boolean value) {
            return Nodes.valid(node) && service().groups().get(group.toLowerCase(Locale.ROOT)) != null
                    && yumi.edit(PLUGIN, BY, group + " " + node + " " + value, GroupFile.node(group.toLowerCase(Locale.ROOT), node.toLowerCase(Locale.ROOT), value)) == null;
        }

        @Override
        public boolean groupAdd(String world, String group, String node) {
            return edit(group, node, true);
        }

        @Override
        public boolean groupRemove(String world, String group, String node) {
            return edit(group, node, null);
        }

        private boolean in(UUID id, String group) {
            String g = group.toLowerCase(Locale.ROOT);
            return id != null && (g.equals("default") || service().groups(id).containsKey(g));
        }

        @Override
        public boolean playerInGroup(String world, String player, String group) {
            return in(id(service(), player), group);
        }

        @Override
        public boolean playerInGroup(String world, OfflinePlayer player, String group) {
            return in(player.getUniqueId(), group);
        }

        @Override
        public boolean playerAddGroup(String world, String player, String group) {
            UUID id = id(service(), player);
            return id != null && done(service().give(null, id, player, group, Span.FOREVER, BY));
        }

        @Override
        public boolean playerAddGroup(String world, OfflinePlayer player, String group) {
            return done(service().give(null, player.getUniqueId(), player.getName(), group, Span.FOREVER, BY));
        }

        @Override
        public boolean playerRemoveGroup(String world, String player, String group) {
            UUID id = id(service(), player);
            return id != null && service().take(null, id, group, BY).ok();
        }

        @Override
        public boolean playerRemoveGroup(String world, OfflinePlayer player, String group) {
            return service().take(null, player.getUniqueId(), group, BY).ok();
        }

        private String[] all(UUID id) {
            Set<String> his = id == null ? Collections.emptySet() : service().groups(id).keySet();
            return his.isEmpty() ? new String[] {"default"} : his.toArray(new String[0]);
        }

        @Override
        public String[] getPlayerGroups(String world, String player) {
            return all(id(service(), player));
        }

        @Override
        public String[] getPlayerGroups(String world, OfflinePlayer player) {
            return all(player.getUniqueId());
        }

        @Override
        public String getPrimaryGroup(String world, String player) {
            return all(id(service(), player))[0];
        }

        @Override
        public String getPrimaryGroup(String world, OfflinePlayer player) {
            return service().primaryGroup(player.getUniqueId());
        }

        @Override
        public String[] getGroups() {
            List<String> all = service().allGroups();
            return all.toArray(new String[0]);
        }

        @Override
        public boolean hasGroupSupport() {
            return true;
        }
    }

    private static final class Prefixes extends Chat {

        private final YumiPlugin yumi;

        Prefixes(YumiPlugin plugin, Permission permission) {
            super(permission);
            this.yumi = plugin;
        }

        @Override
        public String getName() {
            return "Yumi";
        }

        @Override
        public boolean isEnabled() {
            return yumi.isEnabled();
        }

        @Override
        public String getPlayerPrefix(String world, String player) {
            UUID id = Permissions.id(yumi.service(), player);
            return id == null ? "" : yumi.service().prefix(id);
        }

        @Override
        public String getPlayerPrefix(String world, OfflinePlayer player) {
            return yumi.service().prefix(player.getUniqueId());
        }

        @Override
        public String getPlayerSuffix(String world, String player) {
            UUID id = Permissions.id(yumi.service(), player);
            return id == null ? "" : yumi.service().suffix(id);
        }

        @Override
        public String getPlayerSuffix(String world, OfflinePlayer player) {
            return yumi.service().suffix(player.getUniqueId());
        }

        @Override
        public String getGroupPrefix(String world, String group) {
            return yumi.service().groupPrefix(group);
        }

        @Override
        public String getGroupSuffix(String world, String group) {
            return yumi.service().groupSuffix(group);
        }

        private void edit(String group, String key, String value) {
            if (yumi.service().groups().get(group.toLowerCase(Locale.ROOT)) != null) {
                yumi.edit(PLUGIN, BY, group + " " + key, GroupFile.set(group.toLowerCase(Locale.ROOT), key, GroupFile.quote(value == null ? "" : value)));
            }
        }

        @Override
        public void setGroupPrefix(String world, String group, String prefix) {
            edit(group, "prefix", prefix);
        }

        @Override
        public void setGroupSuffix(String world, String group, String suffix) {
            edit(group, "suffix", suffix);
        }

        /** A player has the prefix of his group and none of his own. */
        @Override
        public void setPlayerPrefix(String world, String player, String prefix) {
            throw new UnsupportedOperationException("Yumi: prefixes belong to groups");
        }

        @Override
        public void setPlayerSuffix(String world, String player, String suffix) {
            throw new UnsupportedOperationException("Yumi: suffixes belong to groups");
        }

        // there are no other settings

        @Override
        public int getPlayerInfoInteger(String world, String player, String node, int def) {
            return def;
        }

        @Override
        public void setPlayerInfoInteger(String world, String player, String node, int value) {}

        @Override
        public int getGroupInfoInteger(String world, String group, String node, int def) {
            return def;
        }

        @Override
        public void setGroupInfoInteger(String world, String group, String node, int value) {}

        @Override
        public double getPlayerInfoDouble(String world, String player, String node, double def) {
            return def;
        }

        @Override
        public void setPlayerInfoDouble(String world, String player, String node, double value) {}

        @Override
        public double getGroupInfoDouble(String world, String group, String node, double def) {
            return def;
        }

        @Override
        public void setGroupInfoDouble(String world, String group, String node, double value) {}

        @Override
        public boolean getPlayerInfoBoolean(String world, String player, String node, boolean def) {
            return def;
        }

        @Override
        public void setPlayerInfoBoolean(String world, String player, String node, boolean value) {}

        @Override
        public boolean getGroupInfoBoolean(String world, String group, String node, boolean def) {
            return def;
        }

        @Override
        public void setGroupInfoBoolean(String world, String group, String node, boolean value) {}

        @Override
        public String getPlayerInfoString(String world, String player, String node, String def) {
            return def;
        }

        @Override
        public void setPlayerInfoString(String world, String player, String node, String value) {}

        @Override
        public String getGroupInfoString(String world, String group, String node, String def) {
            return def;
        }

        @Override
        public void setGroupInfoString(String world, String group, String node, String value) {}
    }
}
