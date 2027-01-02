package me.tearsmilk.startyfy.premium;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.auth.Account;
import me.tearsmilk.startyfy.auth.Accounts;
import me.tearsmilk.startyfy.identity.Identities;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.net.Profiles;

import javax.crypto.Cipher;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Decides which connection has to prove a licence and whether the proof is good. Any thread. Says no whenever something is unclear. */
final class Doorman {

    /** A connection that was let through and is about to appear in the server. */
    private static final class Arrival {
        final boolean proven;
        final long until;

        Arrival(boolean proven, long until) {
            this.proven = proven;
            this.until = until;
        }
    }

    private static final class TooMany extends IOException {
        TooMany() {
            super("too many names at once");
        }
    }

    private static final class Lookup {
        final Profiles.Profile profile;
        final long until;

        Lookup(Profiles.Profile profile, long until) {
            this.profile = profile;
            this.until = until;
        }
    }

    private static final class Open {
        final String net;
        final String wide;
        final Runnable drop;

        Open(String ip, Runnable drop) {
            net = Channels.net(ip);
            wide = Channels.wide(ip);
            this.drop = drop;
        }
    }

    private static final int MAX_OPEN = 200;
    private static final int MAX_OPEN_IP = 4;
    private static final int MAX_JUDGED = 3;

    private final StartyFyPlugin plugin;
    private final Accounts accounts;
    final Bonds bonds;
    private final KeyPair keys;
    private final byte[] publicKey;
    private final SecureRandom random = new SecureRandom();
    private final ThreadPoolExecutor pool;
    /** Half-open logins, the oldest first. */
    private final Map<Object, Open> open = new LinkedHashMap<>();
    /** Questions to the session service that wait for an answer, by network. */
    private final Map<String, Integer> judging = new ConcurrentHashMap<>();
    private final Rate starts = new Rate(60_000);
    private final Rate logs = new Rate(60_000);
    private final Rate lookups = new Rate(60_000);
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, Arrival> arrivals = new ConcurrentHashMap<>();
    private final Map<String, Lookup> found = new ConcurrentHashMap<>();
    /** Names whose last try to bind failed, with the text the player reads when he is back. */
    private final Map<String, String> notes = new ConcurrentHashMap<>();
    /** Names whose things are on the way right now. */
    private final java.util.Set<String> moving = ConcurrentHashMap.newKeySet();
    private volatile long lastWarning;

    volatile int timeoutSeconds = 15;
    volatile int perMinute = 12;
    volatile boolean checkIp;
    volatile boolean passwordWhenDown;
    volatile boolean followRenames = true;
    volatile boolean protectFresh;

