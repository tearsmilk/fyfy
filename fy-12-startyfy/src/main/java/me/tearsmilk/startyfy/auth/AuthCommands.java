package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** What the commands of the login do. Passwords only ever go into {@link Hash}. */
final class AuthCommands {

    private final StartyFyPlugin plugin;
    private final AuthModule auth;

    AuthCommands(StartyFyPlugin plugin, AuthModule auth) {
        this.plugin = plugin;
        this.auth = auth;
    }

    private void say(CommandSender to, String key, String... values) {
        plugin.messages().send(to, key, values);
    }

    private interface Slow {
        /** Not on a game thread. @return what happens next on the thread of the player */
        Runnable run() throws IOException;
    }

    /** One at a time for each player, so that nobody can try a thousand passwords in one tick. */
    private void slow(Visitor v, Slow code) {
        if (v.leaving && !v.passed || !v.busy.compareAndSet(false, true)) {
            say(v.player, "auth.wait");
            return;
        }
        plugin.work(() -> {
            Runnable next;
            try {
                next = code.run();
            } catch (IOException | RuntimeException e) {
                plugin.trouble("The login of " + v.name, e);
                next = () -> say(v.player, "command.error");
            }
            Runnable then = next;
            v.busy.set(false);
            plugin.sched().entity(v.player, then);
        });
    }

    /** Whether he may try a password now; tells him or throws him out when not. */
    private boolean mayTry(Visitor v, Account a) {
        long locked = auth.tries().locked(v.name.toLowerCase(Locale.ROOT), v.ip, a != null && a.knows(v.ip));
        if (locked > 0) {
            String text = plugin.messages().get("auth.locked", "time", plugin.messages().time(locked / 1000 + 1));
            if (v.passed) {
                v.player.sendMessage(text);
            } else {
                v.player.kickPlayer(text);
            }
            return false;
        }
        if (v.nextTry > System.currentTimeMillis()) {
            say(v.player, "auth.slower");
            return false;
        }
        return true;
    }

    /** Counts a wrong password. Not on a game thread. */
    private Runnable wrong(Visitor v) {
        auth.tries().wrong(v.name.toLowerCase(Locale.ROOT), v.ip);
        v.wrong++;
        v.nextTry = System.currentTimeMillis() + Math.min(8000, 500L << Math.min(5, v.wrong));
        int left = auth.maxWrong - v.wrong;
        if (left <= 0) {
            return () -> v.player.kickPlayer(plugin.messages().get("auth.wrong-kick"));
        }
        return () -> say(v.player, "auth.wrong", "left", String.valueOf(left));
    }

    void login(Player p, String[] args) {
        Visitor v = auth.visitor(p);
        if (v == null || v.passed) {
            say(p, "auth.already");
            return;
        }
        if (v.captcha != null) {
            auth.remind(v);
            return;
        }
        Account a = auth.accounts().get(v.name);
        if (a == null || !a.hasPassword()) {
            say(p, "auth.not-registered");
            return;
        }
        if (args.length != 1) {
            throw new Commands.Usage();
        }
        if (!mayTry(v, a)) {
            return;
        }
        String password = args[0];
        slow(v, () -> {
            if (password.length() > 100 || !a.name.equals(v.name) || !Hash.check(password, a.hash)) {
                return wrong(v);
            }
            String hash = Hash.old(a.hash, auth.rounds) ? Hash.make(password, auth.rounds) : a.hash;
            if (!auth.accounts().replace(a, a.hash(hash).seen(v.ip, System.currentTimeMillis()))) {
                return () -> say(p, "auth.again"); // the account has just been changed
            }
            auth.tries().right(v.name.toLowerCase(Locale.ROOT), v.ip);
            return () -> auth.pass(v, "auth.in");
        });
    }

