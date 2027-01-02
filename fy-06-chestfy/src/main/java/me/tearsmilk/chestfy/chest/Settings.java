package me.tearsmilk.chestfy.chest;

import me.tearsmilk.chestfy.storage.Storage;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/** config.yml as read at start or reload: never changes, safe on any thread. */
public final class Settings {

    public final boolean openBlock;
    public final boolean replaceVanilla;
    public final boolean vanillaWithoutPermission;
    public final List<String> aliases;

    public final int startSlots;
    /** 0 = no limit. */
    public final int slotLimit;
    /** Permission slots replace the bought ones when larger instead of being added. */
    public final boolean permissionAsMinimum;
    /** Seconds between looks at the permissions of an online player, 0 = only at joining and opening. */
    public final int permissionCheck;

    public final int rows;
    public final int jump;
    public final boolean showLocked;
    public final boolean shiftAllPages;

    public final int saveSeconds;
    public final boolean savePlayer;
    public final boolean importVanilla;

    public final boolean dropOnDeath;

    public Settings(ConfigurationSection c) {
        openBlock = c.getBoolean("open.block", true);
        replaceVanilla = c.getBoolean("open.replace-vanilla", true);
        vanillaWithoutPermission = c.getString("open.without-permission", "deny").equalsIgnoreCase("vanilla");
        aliases = c.getStringList("open.aliases");
        startSlots = Math.max(0, Math.min(Storage.MAX, c.getInt("slots.start", 27)));
        slotLimit = Math.max(0, Math.min(Storage.MAX, c.getInt("slots.limit", 0)));
        permissionAsMinimum = c.getString("slots.permission-mode", "add").equalsIgnoreCase("minimum");
        permissionCheck = Math.max(0, c.getInt("slots.permission-check", 15));
        rows = Math.max(1, Math.min(5, c.getInt("menu.rows", 5)));
        jump = Math.max(2, c.getInt("menu.shift-jump", 5));
        showLocked = c.getBoolean("menu.show-locked", true);
        shiftAllPages = c.getBoolean("menu.shift-click-all-pages", false);
        saveSeconds = Math.max(1, c.getInt("storage.save-seconds", 10));
        savePlayer = c.getBoolean("storage.save-player-data", true);
        importVanilla = c.getBoolean("storage.import-vanilla", true);
        dropOnDeath = c.getString("rules.on-death", "keep").equalsIgnoreCase("drop");
    }
}
