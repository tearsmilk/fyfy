package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.net.Tap;
import me.tearsmilk.startyfy.service.Gate;
import me.tearsmilk.startyfy.service.Logins;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Passwords for servers without online mode: /register, /login. Until then a player can do nothing. */
public final class AuthModule extends Module implements Logins {

    private Accounts accounts;
    private Limbo limbo;
    private Redactor redactor;
    private Tap tap;
    private volatile boolean packetTold;
    private final Tries tries = new Tries(System::currentTimeMillis);
    private final Map<UUID, Visitor> visitors = new ConcurrentHashMap<>();
    /** name (lower case) -> {address, end of the session} */
    private final Map<String, Object[]> sessions = new ConcurrentHashMap<>();
    private volatile Rules rules;
    private volatile Set<String> allowed = Collections.emptySet();
    /** Every word that is followed by a password. */
    private volatile Set<String> secretWords = Collections.emptySet();
    private volatile Pattern names;
    volatile int rounds;
    volatile int seconds;
    volatile int maxWrong;
    volatile int perIp;
    volatile int sessionMinutes;
    volatile boolean repeat;
    volatile boolean captcha;
    volatile boolean hide;
    volatile boolean hideInventory;

    public AuthModule(StartyFyPlugin plugin) {
        super(plugin, "auth", "AuthMe", "nLogin", "LoginSecurity", "OpeNLogin");
    }

    @Override
    protected String unable() {
        return Bukkit.getOnlineMode() ? "auth.unable-online" : null;
    }

    public Accounts accounts() {
        return accounts;
    }

    Tries tries() {
        return tries;
    }

    Rules rules() {
        return rules;
    }

    Limbo limbo() {
        return limbo;
    }