    void register(Player p, String[] args) {
        Visitor v = auth.visitor(p);
        if (v == null || v.passed) {
            say(p, "auth.already");
            return;
        }
        if (v.captcha != null) {
            auth.remind(v);
            return;
        }
        Account a = auth.accounts().get(v.name);
        if (a != null && a.hasPassword()) {
            say(p, "auth.registered-already");
            return;
        }
        if (a != null && !a.resetFor(v.ip) || plugin.licences().bound(v.name) || a == null && plugin.identities().unguarded(v.name, p.getUniqueId())) {
            say(p, "auth.no-reset");
            return;
        }
        if (args.length != (auth.repeat ? 2 : 1)) {
            throw new Commands.Usage();
        }
        if (auth.repeat && !args[0].equals(args[1])) {
            say(p, "auth.not-same");
            return;
        }
        String bad = auth.rules().wrong(v.name, args[0]);
        if (bad != null) {
            say(p, bad, "min", String.valueOf(auth.rules().min), "max", String.valueOf(auth.rules().max));
            return;
        }
        String password = args[0];
        slow(v, () -> {
            if (a == null && auth.perIp > 0) {
                List<Account> mine = auth.from(v.ip);
                if (mine.size() >= auth.perIp) {
                    return () -> say(p, "auth.too-many", "max", String.valueOf(auth.perIp));
                }
            }
            long now = System.currentTimeMillis();
            String hash = Hash.make(password, auth.rounds);
            boolean done = a == null ? auth.accounts().create(new Account(v.name, hash, v.ip, now, v.ip, now))
                    : auth.accounts().replace(a, a.hash(hash).seen(v.ip, now));
            return done ? () -> auth.pass(v, "auth.registered") : () -> say(p, "auth.registered-already");
        });
    }

    void change(Player p, String[] args) {
        Visitor v = auth.visitor(p);
        Account a = auth.accounts().get(p.getName());
        if (v == null || !v.passed) {
            say(p, "auth.first-login");
            return;
        }
        if (a == null || !a.hasPassword()) {
            say(p, "auth.no-password");
            return;
        }
        if (args.length != 2) {
            throw new Commands.Usage();
        }
        String bad = auth.rules().wrong(v.name, args[1]);
        if (bad != null) {
            say(p, bad, "min", String.valueOf(auth.rules().min), "max", String.valueOf(auth.rules().max));
            return;
        }
        if (mayTry(v, a)) {
            slow(v, () -> {
                if (args[0].length() > 100 || !Hash.check(args[0], a.hash)) {
                    return wrong(v);
                }
                boolean done = auth.accounts().replace(a, a.changed(Hash.make(args[1], auth.rounds), v.ip));
                auth.endSession(v.name);
                return () -> say(p, done ? "auth.changed" : "auth.again");
            });
        }
    }

    void unregister(Player p, String[] args) {
        Visitor v = auth.visitor(p);
        Account a = auth.accounts().get(p.getName());
        if (v == null || !v.passed) {
            say(p, "auth.first-login");
            return;
        }
        if (plugin.licences().bound(p.getName())) {
            say(p, "auth.unregister-bound");
            return;
        }
        if (a == null || !a.hasPassword()) {
            say(p, "auth.no-password");
            return;
        }
        if (args.length != 1) {
            throw new Commands.Usage();
        }
        if (mayTry(v, a)) {
            slow(v, () -> {
                if (args[0].length() > 100 || !Hash.check(args[0], a.hash)) {
                    return wrong(v);
                }
                boolean done = auth.accounts().remove(a);
                auth.endSession(v.name);
                return done ? () -> p.kickPlayer(plugin.messages().get("auth.unregistered")) : () -> say(p, "auth.again");
            });
        }
    }

    void logout(Player p) {
        Visitor v = auth.visitor(p);
        if (v == null || !v.passed) {
            say(p, "auth.first-login");
            return;
        }
        auth.endSession(p.getName());
        p.kickPlayer(plugin.messages().get("auth.logged-out"));
    }

    void captcha(Player p, String[] args) {
        Visitor v = auth.visitor(p);
        if (v == null || v.captcha == null) {
            say(p, "auth.already");
        } else if (args.length == 1 && args[0].equals(v.captcha)) {
            v.captcha = null;
            auth.remind(v);
        } else if (++v.wrong >= auth.maxWrong) {
            p.kickPlayer(plugin.messages().get("auth.captcha-kick"));
        } else {
            say(p, "auth.captcha-wrong");
        }
    }

    // ---------------------------------------------------------------- admins

