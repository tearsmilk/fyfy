package me.tearsmilk.startyfy.net;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;

/** Whether players come through BungeeCord or Velocity: then the proxy, not this server, makes the encryption. */
public final class Proxies {

    private Proxies() {}

    /** The name of the proxy the server is set up for, or null. */
    public static String name() {
        if (yaml("spigot.yml").getBoolean("settings.bungeecord")) {
            return "BungeeCord";
        }
        return yaml("config/paper-global.yml").getBoolean("proxies.velocity.enabled") || yaml("paper.yml").getBoolean("settings.velocity-support.enabled")
                ? "Velocity" : null;
    }

    private static YamlConfiguration yaml(String file) {
        File f = new File(Bukkit.getWorldContainer(), file);
        return YamlConfiguration.loadConfiguration(f.exists() ? f : new File(file));
    }
}
