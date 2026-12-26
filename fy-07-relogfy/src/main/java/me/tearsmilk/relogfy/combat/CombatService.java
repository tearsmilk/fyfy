package me.tearsmilk.relogfy.combat;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.api.RelogTagEvent;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who is in combat, with whom and for how long. */
public final class CombatService {

    private static final String TIME_NODE = "relogfy.time.";

    private final RelogFyPlugin plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    /** Personal combat time: {seconds, valid until}. Walking all permissions on every hit is too slow. */
    private final Map<UUID, long[]> times = new ConcurrentHashMap<>();

    public CombatService(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** @return the state, or null when the player is not in combat */
    public Tag get(UUID player) {
        Tag tag = tags.get(player);
        return tag != null && tag.active() ? tag : null;
    }

    public Collection<Tag> all() {
        return tags.values();
    }

    /** Forget a state whose player is not on the server. */
    public void drop(Tag tag) {
        tags.remove(tag.id, tag);
    }

    public int seconds(Player player) {
        long[] cached = times.get(player.getUniqueId());
        if (cached != null && cached[1] > Tag.now()) {
            return (int) cached[0];
        }
        Settings s = plugin.settings();
        int found = -1;
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            String node = info.getPermission().toLowerCase(Locale.ROOT);
            if (!info.getValue() || !node.startsWith(TIME_NODE)) {
                continue;
            }
            try {
                int value = Integer.parseInt(node.substring(TIME_NODE.length()));
                if (value > 0 && (found < 0 || (s.longestTime ? value > found : value < found))) {
                    found = value;
                }
            } catch (NumberFormatException ignored) {
                // relogfy.time.* and the like
            }
        }
        int seconds = found > 0 ? found : s.seconds;
        times.put(player.getUniqueId(), new long[] {seconds, Tag.now() + 5000L});
        return seconds;
    }

    /** Two players fight: both are tagged. Call on the thread that owns the victim. */
    public void fight(Player victim, Player attacker, TagCause cause) {
        Settings s = plugin.settings();
        if (victim.getUniqueId().equals(attacker.getUniqueId()) || !s.causes.contains(cause)
                || plugin.leaving().isKilling(victim.getUniqueId()) || victim.hasMetadata("NPC") || attacker.hasMetadata("NPC")
                || plugin.newbies().minutesLeft(victim.getUniqueId()) > 0 || plugin.newbies().minutesLeft(attacker.getUniqueId()) > 0
                || creative(s, victim) || peaceful(s, victim.getLocation())) {
            return;
        }
        // on Folia a shooter may stand in another region: he is asked on his own thread
        plugin.sched().run(attacker, () -> {
            if (creative(s, attacker) || peaceful(s, attacker.getLocation())) {
                return;
            }
            tag(attacker, victim.getUniqueId(), victim.getName(), cause, 0);
            plugin.sched().run(victim, () -> tag(victim, attacker.getUniqueId(), attacker.getName(), cause, 0));
        });
    }

    private static boolean creative(Settings s, Player player) {
        return s.ignoreCreative && (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR);
    }

    /** Places where fights do not count. */
    private boolean peaceful(Settings s, Location at) {
        return s.ignoreNoPvp && plugin.zones().noPvp(at) || plugin.zones().inside(at, s.ignoredRegions);
    }

    /**
     * Start or refresh combat. Call on the thread that owns the player.
     *
     * @param seconds 0 or less: the player's usual time
     */
    public boolean tag(Player player, UUID opponent, String opponentName, TagCause cause, int seconds) {
        Settings s = plugin.settings();
        if (!player.isOnline() || player.isDead() || player.hasPermission("relogfy.bypass.tag")
                || s.ignoredWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        int time = seconds > 0 ? seconds : seconds(player);
        Tag tag = get(player.getUniqueId());
        if (tag != null) {
            tag.hit(opponent, opponentName, cause, time);
            return true;
        }
        RelogTagEvent event = new RelogTagEvent(player, opponent, opponentName, cause, time);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        tag = new Tag(player.getUniqueId(), player.getName());
        tag.hit(opponent, opponentName, cause, event.getSeconds());
        tags.put(tag.id, tag);
        plugin.restrictions().apply(player);
        plugin.display().start(player, tag);
        plugin.messages().send(player, opponent == null ? "tag.start-mob" : "tag.start",
                "opponent", String.valueOf(opponentName), "time", String.valueOf(tag.secondsLeft()));
        Compat.sound(player, s.soundTag);
        plugin.actions().run(s.onTag, player, opponent, values(tag));
        return true;
    }

    /** End combat of an online player. Call on the thread that owns the player. */
    public boolean untag(Player player, RelogUntagEvent.Reason reason) {
        Tag tag = tags.remove(player.getUniqueId());
        if (tag == null) {
            return false;
        }
        times.remove(tag.id);
        plugin.restrictions().release(player);
        if (reason != RelogUntagEvent.Reason.LEFT) {
            plugin.cooldowns().clear(player); // coming back must not make the items ready
        }
        plugin.display().stop(player);
        if (reason == RelogUntagEvent.Reason.LEFT) {
            Bukkit.getPluginManager().callEvent(new RelogUntagEvent(player, reason));
            return true;
        }
        if (reason != RelogUntagEvent.Reason.DEATH) {
            plugin.messages().send(player, "tag.end");
            Compat.sound(player, plugin.settings().soundUntag);
        }
        Bukkit.getPluginManager().callEvent(new RelogUntagEvent(player, reason));
        plugin.actions().run(plugin.settings().onUntag, player, tag.opponent(), values(tag));
        return true;
    }

    /** This player is dead: those who fought only him are free. */
    public void fallen(UUID dead) {
        if (!plugin.settings().endOnKill) {
            return;
        }
        for (Tag tag : tags.values()) {
            if (tag.drop(dead)) {
                Player player = Bukkit.getPlayer(tag.id);
                if (player != null) {
                    plugin.sched().run(player, () -> {
                        if (tag.opponents() == 0) { // on Folia somebody else may have hit him meanwhile
                            untag(player, RelogUntagEvent.Reason.OPPONENT_DEATH);
                        }
                    });
                }
            }
        }
    }

    public void forgetTimes() {
        times.clear();
    }

    public String[] values(Tag tag) {
        return new String[] {"player", tag.name, "opponent", opponentName(tag), "time", String.valueOf(tag.secondsLeft()),
                "cause", causeName(tag.cause())};
    }

    public String opponentName(Tag tag) {
        return tag.opponentName() == null ? plugin.messages().plain("display.no-opponent") : tag.opponentName();
    }

    public String causeName(TagCause cause) {
        return plugin.messages().raw("causes." + cause.name(), cause.name());
    }
}
