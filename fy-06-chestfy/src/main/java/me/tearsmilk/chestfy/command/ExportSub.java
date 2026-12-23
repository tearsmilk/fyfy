package me.tearsmilk.chestfy.command;

import me.tearsmilk.chestfy.ChestFyPlugin;
import me.tearsmilk.chestfy.shop.MenuExporter;
import org.bukkit.command.CommandSender;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /cfy export &lt;deluxemenus|chestcommands&gt; */
final class ExportSub implements Sub {

    private static final List<String> TARGETS = Arrays.asList("deluxemenus", "chestcommands");

    private final ChestFyPlugin plugin;

    ExportSub(ChestFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String permission() {
        return "chestfy.admin";
    }

    @Override
    public void run(CommandSender sender, String[] args) {
        String target = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (!TARGETS.contains(target)) {
            plugin.messages().send(sender, "export.usage");
            return;
        }
        try {
            File file = new MenuExporter(plugin).export(target.equals("deluxemenus"));
            plugin.messages().send(sender, "export.done", "file", file.getPath().replace('\\', '/'));
        } catch (IOException e) {
            plugin.getLogger().warning("The menu could not be written: " + e);
            plugin.messages().send(sender, "export.failed");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? TARGETS : Sub.super.complete(sender, args);
    }
}