    @Override
    protected void reload(Problems problems) {
        YamlConfiguration c = conf();
        rules = new Rules(c.getInt("password.min-length"), c.getInt("password.max-length"), c.getList("password.banned"));
        repeat = c.getBoolean("password.repeat");
        rounds = Math.max(20_000, Math.min(2_000_000, c.getInt("password.rounds")));
        seconds = Math.max(10, c.getInt("login-seconds"));
        maxWrong = Math.max(1, c.getInt("wrong.kick-after"));
        tries.perPair = Math.max(1, c.getInt("wrong.lock-after"));
        tries.perAddress = Math.max(1, c.getInt("wrong.lock-address-after"));
        tries.perName = Math.max(1, c.getInt("wrong.lock-name-after"));
        tries.lock = Math.max(1, c.getInt("wrong.lock-minutes")) * 60_000L;
        perIp = c.getInt("accounts-per-address");
        sessionMinutes = c.getInt("session-minutes");
        captcha = c.getBoolean("captcha");
        hide = c.getBoolean("hide-players");
        hideInventory = c.getBoolean("hide-inventory");
        try {
            names = Pattern.compile(c.getString("names"));
        } catch (PatternSyntaxException e) {
            problems.add("modules/auth.yml", "names: " + e.getDescription());
            names = Pattern.compile("[A-Za-z0-9_]{3,16}");
        }
        Set<String> words = new HashSet<>();
        for (String w : c.getStringList("allowed-commands")) {
            words.add(w.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        }
        allowed = words;
        if (limbo != null) {
            limboSettings(problems);
        }
        if (on()) {
            secrets();
        }
    }

    private void limboSettings(Problems problems) {
        limbo.on = conf().getBoolean("waiting-place.enabled");
        ConfigurationSection p = conf().getConfigurationSection("waiting-place.point");
        limbo.point = null;
        if (p != null && p.getString("world") != null && !p.getString("world").isEmpty()) {
            if (Bukkit.getWorld(p.getString("world")) == null) {
                problems.add("modules/auth.yml", "waiting-place: no world " + p.getString("world"));
            } else {
                limbo.point = new Location(Bukkit.getWorld(p.getString("world")), p.getDouble("x"), p.getDouble("y"), p.getDouble("z"),
                        (float) p.getDouble("yaw"), (float) p.getDouble("pitch"));
            }
        }
    }

    @Override
    protected void enable() {
        try {
            accounts = new Accounts(new File(plugin.getDataFolder(), "data/accounts.txt"));
            limbo = new Limbo(plugin, this);
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        identity("limbo", limbo::move);
        limboSettings(new Problems("en_en"));
        AuthCommands commands = new AuthCommands(plugin, this);
        command("login", "l").everyone().player(commands::login);
        command("register", "reg").everyone().player(commands::register);
        command("changepassword", "changepass").everyone().player(commands::change);
        command("logout").everyone().player((p, a) -> commands.logout(p));
        command("unregister", "unreg").everyone().player(commands::unregister);
        command("captcha").everyone().player(commands::captcha);
        command("auth").min(1).run(commands::admin).complete(commands::adminWords);
        secrets();
        redactor = new Redactor(this::isSecret, name -> {
            for (Visitor v : visitors.values()) {
                if (v.name.equals(name)) {
                    return !v.passed;
                }
            }
            return false;
        });
        redactor.install();
        plugin.logins(this);
        tap = new Tap(Curtain.handlerName(), "packet_handler", () -> new Curtain(this));
        try {
            if (!tap.open()) {
                plugin.sched().globalLater(this::openLate, 1L); // the port opens after the plugins have started
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("The connections of this server are not known, the filter for guests starts at the join", e);
        }
        AuthListener listener = new AuthListener(plugin, this);
        listen(listener);
        limbo.listen(this::listen);
        listener.old(this::listen);
        plugin.sched().globalLater(listener::first, 2L);
        every(20L * 60, () -> {
            tries.clean();
            sessions.values().removeIf(s -> (Long) s[1] < System.currentTimeMillis());
        });
        for (Player p : Bukkit.getOnlinePlayers()) { // switched on while people play: they prove it now
            plugin.sched().entity(p, () -> join(p, true));
        }
        plugin.placeholders().add("auth", (p, rest) -> {
            if (rest.equals("accounts")) {
                return String.valueOf(accounts.all().size());
            }
            Player o = p == null ? null : p.getPlayer();
            return o == null ? "" : passed(o) ? "yes" : "no";
        });
    }

    void unknownPacket(Exception e) {
        if (!packetTold) {
            packetTold = true;
            plugin.trouble("The packet about the world is not known, the last place of death is not taken out", e);
        }
    }

    private void openLate() {
        try {
            if (tap != null && !tap.open()) {
                plugin.getLogger().warning("The port of this server was not found, the filter for guests starts at the join.");
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("The connections of this server are not known, the filter for guests starts at the join", e);
        }
    }

    private void secrets() {
        Set<String> out = new HashSet<>();
        YamlConfiguration own = plugin.settings("commands.yml");
        for (String[] c : new String[][] {{"login", "l"}, {"register", "reg"}, {"changepassword", "changepass"}, {"unregister", "unreg"}}) {
            out.addAll(Arrays.asList(c));
            own.getStringList("aliases." + c[0]).forEach(a -> out.add(a.toLowerCase(Locale.ROOT).replaceFirst("^/", "").trim()));
        }
        secretWords = out;
    }

    /** @param word the command without the slash, lower case, perhaps with "plugin:" in front */
    boolean isSecret(String word) {
        return secretWords.contains(word.substring(word.indexOf(':') + 1));
    }

    boolean isAllowed(String word) {
        String w = Brand.bare(word);
        return (secretWords.contains(w) || w.equals("captcha")) && ours(word) || allowed.contains(word);
    }

    /** Whether the word leads to our command and not to the one of another plugin. */
    boolean ours(String word) {
        return !Brand.bare(word).equals(word) || !word.contains(":") && plugin.commands().owns(word);
    }

    boolean goodName(String name) {
        return names.matcher(name).matches();
    }

    @Override
    protected void disable() {
        plugin.logins(null);
        if (redactor != null) {
            redactor.remove();
            redactor = null;
        }
        if (tap != null) {
            tap.close();
            tap = null;
        }
        for (Visitor v : visitors.values()) {
            v.timer.run();
            if (!v.passed) { // nobody knows who he is, and nobody will ask him any more
                turnOut(v.player);
            }
        }
        visitors.clear();
        sessions.clear();
    }

    /** Now, also while the plugin is being switched off and nothing can be scheduled. */
    private void turnOut(Player p) {
        try {
            if (plugin.isEnabled()) {
                plugin.sched().entity(p, () -> p.kickPlayer(plugin.messages().get("auth.logged-out")));
                return;
            }
            p.kickPlayer(plugin.messages().get("auth.logged-out"));
        } catch (RuntimeException | LinkageError e) {
            io.netty.channel.Channel c = Channels.of(p); // not on his thread
            if (c != null) {
                c.close();
            }
        }
    }

    // ---------------------------------------------------------------- the visit

    @Override
    public boolean passed(Player player) {
        Visitor v = visitors.get(player.getUniqueId());
        return v != null && v.passed;
    }

    Visitor visitor(Player player) {
        return visitors.get(player.getUniqueId());
    }

    Collection<Visitor> visitors() {
        return visitors.values();
    }

    /** Whether the player needs no password this time: a proved licence, or a session. Asked before the join too. */
    boolean entersAtOnce(Player p) {
        return plugin.licences().proven(p) || session(p.getName(), Channels.ip(p));
    }

    /** The same while the player does not exist yet. */
    boolean entersAtOnce(String name, String ip) {
        return plugin.licences().arriving(name, ip) || session(name, ip);
    }

    private boolean session(String name, String ip) {
        Object[] s = sessions.get(name.toLowerCase(Locale.ROOT));
        Account a = accounts.get(name);
        return sessionMinutes > 0 && s != null && s[0].equals(ip) && (Long) s[1] > System.currentTimeMillis()
                && a != null && a.name.equals(name) && a.hasPassword() && !plugin.licences().bound(name);
    }

    void endSession(String name) {
        sessions.remove(name.toLowerCase(Locale.ROOT));
    }

    /** On the thread of the player. @param playing he was on the server already when the module was switched on */
    void join(Player p, boolean playing) {
        Visitor v = new Visitor(p, Channels.ip(p));
        visitors.put(p.getUniqueId(), v);
        boolean licence = plugin.licences().proven(p);
        if (licence || !playing && session(p.getName(), v.ip)) {
            v.passed = true;
            v.moved = true; // if the place before the join could not be asked who he is
            plugin.work(() -> seen(v, licence));
            limbo.leave(v, () -> { });
            Curtain.open(p, () -> plugin.sched().entity(p, p::updateInventory));
            if (hide) { // those who wait must not see him
                for (Visitor w : visitors.values()) {
                    if (!w.passed) {
                        plugin.sched().with(w.player, () -> w.player.hidePlayer(plugin, p));
                        p.hidePlayer(plugin, w.player);
                    }
                }
            }
            v.arriving = false;
            plugin.messages().send(p, licence ? "auth.in-licence" : "auth.in-session", "name", p.getName());
            return;
        }
        Curtain.close(this, p);
        if (playing) {
            v.arriving = false;
        } else {
            limbo.arrive(v);
            plugin.sched().entityLater(p, () -> limbo.settle(v), 1L);
            if (p.isDead() && plugin.sched().isFolia()) {
                limbo.watchRespawn(v);
            }
        }
        if (hide) {
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o != p) {
                    plugin.sched().with(o, () -> o.hidePlayer(plugin, p));
                    p.hidePlayer(plugin, o);
                }
            }
        }
        if (captcha) {
            v.captcha = String.valueOf(1000 + ThreadLocalRandom.current().nextInt(9000));
        }
        remind(v);
        v.timer = plugin.sched().entityTimer(p, () -> {
            if (v.passed || v.leaving || visitors.get(p.getUniqueId()) != v) {
                v.timer.run();
            } else if (System.currentTimeMillis() - v.since > seconds * 1000L) {
                v.timer.run();
                p.kickPlayer(plugin.messages().get("auth.too-slow"));
            } else {
                remind(v);
            }
        }, 100L);
    }

    void remind(Visitor v) {
        Account a = accounts.get(v.name);
        String key = v.captcha != null ? "auth.type-captcha" : a != null && a.hasPassword() ? "auth.type-login" : repeat ? "auth.type-register" : "auth.type-register-once";
        String text = plugin.messages().get(key, "captcha", String.valueOf(v.captcha));
        v.player.sendMessage(plugin.messages().get("auth.prefix") + text);
        v.player.sendTitle(plugin.messages().get("auth.title"), text, 0, 120, 0);
    }

    /** Writes down the visit and makes a record for one who came by licence and has none. Not on a game thread. */
    private void seen(Visitor v, boolean licence) {
        try {
            for (int i = 0; i < 3; i++) {
                Account a = accounts.get(v.name);
                long now = System.currentTimeMillis();
                if (a == null ? !licence || accounts.create(new Account(v.name, "", v.ip, now, v.ip, now)) : accounts.replace(a, a.seen(v.ip, now))) {
                    return;
                }
            }
        } catch (IOException e) {
            plugin.trouble("data/accounts.txt", e);
        }
    }

    /** The password was right. On the thread of the player. */
    void pass(Visitor v, String text) {
        if (v.leaving || v.passed || visitors.get(v.player.getUniqueId()) != v || !v.player.isOnline()) {
            return;
        }
        v.leaving = true;
        v.timer.run();
        plugin.messages().send(v.player, text, "name", v.name);
        if (sessionMinutes > 0) {
            sessions.put(v.name.toLowerCase(Locale.ROOT), new Object[] {v.ip, System.currentTimeMillis() + sessionMinutes * 60_000L});
        }
        finish(v);
    }

    /** Back to the real place, then everything is as if he had just joined. */
    private void finish(Visitor v) {
        Player p = v.player;
        limbo.leave(v, () -> {
            v.passed = true;
            p.resetTitle();
            p.setFallDistance(0);
            Curtain.open(p, () -> plugin.sched().entity(p, () -> { // what he pressed while he waited did not arrive
                p.updateInventory();
                p.getInventory().setHeldItemSlot(p.getInventory().getHeldItemSlot());
                p.setAllowFlight(p.getAllowFlight());
            }));
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o != p) {
                    p.showPlayer(plugin, o);
                    plugin.sched().with(o, () -> {
                        if (passed(o)) {
                            o.showPlayer(plugin, p);
                        }
                    });
                }
            }
            for (Visitor w : visitors.values()) { // those who still have to log in stay hidden
                if (!w.passed && hide && w != v) {
                    p.hidePlayer(plugin, w.player);
                }
            }
            p.updateCommands();
            Gate.ready(p);
        });
    }

    /** @return the visit that ended, null when it was another one of the same name */
    Visitor quit(Player p) {
        Visitor v = visitors.get(p.getUniqueId());
        if (v == null || v.player != p) {
            return null;
        }
        visitors.remove(p.getUniqueId(), v);
        v.timer.run();
        if (!v.passed && (!v.replaced || System.currentTimeMillis() - v.since >= AuthListener.SEAT_MILLIS)) {
            tries.idled(v.name.toLowerCase(Locale.ROOT), v.ip);
        }
        if (v.passed && sessionMinutes > 0 && sessions.containsKey(v.name.toLowerCase(Locale.ROOT))) {
            sessions.put(v.name.toLowerCase(Locale.ROOT), new Object[] {v.ip, System.currentTimeMillis() + sessionMinutes * 60_000L});
        }
        return v;
    }

    List<Account> from(String ip) {
        return accounts.from(ip, true);
    }
}
