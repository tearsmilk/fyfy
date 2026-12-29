package me.tearsmilk.relogfy.leave;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.action.Actions;
import me.tearsmilk.relogfy.api.LeaveKind;
import me.tearsmilk.relogfy.api.LeaveMode;
import me.tearsmilk.relogfy.api.RelogLeaveEvent;
import me.tearsmilk.relogfy.api.RelogUntagEvent;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.util.Compat;
import me.tearsmilk.relogfy.util.Systematic;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Players who leave in combat and players who come back. */
public final class LeaveService implements Listener {

    private static final long KICK_MEMORY_MILLIS = 10_000L;
    private static final long STOP_MEMORY_MILLIS = 60_000L;
    private static final long RESUME_MEMORY_MILLIS = 600_000L;
    private static final int RESUME_MIN_SECONDS = 5;
    /** A Paper kick cause; anything else in the config is a part of the kick text. */
    private static final Pattern CAUSE_NAME = Pattern.compile("[A-Z_]+");

    /** How a death caused by the plugin treats the inventory. */
    private enum Death { DROPS, EMPTY, KEEP }

    private static final class Kick {
        final String cause;
        final String text;
        final long time = Tag.now();

        Kick(String cause, String text) {
            this.cause = cause;
            this.text = text;
        }
    }

    /** Somebody who may still come back. */
    private static final class Absent {
        final String name;
        final Location at;
        final Tag tag;
        final Settings.Leave rule;
        final long until;
        /** The time is watched by the body, not here. */
        final boolean body;
        final boolean killAfter;

        Absent(String name, Location at, Tag tag, Settings.Leave rule, int seconds, boolean body, boolean killAfter) {
            this.name = name;
            this.at = at;
            this.tag = tag;
            this.rule = rule;
            this.until = Tag.now() + seconds * 1000L;
            this.body = body;
            this.killAfter = killAfter;
        }
    }

    private static final class Resume {
        final Tag tag;
        final int seconds;
        final long expires = Tag.now() + RESUME_MEMORY_MILLIS;

        Resume(Tag tag) {
            this.tag = tag;
            this.seconds = Math.max(RESUME_MIN_SECONDS, tag.secondsLeft());
        }
    }

    private final RelogFyPlugin plugin;
    private final Map<UUID, Kick> kicks = new ConcurrentHashMap<>();
    private final Map<UUID, Absent> absent = new ConcurrentHashMap<>();
    private final Map<UUID, Resume> resume = new ConcurrentHashMap<>();
    /** Of bodies whose owner comes back with a new id. */
    private final Map<UUID, Double> healths = new ConcurrentHashMap<>();
    /** Whether he came back in time is decided once, whatever thread asks. */
    private final Object fate = new Object();
    private final Map<UUID, Death> killing = new ConcurrentHashMap<>();
    /** Fines to tell about on the next join. */
    private final Map<UUID, String> fined = new ConcurrentHashMap<>();
    private volatile long stopSeen = Long.MIN_VALUE / 2;

