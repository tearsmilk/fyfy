package net.milkbowl.vault.permission;

/** Compile-only: the signatures of the public API, never in the jar. */
public abstract class Permission {
    public Permission() {}
    public abstract java.lang.String getName();
    public abstract boolean isEnabled();
    public abstract boolean hasSuperPermsCompat();
    public boolean has(java.lang.String a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean has(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean has(org.bukkit.command.CommandSender a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean has(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerHas(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerHas(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerHas(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerHas(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerAdd(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerAdd(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerAdd(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerAdd(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddTransient(org.bukkit.OfflinePlayer a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddTransient(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddTransient(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddTransient(java.lang.String a0, org.bukkit.entity.Player a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveTransient(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveTransient(java.lang.String a0, org.bukkit.entity.Player a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerRemove(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerRemove(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemove(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemove(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveTransient(org.bukkit.OfflinePlayer a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveTransient(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract boolean groupHas(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean groupHas(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract boolean groupAdd(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean groupAdd(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract boolean groupRemove(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean groupRemove(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerInGroup(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerInGroup(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerAddGroup(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerAddGroup(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerAddGroup(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract boolean playerRemoveGroup(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public boolean playerRemoveGroup(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerRemoveGroup(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String[] getPlayerGroups(java.lang.String a0, java.lang.String a1);
    public java.lang.String[] getPlayerGroups(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getPrimaryGroup(java.lang.String a0, java.lang.String a1);
    public java.lang.String getPrimaryGroup(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String[] getGroups();
    public abstract boolean hasGroupSupport();
}