    Doorman(StartyFyPlugin plugin, Accounts accounts, Bonds bonds) throws GeneralSecurityException {
        this.plugin = plugin;
        this.accounts = accounts;
        this.bonds = bonds;
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(1024); // what the game itself uses; made anew at every start and only good for a few seconds of a login
        keys = g.generateKeyPair();
        publicKey = keys.getPublic().getEncoded();
        pool = new ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100), r -> {
            Thread t = new Thread(r, "StartyFy licence check");
            t.setDaemon(true);
            return t;
        });
        pool.allowCoreThreadTimeOut(true);
    }

    void stop() {
        pool.shutdownNow();
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    // ---------------------------------------------------------------- for the connection

    /** @param check gets null when the connection has nothing to prove */
    void ask(String name, String ip, Consumer<Check> check, Consumer<String> kick) {
        Bond bond = bonds.of(name);
        if (!name.matches("[A-Za-z0-9_]{1,16}") && (bond != null || pending.containsKey(key(name)))) {
            kick.accept(text("premium.not-licence", "name", name)); // a look-alike letter whose small form is an ordinary one
            return;
        }
        if (bond != null) {
            check.accept(new Check(Check.Kind.BOUND, name, bond, null));
            return;
        }
        Pending p = pending.get(key(name));
        if (p != null && p.until < now()) {
            pending.remove(key(name), p);
            p = null;
        }
        if (p != null && p.ip.equals(ip)) { // others come in as before and cannot spoil the request
            check.accept(new Check(Check.Kind.LINK, name, null, p));
            return;
        }
        boolean renames = followRenames && !bonds.all().isEmpty();
        if (accounts.get(name) != null || !renames && !protectFresh || !name.matches("[A-Za-z0-9_]{1,16}")) {
            check.accept(null);
            return;
        }
        work(() -> {
            Profiles.Profile licence;
            try {
                licence = lookup(name, ip);
            } catch (IOException e) {
                // it may be the new name of a bound licence: a stranger who registers it now would lock the owner out
                kick.accept(text(e instanceof TooMany ? "premium.too-often" : "premium.down"));
                return;
            }
            Bond old = licence == null || !renames ? null : bonds.of(licence.id);
            if (old != null) {
                check.accept(new Check(Check.Kind.RENAMED, name, old, null));
            } else {
                check.accept(licence != null && protectFresh ? new Check(Check.Kind.FRESH, name, null, null) : null);
            }
        }, kick);
    }

    private Profiles.Profile lookup(String name, String ip) throws IOException {
        Lookup l = found.get(key(name));
        if (l != null && l.until > now()) {
            return l.profile;
        }
        // one address, one network, all together: a single renter cannot use up the questions of everybody
        if (!lookups.allow(Channels.net(ip), 6) || !lookups.allow("wide " + Channels.wide(ip), 12) || !lookups.allow("", 240)) {
            throw new TooMany();
        }
        Profiles.Profile p = Profiles.byName(name);
        if (found.size() < 20_000) {
            found.put(key(name), new Lookup(p, now() + (p == null ? 60_000 : 10 * 60_000)));
        }
        return p;
    }

    /** One more half-open login. @return the text of a refusal, or null */
    String enter(String ip, Object who, Runnable drop) {
        Open next = new Open(ip, drop);
        if (!starts.allow(next.net, perMinute) || !starts.allow("wide " + next.wide, perMinute * 3)) {
            return text("premium.too-often");
        }
        Runnable pushed = null;
        synchronized (open) {
            if (open.values().stream().filter(o -> o.net.equals(next.net)).count() >= MAX_OPEN_IP) {
                return text("premium.too-often");
            }
            if (open.size() >= MAX_OPEN) { // full: the oldest of the network that holds the most places goes
                Map<String, Integer> count = new HashMap<>();
                open.values().forEach(o -> count.merge(o.wide, 1, Integer::sum));
                int most = Collections.max(count.values());
                for (Iterator<Open> i = open.values().iterator(); i.hasNext() && pushed == null;) {
                    Open o = i.next();
                    if (count.get(o.wide) == most) {
                        pushed = o.drop;
                        i.remove();
                    }
                }
            }
            open.put(who, next);
        }
        if (pushed != null) {
            pushed.run();
        }
        return null;
    }

    void leave(Object who) {
        synchronized (open) {
            open.remove(who);
        }
    }

    int open() {
        synchronized (open) {
            return open.size();
        }
    }

    byte[] token() {
        byte[] t = new byte[4];
        random.nextBytes(t);
        return t;
    }

    byte[] publicKey() {
        return publicKey;
    }

    int timeoutSeconds() {
        return timeoutSeconds;
    }

    /** null when this was not made with our key */
    byte[] decrypt(byte[] data) {
        try {
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.DECRYPT_MODE, keys.getPrivate());
            return c.doFinal(data);
        } catch (GeneralSecurityException | RuntimeException e) {
            return null;
        }
    }

    /** The number the client has given to the session service. */
    static String serverId(byte[] secret, byte[] publicKey) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-1");
            d.update(secret);
            d.update(publicKey);
            return new BigInteger(d.digest()).toString(16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    void work(Runnable task, Consumer<String> refused) {
        try {
            pool.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException | LinkageError e) {
                    trouble(e);
                    refused.accept(text("premium.error"));
                }
            });
        } catch (RejectedExecutionException e) {
            refused.accept(text("premium.busy"));
        }
    }

    /** The handshake is done; is this the right licence? Blocking. */
    Verdict judge(Check c, byte[] secret, String ip) {
        String wide = Channels.wide(ip);
        if (judging.merge(wide, 1, Integer::sum) > MAX_JUDGED) { // nobody gets all the workers
            judged(wide);
            return Verdict.out(text("premium.too-often"));
        }
        try {
            Verdict v = decide(c, secret, ip);
            say(c, ip, v.kick != null ? "turned away: " + org.bukkit.ChatColor.stripColor(v.kick).split("\n")[0]
                    : "let in as " + v.name + " with the UUID " + v.id + (v.proven ? ", licence proven, signed skin: " + (v.skin != null ? "yes" : "no") : ", with a password: the session servers are down"));
            return v;
        } finally {
            judged(wide);
        }
    }

    private void judged(String wide) {
        judging.computeIfPresent(wide, (k, n) -> n > 1 ? n - 1 : null);
    }

    private Verdict decide(Check c, byte[] secret, String ip) {
        Profiles.Profile p;
        try {
            p = Profiles.joined(c.name, serverId(secret, publicKey), checkIp ? ip : null);
        } catch (IOException e) {
            say(c, ip, "no answer of the session servers: " + e.getMessage());
            warn("The session servers did not answer: " + e.getMessage());
            if (c.kind == Check.Kind.LINK) {
                drop(c.pending, "premium.link-down");
                return Verdict.out(text("premium.link-down"));
            }
            Account a = c.kind == Check.Kind.BOUND ? accounts.get(c.bond.name) : null;
            return passwordWhenDown && !(e instanceof Profiles.Refused) && a != null && a.hasPassword() && c.bond.licence.equals(plugin.identities().linked(c.bond.name))
                    ? Verdict.password(c.bond.name, c.bond.licence) : Verdict.out(text("premium.down"));
        }
        say(c, ip, p == null ? "the session servers know of no licence login under this name" : "the session servers say: licence " + p.id + ", name " + p.name);
        if (p == null || !p.name.equalsIgnoreCase(c.name)) {
            if (c.kind == Check.Kind.LINK) {
                drop(c.pending, "premium.link-failed");
                return Verdict.out(text("premium.link-failed", "name", c.name));
            }
            return Verdict.out(text("premium.not-licence", "name", c.name));
        }
        try {
            switch (c.kind) {
                case BOUND:
                case RENAMED:
                    if (bonds.of(c.bond.name) == null || !p.id.equals(c.bond.licence)) {
                        return Verdict.out(text("premium.other-licence", "name", c.name));
                    }
                    bonds.renamed(bonds.of(c.bond.name), p.name);
                    return enter(c.bond.name, Identities.offline(c.bond.name), p, null);
                case LINK:
                    return link(c, p);
                default:
                    if (accounts.get(c.name) != null || !p.name.equals(c.name) || bonds.of(p.name) != null || bonds.of(p.id) != null) {
                        return Verdict.out(text("premium.error"));
                    }
                    return enter(p.name, Identities.offline(p.name), p, "premium.fresh");
            }
        } catch (IOException e) {
            trouble(e);
            return Verdict.out(text("premium.error"));
        }
    }

    private Verdict link(Check c, Profiles.Profile p) throws IOException {
        Account a = accounts.get(c.pending.name);
        if (!pending.remove(key(c.pending.name), c.pending) || c.pending.until < now() || a == null || !a.hasPassword()) {
            return Verdict.out(text("premium.link-timeout")); // used, dropped or taken back in between
        }
        if (!p.name.equals(c.pending.name)) {
            return Verdict.out(text("premium.link-case", "name", c.pending.name, "licence", p.name));
        }
        Bond other = bonds.of(p.id);
        if (other != null) {
            return Verdict.out(text("premium.link-taken", "name", other.name));
        }
        try {
            return enter(c.pending.name, c.pending.id, p, "premium.linked");
        } finally {
            if (bonds.of(c.pending.name) == null && !plugin.identities().moving(c.pending.name)) { // not begun: the next try needs no new command
                pending.putIfAbsent(key(c.pending.name), c.pending);
            }
        }
    }

    /** The licence is proven. At the first time everything the player has moves to its UUID, and the name is bound with that. */
    private Verdict enter(String name, UUID from, Profiles.Profile p, String note) {
        if (!p.id.equals(plugin.identities().linked(name))) {
            if (moving.size() >= 4) { // the others of the eight workers are for those who only come in
                return Verdict.out(text("premium.busy"));
            }
            if (!moving.add(key(name))) {
                return Verdict.out(text("identity.moving", "name", name));
            }
            try {
                plugin.identities().move(name, from, p.id, false, p.name);
            } catch (Identities.Refused e) {
                return Verdict.out(text(e.key, "name", name));
            } catch (IOException | RuntimeException | LinkageError e) {
                plugin.trouble("The things of " + name + " are half way from " + from + " to " + p.id + ". Nobody gets in under this name, it is tried again every minute", e);
                return Verdict.out(text("identity.moving", "name", name));
            } finally {
                moving.remove(key(name));
            }
            if (note != null) {
                notes.put(key(name), note);
            }
        }
        return Verdict.in(name, p.id, p.skin);
    }

    /** What an admin needs to see why somebody did not get in. Never a secret. Not more than 60 lines a minute. */
    private void say(Check c, String ip, String what) {
        if (logs.allow("", 60)) {
            plugin.getLogger().info("Licence check of " + c.name + " (" + c.kind.name().toLowerCase(Locale.ROOT) + ", " + ip + "): " + what);
        }
    }

    /** The other side gave up, was too slow or answered nonsense. */
    void failed(Check c, String ip, boolean quietly) {
        say(c, ip, quietly ? "the game gave no proof in time or left: a client without a licence, an expired session or a lost connection" : "the game answered wrongly");
        if (c.kind == Check.Kind.LINK) {
            drop(c.pending, "premium.link-failed");
        }
        if (!quietly) {
            refused("no licence for " + c.name, ip);
        }
    }

    private void drop(Pending p, String note) {
        if (pending.remove(key(p.name), p)) {
            notes.put(key(p.name), note);
        }
    }

    void arrives(String name, String ip, boolean proven) {
        arrivals.put(key(name) + " " + ip, new Arrival(proven, now() + 60_000));
    }

    // ---------------------------------------------------------------- for the game

    /** @return null = this connection did not come past us, else whether it has proved the licence */
    Boolean arrival(String name, String ip) {
        Arrival a = arrivals.get(key(name) + " " + ip);
        return a == null || a.until < now() ? null : a.proven;
    }

    void request(String name, UUID id, String ip, int minutes) {
        notes.remove(key(name));
        pending.put(key(name), new Pending(name, id, ip, now() + minutes * 60_000L));
    }

    Pending pending(String name) {
        Pending p = pending.get(key(name));
        return p == null || p.until < now() ? null : p;
    }

    void cancel(String name) {
        pending.remove(key(name));
    }

    /** Once: what the player has to know about his last try. */
    String note(String name) {
        return notes.remove(key(name));
    }

    void clean() {
        long now = now();
        pending.values().removeIf(p -> p.until < now);
        arrivals.values().removeIf(a -> a.until < now);
        found.values().removeIf(l -> l.until < now);
        starts.clean();
        lookups.clean();
        logs.clean();
        if (notes.size() > 1000) {
            for (Iterator<String> i = notes.keySet().iterator(); i.hasNext() && notes.size() > 500;) {
                i.next();
                i.remove();
            }
        }
    }

    // ---------------------------------------------------------------- texts and log

    String text(String key, String... values) {
        return plugin.messages().get(key, values);
    }

    void refused(String why, String ip) {
        plugin.getLogger().fine("Login refused: " + why + ", " + ip);
    }

    /** At most once a minute: attackers must not fill the log. */
    private void warn(String what) {
        long now = now();
        if (now - lastWarning > 60_000) {
            lastWarning = now;
            plugin.getLogger().warning(what);
        }
    }

    /** Always in the log: without the UUID the whole login is worth nothing. */
    void unset(String name, UUID id, Throwable e) {
        plugin.trouble("The UUID " + id + " could not be given to the connection of " + name + ", he was turned away", e);
    }

    void trouble(Throwable e) {
        if (now() - lastWarning > 5_000) {
            lastWarning = now();
            plugin.trouble("Licence check", e);
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
