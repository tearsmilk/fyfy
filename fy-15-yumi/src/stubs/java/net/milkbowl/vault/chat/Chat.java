package net.milkbowl.vault.chat;

/** Compile-only: the signatures of the public API, never in the jar. */
public abstract class Chat {
    public Chat(net.milkbowl.vault.permission.Permission permission) {}
    public abstract java.lang.String getName();
    public abstract boolean isEnabled();
    public abstract java.lang.String getPlayerPrefix(java.lang.String a0, java.lang.String a1);
    public java.lang.String getPlayerPrefix(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerPrefix(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerPrefix(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerPrefix(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public void setPlayerPrefix(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerPrefix(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerPrefix(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getPlayerSuffix(java.lang.String a0, java.lang.String a1);
    public java.lang.String getPlayerSuffix(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerSuffix(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerSuffix(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerSuffix(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public void setPlayerSuffix(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerSuffix(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerSuffix(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getGroupPrefix(java.lang.String a0, java.lang.String a1);
    public java.lang.String getGroupPrefix(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupPrefix(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public void setGroupPrefix(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getGroupSuffix(java.lang.String a0, java.lang.String a1);
    public java.lang.String getGroupSuffix(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupSuffix(java.lang.String a0, java.lang.String a1, java.lang.String a2);
    public void setGroupSuffix(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public int getPlayerInfoInteger(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public abstract int getPlayerInfoInteger(java.lang.String a0, java.lang.String a1, java.lang.String a2, int a3);
    public int getPlayerInfoInteger(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public int getPlayerInfoInteger(org.bukkit.entity.Player a0, java.lang.String a1, int a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoInteger(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerInfoInteger(java.lang.String a0, java.lang.String a1, java.lang.String a2, int a3);
    public void setPlayerInfoInteger(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoInteger(org.bukkit.entity.Player a0, java.lang.String a1, int a2) { throw new IllegalStateException("compile-only"); }
    public abstract int getGroupInfoInteger(java.lang.String a0, java.lang.String a1, java.lang.String a2, int a3);
    public int getGroupInfoInteger(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupInfoInteger(java.lang.String a0, java.lang.String a1, java.lang.String a2, int a3);
    public void setGroupInfoInteger(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, int a3) { throw new IllegalStateException("compile-only"); }
    public double getPlayerInfoDouble(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public abstract double getPlayerInfoDouble(java.lang.String a0, java.lang.String a1, java.lang.String a2, double a3);
    public double getPlayerInfoDouble(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public double getPlayerInfoDouble(org.bukkit.entity.Player a0, java.lang.String a1, double a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoDouble(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerInfoDouble(java.lang.String a0, java.lang.String a1, java.lang.String a2, double a3);
    public void setPlayerInfoDouble(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoDouble(org.bukkit.entity.Player a0, java.lang.String a1, double a2) { throw new IllegalStateException("compile-only"); }
    public abstract double getGroupInfoDouble(java.lang.String a0, java.lang.String a1, java.lang.String a2, double a3);
    public double getGroupInfoDouble(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupInfoDouble(java.lang.String a0, java.lang.String a1, java.lang.String a2, double a3);
    public void setGroupInfoDouble(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, double a3) { throw new IllegalStateException("compile-only"); }
    public boolean getPlayerInfoBoolean(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public abstract boolean getPlayerInfoBoolean(java.lang.String a0, java.lang.String a1, java.lang.String a2, boolean a3);
    public boolean getPlayerInfoBoolean(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public boolean getPlayerInfoBoolean(org.bukkit.entity.Player a0, java.lang.String a1, boolean a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoBoolean(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerInfoBoolean(java.lang.String a0, java.lang.String a1, java.lang.String a2, boolean a3);
    public void setPlayerInfoBoolean(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoBoolean(org.bukkit.entity.Player a0, java.lang.String a1, boolean a2) { throw new IllegalStateException("compile-only"); }
    public abstract boolean getGroupInfoBoolean(java.lang.String a0, java.lang.String a1, java.lang.String a2, boolean a3);
    public boolean getGroupInfoBoolean(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupInfoBoolean(java.lang.String a0, java.lang.String a1, java.lang.String a2, boolean a3);
    public void setGroupInfoBoolean(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, boolean a3) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerInfoString(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getPlayerInfoString(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3);
    public java.lang.String getPlayerInfoString(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPlayerInfoString(org.bukkit.entity.Player a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoString(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setPlayerInfoString(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3);
    public void setPlayerInfoString(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public void setPlayerInfoString(org.bukkit.entity.Player a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public abstract java.lang.String getGroupInfoString(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3);
    public java.lang.String getGroupInfoString(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public abstract void setGroupInfoString(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3);
    public void setGroupInfoString(org.bukkit.World a0, java.lang.String a1, java.lang.String a2, java.lang.String a3) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(java.lang.String a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(org.bukkit.World a0, java.lang.String a1, java.lang.String a2) { throw new IllegalStateException("compile-only"); }
    public boolean playerInGroup(org.bukkit.entity.Player a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(java.lang.String a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getPlayerGroups(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(java.lang.String a0, org.bukkit.OfflinePlayer a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(java.lang.String a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(org.bukkit.World a0, java.lang.String a1) { throw new IllegalStateException("compile-only"); }
    public java.lang.String getPrimaryGroup(org.bukkit.entity.Player a0) { throw new IllegalStateException("compile-only"); }
    public java.lang.String[] getGroups() { throw new IllegalStateException("compile-only"); }
}
