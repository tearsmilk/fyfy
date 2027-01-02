package me.tearsmilk.yumi.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.yumi.YumiPlugin;
import me.tearsmilk.yumi.core.Service;
import org.bukkit.OfflinePlayer;

import java.util.Locale;
import java.util.UUID;

/** %yumi_...%, see the README. Loaded only when PlaceholderAPI is installed. */
public final class PapiExpansion extends PlaceholderExpansion {

    private final YumiPlugin plugin;

    public PapiExpansion(YumiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "yumi";
    }

    @Override
    public String getAuthor() {
        return "tearsmilk";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null) {
            return "";
        }
        Service s = plugin.service();
        UUID id = player.getUniqueId();
        String p = params.toLowerCase(Locale.ROOT);
        switch (p) {
            case "group":
                return s.primaryGroup(id);
            case "group_display":
                return s.display(s.primaryGroup(id));
            case "prefix":
                return s.prefix(id);
            case "suffix":
                return s.suffix(id);
            case "weight":
                return String.valueOf(s.weight(s.primaryGroup(id)));
            case "tab": // the place in the tab list, for plugins that sort it
                return String.valueOf(s.tab(s.primaryGroup(id)));
            case "expiry":
                return expiry(s.groups(id).get(s.primaryGroup(id)));
            default:
        }
        if (p.startsWith("expiry_")) {
            return expiry(s.groups(id).get(p.substring(7)));
        }
        if (p.startsWith("has_")) {
            return plugin.messages().raw(s.groups(id).containsKey(p.substring(4)) ? "placeholder.has" : "placeholder.none", "");
        }
        return null;
    }

    private String expiry(Long end) {
        return end == null ? "" : end == 0 ? plugin.messages().raw("time.forever", "") : plugin.time(end - System.currentTimeMillis());
    }
}
