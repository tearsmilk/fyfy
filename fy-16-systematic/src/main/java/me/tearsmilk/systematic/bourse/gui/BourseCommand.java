package me.tearsmilk.systematic.bourse.gui;

import me.tearsmilk.systematic.SystematicPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /exchange: the credits exchange. */
public final class BourseCommand implements TabExecutor {

    private final SystematicPlugin plugin;
    private final BourseMenus menus;

    public BourseCommand(SystematicPlugin plugin, BourseMenus menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!(s instanceof Player p)) {
            plugin.messages().send(s, "general.only-players");
            return true;
        }
        plugin.sched().entity(p, () -> menus.open(p));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return List.of();
    }
}