    Collection<String> adminWords(CommandSender s, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("info", "reset", "delete", "unlock", "import");
        }
        return args.length == 2 && !args[0].equalsIgnoreCase("import") ? null : args.length == 3 && args[0].equalsIgnoreCase("reset")
                ? Collections.singletonList("any") : Collections.emptyList();
    }

    void admin(CommandSender s, String[] args) {
        String word = args[0].toLowerCase(Locale.ROOT);
        if (word.equals("import")) {
            plugin.work(() -> imported(s, args.length > 1 ? args[1] : "plugins/AuthMe/authme.db"));
            return;
        }
        if (args.length < 2) {
            throw new Commands.Usage();
        }
        if (word.equals("unlock")) {
            boolean any = auth.tries().unlock(args[1].toLowerCase(Locale.ROOT));
            say(s, any ? "auth.admin.unlocked" : "auth.admin.not-locked", "name", Messages.literal(args[1]));
            return;
        }
        Account a = auth.accounts().get(args[1]);
        if (a == null && word.equals("reset")) {
            plugin.work(() -> {
                try {
                    say(s, plugin.identities().free(args[1]) ? "auth.admin.freed" : "auth.admin.unknown", "name", Messages.literal(args[1]));
                } catch (IOException e) {
                    plugin.trouble("data/premium.txt", e);
                    say(s, "command.error");
                }
            });
            return;
        }
        if (a == null) {
            say(s, "auth.admin.unknown", "name", Messages.literal(args[1]));
            return;
        }
        switch (word) {
            case "info":
                info(s, a);
                break;
            case "reset":
                reset(s, a, args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : a.lastIp);
                break;
            case "delete":
                plugin.work(() -> {
                    try {
                        boolean done = auth.accounts().remove(a);
                        say(s, done ? "auth.admin.deleted" : "auth.again", "name", a.name);
                        if (done) {
                            out(a.name);
                        }
                    } catch (IOException e) {
                        plugin.trouble("data/accounts.txt", e);
                        say(s, "command.error");
                    }
                });
                break;
            default:
                throw new Commands.Usage();
        }
    }

    private void info(CommandSender s, Account a) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        String others = auth.accounts().from(a.lastIp, false).stream().filter(o -> o != a).limit(20).map(o -> o.name).collect(Collectors.joining(", "));
        say(s, "auth.admin.info", "name", a.name, "ip", a.lastIp, "date", f.format(new Date(a.lastTime)), "reg-ip", a.regIp, "reg-date", f.format(new Date(a.regTime)),
                "how", plugin.messages().raw(plugin.licences().bound(a.name) ? "auth.admin.by-licence" : a.hasPassword() ? "auth.admin.by-password"
                        : a.isReset() ? "auth.admin.by-reset" : "auth.admin.by-nothing", ""), "others", others.isEmpty() ? "-" : others);
    }

    /** A new password is chosen by the player himself, so that no password ever stands in the console. */
    private void reset(CommandSender s, Account a, String ip) {
        if (!ip.equals("any") && !ip.matches("[0-9a-f.:]{2,45}")) {
            throw new Commands.Usage();
        }
        plugin.work(() -> {
            try {
                boolean done = auth.accounts().replace(a, a.changed("reset:" + ip, null));
                say(s, done ? ip.equals("any") ? "auth.admin.reset-any" : "auth.admin.reset" : "auth.again", "name", a.name, "ip", ip);
                if (done) {
                    out(a.name);
                }
            } catch (IOException e) {
                plugin.trouble("data/accounts.txt", e);
                say(s, "command.error");
            }
        });
    }

    /** Whoever plays under this name now has to prove himself again. */
    private void out(String name) {
        auth.endSession(name);
        for (Visitor v : auth.visitors()) {
            if (v.name.equalsIgnoreCase(name)) {
                plugin.sched().entity(v.player, () -> v.player.kickPlayer(plugin.messages().get("auth.logged-out")));
            }
        }
    }

    private void imported(CommandSender s, String path) {
        File file = new File(path);
        if (!file.isFile()) {
            say(s, "auth.admin.no-file", "file", Messages.literal(path));
            return;
        }
        try {
            List<String> closed = new java.util.ArrayList<>();
            int[] n = AuthMeImport.run(file, auth.accounts(), closed);
            say(s, "auth.admin.imported", "count", String.valueOf(n[0]), "known", String.valueOf(n[1]), "bad", String.valueOf(n[2]));
            if (!closed.isEmpty()) {
                say(s, "auth.admin.imported-closed", "count", String.valueOf(closed.size()));
                plugin.getLogger().warning("Imported without a password, closed until /auth reset NAME any: " + String.join(", ", closed));
            }
        } catch (Exception e) {
            plugin.trouble("Import from " + path, e);
            say(s, "command.error");
        }
    }
}
