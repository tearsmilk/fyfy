package me.tearsmilk.startyfy.premium;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.auth.Account;
import me.tearsmilk.startyfy.auth.Accounts;
import me.tearsmilk.startyfy.auth.AuthModule;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.identity.Identities;
import me.tearsmilk.startyfy.identity.Move;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.net.Proxies;
import me.tearsmilk.startyfy.net.Tap;
import me.tearsmilk.startyfy.service.Licences;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Binds a name to a Minecraft licence: afterwards only that licence gets in under the name, and without a password. */
public final class PremiumModule extends Module implements Listener, Licences {

    private Doorman doorman;
    private Tap tap;
    private volatile int linkMinutes;

    public PremiumModule(StartyFyPlugin plugin) {
        super(plugin, "premium");
    }

    @Override
    protected String unable() {
        if (Bukkit.getOnlineMode()) {
            return "premium.unable-online";
        }
        if (Proxies.name() != null) {
            return "premium.unable-proxy";
        }
        if (!Channels.identities()) {
            return "premium.unable-uuid";
        }
        return plugin.modules().on("auth") ? null : "premium.unable-auth";
    }

    @Override
    protected void reload(Problems problems) {
        linkMinutes = Math.max(1, Math.min(60, conf().getInt("link-minutes")));
        if (doorman != null) {
            settings();
        }
    }

    private void settings() {
        doorman.timeoutSeconds = Math.max(5, Math.min(25, conf().getInt("timeout-seconds")));
        doorman.perMinute = Math.max(3, conf().getInt("checks-per-minute"));
        doorman.checkIp = conf().getBoolean("check-ip");
        doorman.passwordWhenDown = conf().getBoolean("password-when-servers-are-down");
        doorman.followRenames = conf().getBoolean("follow-renames");
        doorman.protectFresh = conf().getBoolean("protect-licence-names");
    }

