package me.tearsmilk.clanfy;

import me.tearsmilk.clanfy.api.ClanFyApi;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.util.Messages;
import org.bukkit.Bukkit;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Answers of {@link ClanFyApi} and of the placeholders. Any thread. */
final class Values implements ClanFyApi.Source {

    private static final Set<String> WORDS = Set.of("name", "tag", "level", "points", "treasury", "treasury_raw", "role", "role_id", "members", "slots", "online");
    private final ClanFyPlugin plugin;

    Values(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String value(UUID player, String word) {
        if (!WORDS.contains(word)) {
            return null;
        }
        Clan c = plugin.book().of(player);
        if (c == null) {
            return "";
        }
        return switch (word) {
            case "name" -> c.name();
            case "tag" -> Messages.format(null, plugin.getConfig().getString("tag", ""), "name", c.name(), "level", String.valueOf(c.level()));
            case "level" -> String.valueOf(c.level());
            case "points" -> String.valueOf(c.points());
            case "treasury" -> ClanFyPlugin.number(c.treasury());
            case "treasury_raw" -> String.valueOf(c.treasury());
            case "role" -> plugin.messages().raw("role." + c.role(player).name().toLowerCase(Locale.ROOT), "");
            case "role_id" -> c.role(player).name().toLowerCase(Locale.ROOT);
            case "members" -> String.valueOf(c.members().size() + 1);
            case "slots" -> String.valueOf(plugin.rules().places(c) + 1);
            default -> String.valueOf(c.everybody().stream().filter(id -> Bukkit.getPlayer(id) != null).count());
        };
    }

    @Override
    public UUID leader(UUID player) {
        Clan c = plugin.book().of(player);
        return c == null ? null : c.leader();
    }

    @Override
    public List<UUID> members(UUID player) {
        Clan c = plugin.book().of(player);
        return c == null ? List.of() : c.everybody();
    }

    @Override
    public boolean together(UUID a, UUID b) {
        Clan c = plugin.book().of(a);
        return c != null && c.has(b);
    }
}
