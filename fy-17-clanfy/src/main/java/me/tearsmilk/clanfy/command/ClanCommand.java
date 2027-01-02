package me.tearsmilk.clanfy.command;

import me.tearsmilk.clanfy.ClanFyPlugin;
import me.tearsmilk.clanfy.core.Book;
import me.tearsmilk.clanfy.core.Clan;
import me.tearsmilk.clanfy.core.Clans.Answer;
import me.tearsmilk.clanfy.core.Invites;
import me.tearsmilk.clanfy.core.Rules;
import me.tearsmilk.clanfy.util.Login;
import me.tearsmilk.clanfy.util.Numbers;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** /clan */
public final class ClanCommand implements TabExecutor, Listener {

    private static final List<String> WORDS = List.of("help", "create", "list", "members", "invite", "accept", "deny", "kick", "deputy", "leave", "money", "invest", "withdraw", "take", "sethome", "home", "chat",
            "glow", "pvp", "newleader", "delete");
    private static final List<String> ADMIN = List.of("info", "delete", "points", "level", "treasury", "reload");

    private final ClanFyPlugin plugin;
    private final Invites invites = new Invites();

    public ClanCommand(ClanFyPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String path, String... values) {
        plugin.messages().send(s, path, values);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (what.equals("admin")) {
            if (s.hasPermission("clanfy.admin")) {
                admin(s, a);
            } else {
                say(s, "general.no-permission");
            }
            return true;
        }
        if (!(s instanceof Player p)) {
            say(s, "general.only-players");
            return true;
        }
        String one = a.length > 1 ? a[1] : null;
        switch (what) {
            case "" -> plugin.menus().open(p);
            case "help" -> plugin.messages().sendList(p, "help");
            case "list" -> plugin.menus().list(p, 0);
            case "create" -> {
                if (one == null) {
                    plugin.askName(p);
                } else {
                    plugin.askToCreate(p, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                }
            }
            case "accept", "deny" -> answer(p, one, what.equals("accept"));
            case "confirm" -> plugin.confirm().answer(p, one, true);
            case "cancel" -> {
                if (one == null && plugin.talk().forget(p)) {
                    say(p, "create.cancelled");
                } else {
                    plugin.confirm().answer(p, one, false);
                }
            }
            case "members", "money", "glow" -> {
                if (mine(p) != null) {
                    switch (what) {
                        case "members" -> plugin.menus().members(p);
                        case "money" -> plugin.menus().treasury(p);
                        default -> plugin.menus().armor(p);
                    }
                }
            }
            case "invest", "withdraw", "take" -> {
                long sum = one == null ? -1 : Numbers.whole(String.join("", Arrays.copyOfRange(a, 1, a.length)));
                if (one == null) {
                    say(p, "general.usage", "usage", "/clan " + what + " 1000");
                } else if (sum < 1) {
                    say(p, "general.bad-sum");
                } else if (what.equals("invest")) {
                    plugin.invest(p, sum);
                } else {
                    plugin.withdraw(p, sum);
                }
            }
            case "invite" -> invite(p, one);
            case "kick" -> {
                if (one == null) {
                    say(p, "general.usage", "usage", "/clan kick " + plugin.messages().raw("general.nick", "<name>"));
                } else {
                    member(p, one, id -> plugin.kick(p, id));
                }
            }
            case "deputy" -> {
                if (one == null) {
                    say(p, "general.usage", "usage", "/clan deputy " + plugin.messages().raw("general.nick", "<name>"));
                } else {
                    member(p, one, id -> plugin.toggleDeputy(p, id));
                }
            }
            case "leave" -> plugin.leave(p);
            case "newleader" -> pass(p, one);
            case "delete" -> delete(p);
            case "pvp" -> plugin.togglePeace(p);
            case "chat" -> {
                if (mine(p) != null) {
                    if (one != null) {
                        plugin.talk().sayOnce(p, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                    } else {
                        say(p, plugin.talk().toggle(p) ? "chat.toggled-on" : "chat.toggled-off");
                    }
                }
            }
            case "sethome" -> plugin.setSpot(p, one == null ? 1 : number(one));
            case "home" -> {
                if (one == null && mine(p) != null && mine(p).spots().isEmpty()) {
                    say(p, "spot.not-set", "n", "1");
                } else {
                    plugin.toSpot(p, one == null ? 1 : number(one));
                }
            }
            default -> say(p, "general.unknown");
        }
        return true;
    }

    private static int number(String text) {
        return text.matches("\\d{1,3}") ? Integer.parseInt(text) : 0;
    }

    /** His clan; null after he was told that he has none. */
    private Clan mine(Player p) {
        Clan c = plugin.book().of(p.getUniqueId());
        if (c == null) {
            plugin.say(p, Answer.NO_CLAN);
        }
        return c;
    }

    /** A member by his name. Somebody who is here has it for sure; of those who are away only the last one is known. */
    private void member(Player p, String name, Consumer<UUID> then) {
        Clan c = mine(p);
        if (c == null) {
            return;
        }
        Player here = Bukkit.getPlayerExact(name);
        if (here != null && c.has(here.getUniqueId())) {
            then.accept(here.getUniqueId());
            return;
        }
        List<UUID> all = c.everybody().stream().filter(id -> !name.equals("?") && plugin.book().name(id).equalsIgnoreCase(name)).toList();
        if (all.size() == 1) {
            then.accept(all.get(0));
        } else {
            plugin.say(p, all.isEmpty() ? Answer.NOT_MEMBER : Answer.TWO_NAMES);
        }
    }

    /** What somebody has typed, before it goes into a text: nothing in it may be read as a colour or a placeholder. */
    private static String typed(String text) {
        String out = text.replaceAll("[^\\p{L}\\p{N}_.*-]", "");
        return out.length() > 20 ? out.substring(0, 20) : out;
    }

    // ---------------------------------------------------------------- invitations

    private void invite(Player p, String name) {
        Answer a = plugin.clans().canInvite(p.getUniqueId());
        if (a != Answer.DONE) {
            plugin.say(p, a);
            return;
        }
        if (name == null) {
            say(p, "general.usage", "usage", "/clan invite " + plugin.messages().raw("general.nick", "<name>"));
            return;
        }
        Player to = Bukkit.getPlayerExact(name);
        if (to == null || !p.canSee(to) || !Login.passed(to)) {
            say(p, "general.not-here", "player", typed(name));
        } else if (to.equals(p)) {
            plugin.say(p, Answer.SELF);
        } else if (plugin.book().of(to.getUniqueId()) != null) {
            say(p, "invite.busy", "player", to.getName());
        } else {
            Clan c = plugin.book().of(p.getUniqueId());
            if (!invites.ask(to.getUniqueId(), c.id(), System.currentTimeMillis(), plugin.answerSeconds() * 1000)) {
                say(p, "invite.again", "player", to.getName());
                return;
            }
            String n = String.valueOf(plugin.answerSeconds());
            say(p, "invite.sent", "player", to.getName(), "n", n);
            say(to, "invite.got", "player", p.getName(), "clan", c.name(), "n", n);
            to.sendMessage(plugin.confirm().button(to, "invite.accept", "/clan accept " + c.name(), "clan", c.name()).append(Component.text("  ")).append(plugin.confirm().button(to, "invite.deny", "/clan deny " + c.name(), "clan", c.name())));
            plugin.sound(to, "request");
        }
    }

    private void answer(Player p, String name, boolean yes) {
        long now = System.currentTimeMillis();
        List<Long> open = invites.of(p.getUniqueId(), now);
        Clan c = name != null ? plugin.book().named(name) : open.isEmpty() ? null : plugin.book().clan(open.get(open.size() - 1));
        if (c == null || !open.contains(c.id())) {
            say(p, "invite.none");
        } else if (yes) {
            plugin.join(p, c.id());
            if (plugin.book().of(p.getUniqueId()) != null) { // when the clan is full he can try again
                invites.forget(p.getUniqueId());
            }
        } else {
            invites.take(p.getUniqueId(), c.id(), now);
            say(p, "invite.denied");
            for (UUID id : c.everybody()) { // those who can have asked him
                Player to = plugin.clans().may(id, Rules.Right.INVITE) ? Bukkit.getPlayer(id) : null;
                if (to != null) {
                    say(to, "invite.denied-other", "player", p.getName());
                }
            }
        }
    }

    // ---------------------------------------------------------------- things that need a second yes

    private void pass(Player p, String name) {
        Clan c = plugin.book().of(p.getUniqueId());
        if (name == null && c != null && c.leader().equals(p.getUniqueId())) {
            say(p, "general.usage", "usage", "/clan newleader " + plugin.messages().raw("general.nick", "<name>"));
        } else if (c == null || !c.leader().equals(p.getUniqueId())) {
            plugin.say(p, c == null ? Answer.NO_CLAN : Answer.NOT_LEADER);
        } else {
            member(p, name, id -> askToPass(p, id));
        }
    }

    /** The question in the chat before a clan is passed on. */
    public void askToPass(Player p, UUID to) {
        Answer a = plugin.clans().canPass(p.getUniqueId(), to);
        if (a != Answer.DONE) {
            plugin.say(p, a);
        } else {
            plugin.confirm().ask(p, "confirm.leader", () -> plugin.pass(p, to), "player", plugin.book().name(to));
        }
    }

    private void delete(Player p) {
        Clan c = mine(p);
        if (c != null && !c.leader().equals(p.getUniqueId())) {
            plugin.say(p, Answer.NOT_LEADER);
        } else if (c != null) {
            plugin.confirm().ask(p, "confirm.delete", () -> plugin.delete(p), "clan", c.name());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        invites.forget(e.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- admins

    private void admin(CommandSender s, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (what.equals("reload")) {
            say(s, plugin.reloadAll() ? "general.reloaded" : "general.reloaded-errors");
            return;
        }
        if (a.length < 3 || !ADMIN.contains(what)) {
            plugin.messages().sendList(s, "admin.help");
            return;
        }
        Clan c = plugin.book().named(a[2]);
        if (c == null) {
            say(s, "admin.no-clan");
        } else if (what.equals("info")) {
            plugin.messages().sendList(s, "admin.info", "clan", c.name(), "level", String.valueOf(c.level()), "points", ClanFyPlugin.number(c.points()), "treasury", plugin.money(c.treasury()),
                    "leader", plugin.book().name(c.leader()), "count", String.valueOf(c.members().size()), "places", String.valueOf(plugin.rules().places(c)),
                    "hours", String.format(Locale.ROOT, "%.1f", plugin.book().played(c.id()) / 3600D));
        } else if (what.equals("delete")) {
            Answer done = plugin.clans().delete(c, s.getName());
            if (done == Answer.DONE) {
                plugin.deleted(c);
                say(s, "admin.deleted", "clan", c.name());
            } else {
                plugin.say(s, done);
            }
        } else {
            long n = a.length > 3 ? a[3].equals("0") ? 0 : Numbers.whole(a[3]) : -1;
            if (n < 0 || n > Book.MOST || what.equals("level") && (n < 1 || n > plugin.rules().levels().size() + 1)) {
                say(s, "general.bad-sum");
                return;
            }
            Answer done = plugin.clans().set(c, what, n);
            if (done == Answer.DONE) {
                plugin.changedByAdmin(c.id());
                say(s, "admin.set", "clan", c.name(), "what", what, "n", ClanFyPlugin.number(n));
            } else {
                plugin.say(s, done);
            }
        }
    }

    // ---------------------------------------------------------------- TAB

    private static List<String> start(Stream<String> all, String typed) {
        return all.filter(x -> x.toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT))).sorted().toList();
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        boolean admin = s.hasPermission("clanfy.admin");
        String last = a[a.length - 1];
        if (a.length == 1) {
            return start(admin ? Stream.concat(WORDS.stream(), Stream.of("admin")) : WORDS.stream(), last);
        }
        String what = a[0].toLowerCase(Locale.ROOT);
        if (what.equals("admin")) {
            return !admin ? List.of() : a.length == 2 ? start(ADMIN.stream(), last)
                    : a.length == 3 && !a[1].equalsIgnoreCase("reload") ? start(plugin.book().all().stream().map(Clan::name), last) : List.of();
        }
        if (a.length != 2 || !(s instanceof Player p)) {
            return List.of();
        }
        Clan c = plugin.book().of(p.getUniqueId());
        return switch (what) {
            case "invite" -> start(Bukkit.getOnlinePlayers().stream().filter(x -> p.canSee(x) && plugin.book().of(x.getUniqueId()) == null).map(Player::getName), last);
            case "kick", "newleader", "deputy" -> c == null ? List.of() : start(c.members().stream().map(plugin.book()::name), last);
            case "accept", "deny" -> start(invites.of(p.getUniqueId(), System.currentTimeMillis()).stream().map(plugin.book()::clan).filter(x -> x != null).map(Clan::name), last);
            case "home", "sethome" -> start(Stream.iterate(1, n -> n <= plugin.rules().spotHours().size(), n -> n + 1).map(String::valueOf), last);
            default -> List.of();
        };
    }
}
