package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** //schem: buildings in the folder schematics. */
final class Schematics {

    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,60}");

    private final AxeModule axe;
    private final StartyFyPlugin plugin;
    private final File folder;

    Schematics(AxeModule axe, StartyFyPlugin plugin) {
        this.axe = axe;
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "schematics");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().warning("Cannot make the folder " + folder);
        }
    }

    List<String> names() {
        String[] all = folder.list((d, n) -> n.endsWith(".schem"));
        List<String> out = new ArrayList<>();
        for (String n : all == null ? new String[0] : all) {
            out.add(n.substring(0, n.length() - 6));
        }
        Collections.sort(out);
        return out;
    }

    /** What the server says about the version of its blocks. */
    @SuppressWarnings("deprecation")
    private static int dataVersion() {
        return Bukkit.getUnsafe().getDataVersion();
    }

    void command(Player p, String[] a) {
        Messages m = plugin.messages();
        String what = a[0].toLowerCase(Locale.ROOT);
        if (what.equals("list")) {
            List<String> names = names();
            m.send(p, names.isEmpty() ? "axe.schem.none" : "axe.schem.list", "count", String.valueOf(names.size()), "names", String.join(", ", names.subList(0, Math.min(80, names.size()))));
            return;
        }
        if (a.length < 2) {
            throw new Commands.Usage();
        }
        String name = a[1].replaceAll("\\.schem$", "");
        if (!NAME.matcher(name).matches()) { // no ways out of the folder
            m.send(p, "axe.schem.name");
            return;
        }
        File file = new File(folder, name + ".schem");
        switch (what) {
            case "load":
                load(p, name, file);
                return;
            case "save":
                if (!p.hasPermission("startyfy.axe.schem.save")) {
                    m.send(p, "command.no-permission", "permission", "startyfy.axe.schem.save");
                } else if (file.exists() && !(a.length > 2 && a[2].equals("-f"))) {
                    m.send(p, "axe.schem.exists", "name", name);
                } else {
                    save(p, name, file);
                }
                return;
            case "delete":
                if (!p.hasPermission("startyfy.axe.schem.delete")) {
                    m.send(p, "command.no-permission", "permission", "startyfy.axe.schem.delete");
                } else {
                    m.send(p, file.delete() ? "axe.schem.deleted" : "axe.schem.missing", "name", name);
                }
                return;
            default:
                throw new Commands.Usage();
        }
    }

    void load(Player p, String name, File file) {
        axe.act(p, "//schem load " + name, (e, end) -> {
            e.quiet = true;
            plugin.work(() -> {
                try {
                    if (!file.isFile()) {
                        plugin.messages().send(p, "axe.schem.missing", "name", name);
                        return;
                    }
                    Schem.Loaded l = Schem.read(new FileInputStream(file), axe.limit(p), axe.blocks()::find);
                    axe.session(p).clip = l.clip;
                    plugin.messages().send(p, "axe.schem.loaded", "name", name, "width", String.valueOf(l.clip.width), "height", String.valueOf(l.clip.height),
                            "length", String.valueOf(l.clip.length));
                    if (!l.unknown.isEmpty()) {
                        List<String> some = new ArrayList<>(l.unknown);
                        plugin.messages().send(p, "axe.schem.unknown", "names", String.join(", ", some.subList(0, Math.min(10, some.size()))), "count", String.valueOf(some.size()));
                    }
                } catch (Schem.Bad bad) {
                    plugin.messages().send(p, bad.getMessage().equals("big") ? "axe.schem.big" : "axe.schem.format", "name", name);
                } catch (IOException | RuntimeException | OutOfMemoryError bad) {
                    plugin.getLogger().warning("schematics/" + name + ".schem: " + bad);
                    plugin.messages().send(p, "axe.schem.format", "name", name);
                } finally {
                    end.run();
                }
            });
        });
    }

    private void save(Player p, String name, File file) {
        axe.act(p, "//schem save " + name, (e, end) -> {
            e.quiet = true;
            Clip c = axe.session(p).clip;
            if (c == null) {
                plugin.messages().send(p, "axe.empty-clip");
                end.run();
                return;
            }
            plugin.work(() -> {
                File tmp = new File(folder, name + ".tmp");
                try {
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        Schem.write(c, dataVersion(), out);
                    }
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    plugin.messages().send(p, "axe.schem.saved", "name", name);
                } catch (IOException bad) {
                    tmp.delete();
                    plugin.trouble("schematics/" + name + ".schem", bad);
                    plugin.messages().send(p, "command.error");
                } finally {
                    end.run();
                }
            });
        });
    }

    File file(String name) {
        return new File(folder, name + ".schem");
    }
}