    public LeaveService(RelogFyPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isKilling(UUID player) {
        return killing.containsKey(player);
    }

    // ---------------------------------------------------------- how he left

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onKick(PlayerKickEvent event) {
        kicks.put(event.getPlayer().getUniqueId(), new Kick(Compat.kickCause(event), String.valueOf(event.getReason())));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsole(ServerCommandEvent event) {
        watchStop(event.getSender(), event.getCommand());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        watchStop(event.getPlayer(), event.getMessage());
    }

    /** On Spigot nothing else says that the kick of everybody is a restart. */
    private void watchStop(CommandSender sender, String command) {
        String label = command.trim().replaceFirst("^/", "").split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        label = label.substring(label.indexOf(':') + 1);
        if ((label.equals("stop") || label.equals("restart"))
                && (!(sender instanceof Player) || sender.isOp() || sender.hasPermission("bukkit.command." + label)
                || sender.hasPermission("minecraft.command." + label))) {
            stopSeen = Tag.now();
        }
    }

    private static boolean listed(List<String> list, Kick kick) {
        String text = kick.text.toLowerCase(Locale.ROOT);
        for (String s : list) {
            if (CAUSE_NAME.matcher(s).matches() ? s.equals(kick.cause) : text.contains(s.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** @return null when the server is stopping */
    private LeaveKind kind(PlayerQuitEvent event) {
        Kick kick = kicks.remove(event.getPlayer().getUniqueId());
        if (kick != null && Tag.now() - kick.time > KICK_MEMORY_MILLIS) {
            kick = null;
        }
        if (Compat.stopping() || Tag.now() - stopSeen < STOP_MEMORY_MILLIS
                || kick != null && kick.cause.equals("RESTART_COMMAND")) {
            return null;
        }
        String reason = Compat.quitReason(event);
        if (kick != null) {
            String text = kick.text.toLowerCase(Locale.ROOT);
            if (kick.cause.equals("TIMEOUT") || text.contains("disconnect.timeout") || text.equals("timed out")) {
                return LeaveKind.TIMEOUT;
            }
            if (kick.cause.equals("DUPLICATE_LOGIN") || text.contains("duplicate_login") || text.equals("you logged in from another location")) {
                return LeaveKind.ERROR; // a lost connection replaced by a new one, or a trick: the second client may never come in
            }
            return listed(plugin.settings().kickAsQuit, kick) ? LeaveKind.QUIT
                    : listed(plugin.settings().kickAsError, kick) ? LeaveKind.ERROR : LeaveKind.KICK;
        }
        switch (reason) {
            case "TIMED_OUT":
                return LeaveKind.TIMEOUT;
            case "KICKED": // without a kick event: another client came in under the same name (1.20.2+)
            case "ERRONEOUS_STATE":
                return LeaveKind.ERROR;
            default:
                return LeaveKind.QUIT;
        }
    }

    // ---------------------------------------------------------------- leaving

    /** Early, while other plugins still have their data of the player. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        LeaveKind kind = kind(event);
        Tag fight = plugin.combat().get(id);
        Tag tag = fight == null ? null : fight.copy();
        plugin.combat().untag(player, RelogUntagEvent.Reason.LEFT);
        plugin.display().forget(id);
        plugin.restrictions().forget(id);
        plugin.newbies().quit(player);
        if (tag == null || kind == null || player.isDead() || player.hasPermission("relogfy.bypass.leave")) {
            return;
        }
        Settings s = plugin.settings();
        Settings.Leave rule = s.leave.get(kind);
        LeaveMode mode = rule.mode;
        if (tag.opponent() == null && !s.punishMobCombat
                || s.forgiveIfOpponentLeft && tag.opponent() != null && Bukkit.getPlayer(tag.opponent()) == null) {
            mode = LeaveMode.NONE;
        }
        RelogLeaveEvent leave = new RelogLeaveEvent(player, tag.opponent(), kind, mode);
        Bukkit.getPluginManager().callEvent(leave);
        if (leave.isCancelled()) {
            return;
        }
        if (leave.getMode() != LeaveMode.NONE) {
            plugin.actions().run(s.onLeave, player, tag.opponent(), plugin.combat().values(tag));
        }
        switch (leave.getMode()) {
            case KILL:
                plugin.stats().addLog(id, tag.name);
                punish(player, tag, rule, player.getLocation());
                announce("leave.broadcast-kill", tag.name, plugin.combat().opponentName(tag), 0);
                killNow(player, tag);
                return;
            case NPC:
                plugin.stats().addLog(id, tag.name);
                punish(player, tag, rule, player.getLocation());
                absent.put(id, new Absent(tag.name, player.getLocation(), tag, rule, s.npcSeconds, true, s.npcKill));
                if (!plugin.bodies().leave(player, tag, s.npcSeconds, s.npcKill)) {
                    absent.remove(id);
                    announce("leave.broadcast-kill", tag.name, plugin.combat().opponentName(tag), 0);
                    killNow(player, tag);
                    return;
                }
                announce("leave.broadcast-npc", tag.name, plugin.combat().opponentName(tag), s.npcSeconds);
                break;
            case GRACE: {
                boolean body = s.graceBody && plugin.bodies().leave(player, tag, s.graceSeconds, s.graceKill);
                absent.put(id, new Absent(tag.name, player.getLocation(), tag, rule, s.graceSeconds, body, s.graceKill));
                announce("leave.broadcast-grace", tag.name, plugin.combat().opponentName(tag), s.graceSeconds);
                break;
            }
            case PUNISH:
                plugin.stats().addLog(id, tag.name);
                punish(player, tag, rule, player.getLocation());
                announce("leave.broadcast-punish", tag.name, plugin.combat().opponentName(tag), 0);
                break;
            default:
                break;
        }
        resume.put(id, new Resume(tag));
    }

    public void announce(String path, String player, String opponent, int seconds) {
        if (plugin.settings().broadcast && !plugin.messages().plain(path).isEmpty()) {
            plugin.broadcast(plugin.messages().get("prefix") + plugin.messages().get(path, "player", player,
                    "opponent", opponent, "time", String.valueOf(seconds)));
        }
    }

    private void punish(OfflinePlayer player, Tag tag, Settings.Leave rule, Location at) {
        Settings s = plugin.settings();
        if (rule.money) {
            double taken = plugin.money().take(player, s.fine, s.fineCurrency);
            if (taken > 0D) {
                fined.put(tag.id, plugin.money().format(taken, s.fineCurrency));
                double share = taken * s.fineToOpponent;
                if (tag.opponent() != null && share > 0D
                        && plugin.money().give(Bukkit.getOfflinePlayer(tag.opponent()), share, s.fineCurrency)) {
                    Player enemy = Bukkit.getPlayer(tag.opponent());
                    if (enemy != null) {
                        plugin.messages().send(enemy, "leave.opponent-money", "player", tag.name,
                                "money", plugin.money().format(share, s.fineCurrency));
                    }
                }
            }
        }
        if (rule.commands) {
            plugin.actions().run(s.fineCommands, player instanceof Player ? (Player) player : null, tag.id, tag.opponent(),
                    Actions.place(at, plugin.combat().values(tag)));
        }
    }

    private void killNow(Player player, Tag tag) {
        Player enemy = tag.opponent() == null ? null : Bukkit.getPlayer(tag.opponent());
        player.closeInventory(); // items on the cursor and in the crafting grid must drop too
        killing.put(tag.id, Death.DROPS);
        try {
            if (enemy != null && !Compat.setKiller(player, enemy) && !plugin.sched().isFolia() && player.getHealth() > 1D) {
                player.setNoDamageTicks(0); // Spigot: a scratch is the only way to name the killer
                player.damage(0.01D, enemy);
            }
            if (player.getHealth() > 0D) {
                player.setHealth(0D);
            }
        } finally {
            killing.remove(tag.id);
        }
        plugin.kills().count(tag.id, tag.name, tag.opponent(), tag.opponentName(), true, player.getLocation());
    }

    /** The player has a new id and is about to come back with it: his body goes first, otherwise its items would be there twice. */
    public boolean move(UUID from, UUID to) {
        Double kept = healths.remove(from); // moved once already
        double health = kept != null ? kept : plugin.bodies().take(from);
        if (health >= 0D) {
            healths.put(to, health);
        }
        synchronized (fate) {
            Absent was = absent.remove(from);
            if (was != null) {
                absent.put(to, was);
            }
        }
        Resume r = resume.remove(from);
        if (r != null) {
            resume.put(to, r);
        }
        String fine = fined.remove(from);
        if (fine != null) {
            fined.put(to, fine);
        }
        return plugin.pending().move(from, to) | health >= 0D;
    }

    /** Called every second on the global thread. */
    public void tick() {
        long now = Tag.now();
        for (Map.Entry<UUID, Absent> e : absent.entrySet()) {
            Absent a = e.getValue();
            if (a.until <= now && !a.body) {
                if (a.killAfter) {
                    late(e.getKey(), a.name, a.tag);
                } else {
                    absent.remove(e.getKey());
                }
            } else if (a.until + 5000L <= now) {
                absent.remove(e.getKey()); // the body has settled it
            }
        }
        resume.values().removeIf(r -> r.expires <= now);
        kicks.values().removeIf(k -> now - k.time > KICK_MEMORY_MILLIS);
    }

    /** Did not come back in time: dies on the next join, the opponent gets the kill now. */
    void late(UUID id, String name, Tag tag) {
        Absent a;
        synchronized (fate) {
            a = absent.remove(id);
            if (a == null || !plugin.pending().put(id, Pending.Kind.KILL)) {
                return;
            }
        }
        if (a.rule.mode == LeaveMode.GRACE) { // in the npc mode it was done at once
            plugin.stats().addLog(id, name);
            punish(Bukkit.getOfflinePlayer(id), tag, a.rule, a.at);
        }
        announce("leave.broadcast-grace-over", name, plugin.combat().opponentName(tag), 0);
        plugin.kills().count(id, name, tag.opponent(), tag.opponentName(), true, a.at);
    }

    // ------------------------------------------------------------ coming back

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        plugin.newbies().join(player);
        Absent was;
        synchronized (fate) {
            was = absent.remove(id);
        }
        Double kept = healths.remove(id);
        double health = kept != null ? kept : plugin.bodies().take(id);
        String fine = fined.remove(id);
        if (fine != null) {
            plugin.sched().entityLater(player, () -> plugin.messages().send(player, "leave.punished-money", "money", fine), 20L);
        }
        Pending.Kind kind = plugin.pending().get(id);
        if (kind != null) {
            resume.remove(id);
            settle(player, kind);
            return;
        }
        if (health >= 0D && !player.isDead()) {
            player.setHealth(Math.max(0.5D, Math.min(health, Compat.maxHealth(player))));
        }
        Resume r = resume.remove(id);
        if (r != null && r.expires > Tag.now() && !player.isDead()) {
            // at once: half a second without the rules is enough for a command that takes him away
            plugin.combat().tag(player, r.tag.opponent(), r.tag.opponentName(),
                    r.tag.cause() == null ? TagCause.API : r.tag.cause(), r.seconds);
            plugin.cooldowns().show(player);
            if (was != null) {
                plugin.messages().send(player, "leave.returned");
            }
        }
    }

    private void settle(Player player, Pending.Kind kind) {
        UUID id = player.getUniqueId();
        if (kind == Pending.Kind.LOST_ITEMS) {
            // The order matters: the mark goes away only after the empty inventory is on the disk.
            // all but the title tags of Systematic: the body never dropped them, so they are still his
            PlayerInventory inv = player.getInventory();
            for (int slot : Systematic.lost(inv.getContents(), Systematic::isTitleTag)) {
                inv.setItem(slot, null); // the armour and the second hand are in the contents too
            }
            if (!Systematic.isTitleTag(player.getItemOnCursor())) {
                player.setItemOnCursor(new ItemStack(Material.AIR));
            }
            player.setTotalExperience(0);
            player.setLevel(0);
            player.setExp(0F);
            for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
                player.removePotionEffect(effect.getType());
            }
            player.saveData();
            plugin.pending().remove(id);
        }
        plugin.sched().entityLater(player, () -> {
            if (!player.isOnline()) {
                return; // the mark, if any, waits for the next time
            }
            if (!player.isDead()) {
                killing.put(id, kind == Pending.Kind.KILL ? Death.DROPS : kind == Pending.Kind.DIED ? Death.KEEP : Death.EMPTY);
                try {
                    player.setHealth(0D);
                } finally {
                    killing.remove(id);
                }
            }
            if (kind != Pending.Kind.LOST_ITEMS) {
                player.saveData(); // the same order: first the player, then the mark
                plugin.pending().remove(id);
            }
            plugin.messages().send(player, kind == Pending.Kind.KILL ? "leave.died-late" : "leave.died-body");
        }, 2L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onOwnDeath(PlayerDeathEvent event) {
        Death death = killing.get(event.getEntity().getUniqueId());
        if (death == null) {
            return;
        }
        if (plugin.settings().broadcast || death != Death.DROPS) {
            event.setDeathMessage(null); // there is a message of our own
        }
        if (death == Death.DROPS) {
            if (event.getKeepInventory() && plugin.settings().ignoreKeepInventory) {
                event.setKeepInventory(false);
                event.setKeepLevel(false);
                event.getDrops().clear();
                for (ItemStack item : event.getEntity().getInventory().getContents()) {
                    if (item != null && item.getType() != Material.AIR && !Compat.vanishes(item)) {
                        event.getDrops().add(item.clone());
                    }
                }
                event.setDroppedExp(Math.min(100, event.getEntity().getLevel() * 7));
            }
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        // EMPTY: everything was taken before, only his title tags are left, and they must not vanish with the death
        event.setKeepInventory(true);
        event.setKeepLevel(death == Death.KEEP);
    }
}
