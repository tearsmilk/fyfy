package me.tearsmilk.startyfy.module;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Switches the modules on and off. Global thread only. */
public final class Modules {

    private static final Pattern SWITCH = Pattern.compile("(?m)^enabled:[ \\t]*([^\\s#]+)");

    private final StartyFyPlugin plugin;
    private final Map<String, Module> all = new LinkedHashMap<>();
    /** All plugins have had their start: one that is not enabled now has failed. */
    private volatile boolean settled;

    public Modules(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void add(Module module) {
        all.put(module.id, module);
    }

    public Collection<Module> all() {
        return all.values();
    }

    public Module get(String id) {
        return all.get(id);
    }

    public boolean on(String id) {
        Module m = all.get(id);
        return m != null && m.on();
    }

    /** At the start and on reload: brings every module into the state its file asks for. */
    public void apply(Problems problems) {
        for (Module m : all.values()) {
            m.readConf();
            boolean run = m.conf().getBoolean("enabled");
            String rival = run ? rival(m) : null;
            String unable = run && rival == null ? m.unable() : null;
            if (!run || rival != null || unable != null) {
                if (m.on()) {
                    m.state = Module.State.OFF;
                    m.stop();
                }
                Module.State next = !run ? Module.State.OFF : rival != null ? Module.State.ASIDE : Module.State.UNABLE;
                String why = rival != null ? rival : unable != null ? unable : "";
                if (next != Module.State.OFF && (m.state != next || !m.why.equals(why))) {
                    plugin.getLogger().info(plugin.messages().raw(next == Module.State.ASIDE ? "log.aside" : "log.unable", "{module}: {why}")
                            .replace("{module}", m.id).replace("{plugin}", why).replace("{why}", plugin.messages().raw(why, why)));
                }
                m.state = next;
                m.why = why;
                continue;
            }
            boolean was = m.on();
            try {
                m.reload(problems);
                if (!was) {
                    m.why = "";
                    m.state = Module.State.ON; // listeners may ask at once
                    m.start();
                }
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("Module " + m.id + (was ? " kept some old settings" : " did not start"), e);
                if (!was) {
                    m.state = Module.State.FAILED;
                    m.why = String.valueOf(e);
                    m.stop();
                }
            }
        }
    }

    /** In the first tick. A module that stepped aside for a plugin that did not start comes back. */
    public void settle(Problems problems) {
        settled = true;
        boolean again = false;
        for (Module m : all.values()) {
            if (m.state() == Module.State.ASIDE && !Bukkit.getPluginManager().isPluginEnabled(m.why())) {
                plugin.getLogger().warning(m.why() + " is installed but did not start, so the module " + m.id + " does its work.");
                again = true;
            }
        }
        if (again) {
            apply(problems);
        }
    }

    public boolean settled() {
        return settled;
    }

    private String rival(Module m) {
        if (!m.conf().getBoolean("force")) {
            for (String name : m.rivals) {
                Plugin rival = Bukkit.getPluginManager().getPlugin(name);
                if (rival != null && (!settled || rival.isEnabled())) {
                    return name;
                }
            }
            Plugin other = m.other();
            if (other != null && (!settled || other.isEnabled())) {
                return other.getName();
            }
        }
        return null;
    }

    public void stopAll() {
        Module[] list = all.values().toArray(new Module[0]);
        for (int i = list.length - 1; i >= 0; i--) { // later ones may use earlier ones
            if (list[i].on()) {
                list[i].state = Module.State.OFF;
                list[i].stop();
            }
        }
    }

    /** Writes the switch into the file of the module, comments stay. The caller reloads. */
    public void turn(Module m, boolean on) throws IOException {
        File file = new File(plugin.getDataFolder(), "modules/" + m.id + ".yml");
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Matcher s = SWITCH.matcher(text);
        text = s.find() ? text.substring(0, s.start(1)) + on + text.substring(s.end(1)) : "enabled: " + on + "\n" + text;
        SafeFile.write(file, text);
    }
}