    @Override
    protected void enable() {
        try {
            Accounts accounts = ((AuthModule) plugin.modules().get("auth")).accounts();
            doorman = new Doorman(plugin, accounts, bonds(accounts));
            settings();
            tap = new Tap("startyfy_login", null, () -> new LoginHandler(doorman));
            if (!tap.open()) {
                plugin.sched().globalLater(this::openLate, 1L); // the port opens after the plugins have started
            }
        } catch (IOException | ReflectiveOperationException | GeneralSecurityException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        if (!me.tearsmilk.startyfy.net.Profiles.official()) {
            plugin.getLogger().warning("Licences are checked by a server of your own: " + System.getProperty("startyfy.session-server"));
        }
        plugin.licences(this);
        Bonds bonds = doorman.bonds;
        plugin.identities().bonding(m -> bind(bonds, m));
        listen(this);
        every(20L * 60, doorman::clean);
        command("premium", "license", "licence").everyone().run(this::command).complete(this::words);
        plugin.placeholders().add("premium", (p, rest) -> p == null || p.getName() == null ? "" : bound(p.getName()) ? "yes" : "no");
    }

    private Bonds bonds(Accounts accounts) throws IOException {
        Bonds bonds = new Bonds(new File(plugin.getDataFolder(), "data/premium.txt"));
        int[] old = bonds.replace(new File(plugin.getDataFolder(), "data/licences.txt"), name -> accounts.get(name) != null && accounts.get(name).hasPassword());
        if (old != null) {
            plugin.getLogger().warning("Bound names get the UUID of their licence now, so the old bindings are over: " + old[0] + " players log in with their password and bind again with /premium link. "
                    + old[1] + " names have no password or a renamed licence, they stay bound. The old list: data/licences-old.txt");
        }
        for (Map.Entry<String, UUID> e : plugin.identities().links().entrySet()) { // somebody has deleted the list, the players have their new UUIDs
            if (bonds.of(e.getKey()) == null) {
                bonds.add(new Bond(e.getKey(), e.getValue(), e.getKey(), System.currentTimeMillis()));
            }
        }
        return bonds;
    }

    /** The last step of a move. */
    private void bind(Bonds bonds, Move m) throws IOException {
        if (m.unlink) {
            bonds.remove(m.name);
            return;
        }
        Bond b = bonds.of(m.name);
        if (b == null && !bonds.add(new Bond(m.name, m.to, m.licenceName, System.currentTimeMillis())) || b != null && !b.licence.equals(m.to)) {
            throw new IOException("the licence " + m.to + " or the name " + m.name + " is bound to another one");
        }
    }

    private void openLate() {
        try {
            if (tap != null && !tap.open()) {
                plugin.getLogger().severe("The network of this server was not found: bound names cannot join.");
            }
        } catch (ReflectiveOperationException e) {
            plugin.trouble("The network of this server is unknown, bound names cannot join", e);
        }
    }

    @Override
    protected void disable() {
        plugin.licences(null);
        plugin.identities().bonding(null);
        if (tap != null) {
            tap.close();
            tap = null;
        }
        if (doorman != null) {
            doorman.stop();
            doorman = null;
        }
    }

    // ---------------------------------------------------------------- the second line: whatever happened on the network

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        Doorman d = doorman;
        try {
            if (d != null && d.bonds.of(event.getName()) != null && d.arrival(event.getName(), Channels.ip(new java.net.InetSocketAddress(event.getAddress(), 0))) == null) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, d.text("premium.not-licence", "name", event.getName()));
            }
        } catch (RuntimeException | LinkageError e) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, plugin.messages().get("gate.closed"));
            plugin.trouble("Licence check of " + event.getName(), e);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (doorman != null && bound(p.getName()) && !proven(p) && !Boolean.FALSE.equals(doorman.arrival(p.getName(), Channels.ip(p)))) {
            p.kickPlayer(doorman.text("premium.not-licence", "name", p.getName()));
        }
    }

    /** For the owner: what the server has made of the login. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoined(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (doorman != null && bound(p.getName())) {
            boolean right = p.getUniqueId().equals(licence(p.getName()));
            plugin.getLogger().log(right ? java.util.logging.Level.INFO : java.util.logging.Level.WARNING, p.getName() + " is in the world with the UUID " + p.getUniqueId()
                    + (right ? ", the one of his licence" : ", but his licence is " + licence(p.getName())) + ", things of before: " + p.hasPlayedBefore());
        }
    }

    @EventHandler
    public void onReady(PlayerReadyEvent event) {
        String note = doorman == null ? null : doorman.note(event.getPlayer().getName());
        if (note != null) {
            plugin.messages().send(event.getPlayer(), note, "name", event.getPlayer().getName());
        }
    }

    @Override
    public boolean proven(Player player) {
        io.netty.channel.Channel c = Channels.of(player);
        return c != null && player.getName().equals(c.attr(LoginHandler.PROVEN).get());
    }

    @Override
    public boolean arriving(String name, String ip) {
        Doorman d = doorman;
        return d != null && Boolean.TRUE.equals(d.arrival(name, ip));
    }

    @Override
    public boolean bound(String name) {
        Doorman d = doorman;
        return d != null && d.bonds.of(name) != null;
    }

    @Override
    public java.util.UUID licence(String name) {
        Doorman d = doorman;
        Bond b = d == null ? null : d.bonds.of(name);
        return b == null ? null : b.licence;
    }

    // ---------------------------------------------------------------- commands

    private Collection<String> words(CommandSender s, String[] args) {
        boolean admin = s.hasPermission("startyfy.premium.admin");
        if (args.length == 1) {
            return admin ? Arrays.asList("link", "status", "cancel", "unlink", "list", "info") : Arrays.asList("link", "status", "cancel");
        }
        return admin && args.length == 2 && (args[0].equals("unlink") || args[0].equals("info")) ? null : Collections.emptyList();
    }

    private void command(CommandSender s, String[] args) {
        String word = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        if (word.equals("unlink") || word.equals("list") || word.equals("info")) {
            if (!s.hasPermission("startyfy.premium.admin")) {
                plugin.messages().send(s, "command.no-permission", "permission", "startyfy.premium.admin");
            } else if (word.equals("list")) {
                list(s, args);
            } else if (args.length < 2) {
                throw new Commands.Usage();
            } else if (word.equals("info")) {
                info(s, args[1]);
            } else {
                unlink(s, args[1], args.length > 2 && args[2].equalsIgnoreCase("force"));
            }
            return;
        }
        if (!(s instanceof Player)) {
            throw new Commands.Usage();
        }
        Player p = (Player) s;
        Bond b = doorman.bonds.of(p.getName());
        switch (word) {
            case "link":
                link(p, b, args.length > 1 && (args[1].equalsIgnoreCase("confirm") || args[1].equalsIgnoreCase("да")));
                break;
            case "cancel":
                doorman.cancel(p.getName());
                plugin.messages().send(p, "premium.cancelled");
                break;
            case "status": {
                Pending q = doorman.pending(p.getName());
                if (b != null) {
                    plugin.messages().send(p, "premium.status-bound", "name", b.name, "licence", b.licenceName);
                } else if (q != null) {
                    plugin.messages().send(p, "premium.status-pending", "time", plugin.messages().time((q.until - System.currentTimeMillis()) / 1000));
                } else {
                    plugin.messages().send(p, "premium.status-free");
                }
                break;
            }
            default:
                throw new Commands.Usage();
        }
    }

    private void link(Player p, Bond b, boolean sure) {
        Account a = ((AuthModule) plugin.modules().get("auth")).accounts().get(p.getName());
        if (b != null) {
            plugin.messages().send(p, "premium.status-bound", "name", b.name, "licence", b.licenceName);
        } else if (!plugin.logins().passed(p) || a == null || !a.hasPassword()) {
            plugin.messages().send(p, "premium.link-login");
        } else if (!sure) {
            plugin.messages().sendList(p, "premium.link-about");
        } else {
            long fight = plugin.travel().fighting(p);
            if (fight > 0) { // the kick must not save him
                plugin.messages().send(p, "travel.combat", "time", plugin.messages().time(fight));
                return;
            }
            plugin.getLogger().info(p.getName() + " (" + p.getUniqueId() + ", " + Channels.ip(p) + ") wants to bind his licence and is kicked for that, he has " + linkMinutes + " min");
            doorman.request(p.getName(), p.getUniqueId(), Channels.ip(p), linkMinutes);
            String text = doorman.text("premium.link-now", "name", p.getName(), "minutes", String.valueOf(linkMinutes));
            plugin.sched().entityLater(p, () -> p.kickPlayer(text), 1L);
        }
    }

    private void unlink(CommandSender s, String name, boolean force) {
        Bond b = doorman.bonds.of(name);
        if (b == null) {
            plugin.messages().send(s, "premium.no-bond", "name", Messages.literal(name));
            return;
        }
        Account a = ((AuthModule) plugin.modules().get("auth")).accounts().get(b.name);
        if ((a == null || !a.hasPassword()) && !force) {
            plugin.messages().send(s, "premium.unlink-no-password", "name", b.name);
            return;
        }
        Bonds bonds = doorman.bonds;
        Player here = Bukkit.getPlayerExact(b.name);
        if (here != null) {
            plugin.sched().entityLater(here, () -> here.kickPlayer(plugin.messages().get("premium.unlink-kick", "name", b.name)), 1L);
        }
        plugin.work(() -> {
            try {
                if (b.licence.equals(plugin.identities().linked(b.name))) {
                    UUID before = plugin.identities().previous(b.licence);
                    plugin.identities().move(b.name, b.licence, before == null ? Identities.offline(b.name) : before, true, b.licenceName);
                } else {
                    bonds.remove(b.name);
                }
                plugin.getLogger().info("The name " + b.name + " was unbound from the licence " + b.licence + " by " + s.getName());
                plugin.messages().send(s, "premium.unlinked", "name", b.name);
            } catch (Identities.Refused e) {
                plugin.messages().send(s, e.key.equals("identity.banned") || e.key.equals("identity.broken") || e.key.equals("identity.not-yet") ? e.key : "premium.unlink-busy", "name", b.name);
            } catch (IOException | RuntimeException e) {
                plugin.trouble("Unbinding " + b.name, e);
                plugin.messages().send(s, "command.error");
            }
        });
    }

    private static String date(long time) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(time));
    }

    private void info(CommandSender s, String name) {
        Bond b = doorman.bonds.of(name);
        if (b == null) {
            plugin.messages().send(s, "premium.no-bond", "name", Messages.literal(name));
        } else {
            plugin.messages().send(s, "premium.line", "name", b.name, "licence", b.licenceName, "uuid", b.licence.toString(), "date", date(b.since));
        }
    }

    private void list(CommandSender s, String[] args) {
        List<Bond> all = new ArrayList<>(doorman.bonds.all());
        all.sort(Comparator.comparing(b -> b.name.toLowerCase(Locale.ROOT)));
        int page = 1;
        try {
            page = args.length > 1 ? Math.max(1, Integer.parseInt(args[1])) : 1;
        } catch (NumberFormatException e) {
            throw new Commands.Usage();
        }
        int pages = Math.max(1, (all.size() + 9) / 10);
        page = Math.min(page, pages);
        plugin.messages().send(s, "premium.list", "count", String.valueOf(all.size()), "page", String.valueOf(page), "pages", String.valueOf(pages));
        for (Bond b : all.subList((page - 1) * 10, Math.min(all.size(), page * 10))) {
            s.sendMessage(plugin.messages().line(s, "premium.line", "name", b.name, "licence", b.licenceName, "uuid", b.licence.toString(), "date", date(b.since)));
        }
    }
}
