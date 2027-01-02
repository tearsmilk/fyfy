package me.tearsmilk.auctionfy.hook;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** The groups of a player from the groups plugin of the family, by reflection. */
public final class Yumi {

    private static final String API = "me.tearsmilk.yumi" + ".api.YumiApi";

    private Yumi() {}

    /** Ids in small letters, the main one is among them; empty without the plugin. */
    public static Set<String> groups(UUID player) {
        Set<String> out = new HashSet<>();
        Plugin p = Bukkit.getPluginManager().getPlugin("Yumi");
        if (p != null && p.isEnabled()) {
            try {
                Class<?> api = Class.forName(API, true, p.getClass().getClassLoader());
                out.add(String.valueOf(api.getMethod("primaryGroup", UUID.class).invoke(null, player)));
                ((java.util.Map<?, ?>) api.getMethod("groups", UUID.class).invoke(null, player)).keySet().forEach(g -> out.add(String.valueOf(g)));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                // an older one
            }
        }
        return out;
    }
}
