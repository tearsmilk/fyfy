package me.tearsmilk.skillsfy.core;

import org.bukkit.entity.Player;

import java.util.UUID;

/** Windows and everything seen on the screen. All methods on the thread of the player. Implemented by gui.GuiModule (end-gui). */
public interface Gui extends Module {

    /** The own profile: all skills. */
    void openMain(Player player);

    /** The tree of perks of one skill. */
    void openSkill(Player player, String skillId);

    void openShop(Player player);

    /** @param skillId null = all together */
    void openTop(Player player, String skillId);

    void openClaims(Player player);

    void openSettings(Player player);

    /** For admins: look at a player and change him, also an offline one. */
    void openEditor(Player admin, UUID player);
}
