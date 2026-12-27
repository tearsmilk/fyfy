package me.tearsmilk.yumi.command;

import me.tearsmilk.yumi.core.Guard;
import me.tearsmilk.yumi.core.Service;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Who uses a command or a menu. A command block is not the console: whoever can place one would have everything. */
public final class Actor implements Guard.Actor {

    private final CommandSender sender;
    private final Service service;

    public Actor(CommandSender sender, Service service) {
        this.sender = sender;
        this.service = service;
    }

    @Override
    public boolean full() {
        return sender instanceof ConsoleCommandSender || sender instanceof RemoteConsoleCommandSender
                || sender instanceof Player && sender.hasPermission("yumi.admin.full");
    }

    @Override
    public boolean operator() {
        return sender.isOp();
    }

    @Override
    public boolean has(String node) {
        return sender.hasPermission(node);
    }

    /** Some permissions are not even for operators: "plugin.*" would give them. */
    @Override
    public Set<String> deniedBelow(String star) {
        String head = star.substring(0, star.length() - 1).toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (Permission p : Bukkit.getPluginManager().getPermissions()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(head) && !sender.hasPermission(p)) {
                out.add(p.getName().toLowerCase(Locale.ROOT));
            }
        }
        if (sender instanceof Player) {
            out.addAll(service.rights(((Player) sender).getUniqueId()).deniedBelow(star));
        }
        return out;
    }

    @Override
    public int weight() {
        return sender instanceof Player ? service.rights(((Player) sender).getUniqueId()).primary.weight : 0;
    }
}
