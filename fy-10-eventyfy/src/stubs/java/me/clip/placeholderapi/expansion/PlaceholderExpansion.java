package me.clip.placeholderapi.expansion;

import org.bukkit.OfflinePlayer;

/** Compile-only stub of the PlaceholderAPI class; excluded from the final jar. */
public abstract class PlaceholderExpansion {
    public abstract String getIdentifier();
    public abstract String getAuthor();
    public abstract String getVersion();
    public boolean persist() { return false; }
    public boolean canRegister() { return true; }
    public boolean register() { return false; }
    public String onRequest(OfflinePlayer player, String params) { return null; }
}
