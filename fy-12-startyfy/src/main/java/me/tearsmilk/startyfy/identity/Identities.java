package me.tearsmilk.startyfy.identity;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerIdentityMoveEvent;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.LineStore;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Moves everything of a player from one UUID to another when he binds his licence, and back. A move is on the disk before
 * the first thing changes and always goes on until it is complete, also after a crash; until then nobody gets in under the
 * name. It works without the premium module too: a bound name under another UUID would find an empty inventory.
 */
public final class Identities implements Listener {

    /** Data of the plugin that belongs to a UUID. */
    public interface Part {
        /**
         * What belongs to "from" belongs to "to" from now on, in memory and on the disk when it returns; what "to" had is
         * replaced. It may be called again after a crash: when "from" has nothing, nothing changes. Any thread.
         */
        void move(UUID from, UUID to) throws IOException;
    }

    /** Writes the binding itself; may come twice. */
    public interface Bonding {
        void complete(Move move) throws IOException;
    }

    /** The move was not begun, nothing has changed. */
    public static final class Refused extends IOException {
        /** a text of the core */
        public final String key;

        Refused(String key) {
            super(key);
            this.key = key;
        }
    }

    private static final int HANDLER_SECONDS = 8;
    private static final String[] LISTS = {"premium.txt", "licences.txt"};

    private final StartyFyPlugin plugin;
    private final MoveLog log;
    private final Foreign foreign;
    private final Map<String, Part> parts = new LinkedHashMap<>();
    private static final long QUIET = 700;
    /** Whether the server tells us about cut off logins. */
    private volatile boolean closes;
    private final Map<UUID, Long> left = new ConcurrentHashMap<>();
    /** Names whose move waits for the last visitor to be gone: no new ones. */
    private final Set<String> closing = ConcurrentHashMap.newKeySet();
    /** Turned away in the join itself: until the kick they can do nothing. */
    private final Set<UUID> doomed = ConcurrentHashMap.newKeySet();
    /** Names that are past the login and not in the world yet. */
    private final Map<String, Queue<Long>> coming = new ConcurrentHashMap<>();
    /** Names whose player has just quit: the closed connection that follows is his, not a login. */
    private final Set<String> quitting = ConcurrentHashMap.newKeySet();
    private volatile Bonding bonding;
    private volatile boolean ready;
    private final AtomicInteger running = new AtomicInteger();
    private Pets pets;
    private final AtomicBoolean following = new AtomicBoolean();
    private volatile long tried;
    /** Names whose move has failed half way, with the reason. */
    private final Map<String, String> stuck = new ConcurrentHashMap<>();
    /** Names of the list of licences, for the time when nobody looks after it. */
    private volatile Set<String> listed = Collections.emptySet();

    public Identities(StartyFyPlugin plugin) throws IOException {
        this.plugin = plugin;
        log = new MoveLog(new File(plugin.getDataFolder(), "data/identity.txt"));
        foreign = new Foreign(plugin, log);
        listed = listed();
    }

    private Set<String> listed() {
        Set<String> out = ConcurrentHashMap.newKeySet();
        for (String file : LISTS) {
            try {
                out.addAll(new LineStore(new File(plugin.getDataFolder(), "data/" + file)).load().keySet());
            } catch (IOException e) {
                plugin.trouble("data/" + file, e);
            }
        }
        return out;
    }

    /** For the login: a bound name that nobody checks now, because the module premium is off or cannot run. */
    public boolean unguarded(String name, UUID id) {
        return bonding == null && listed.contains(MoveLog.key(name)) && id.equals(offline(name));
    }

    /** The admin gives the name free while the module premium is off. @return false when it is not in the list or has things under the UUID of the licence */
    public boolean free(String name) throws IOException {
        if (bonding != null || !listed.contains(MoveLog.key(name)) || log.linked(name) != null || moving(name)) {
            return false;
        }
        for (String file : LISTS) {
            LineStore store = new LineStore(new File(plugin.getDataFolder(), "data/" + file));
            if (store.load().containsKey(MoveLog.key(name))) {
                store.remove(MoveLog.key(name));
            }
        }
        listed.remove(MoveLog.key(name));
        return true;
    }

    /** What a server with online-mode=false gives to a name. */
    public static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** The UUID of the licence when this name is bound, else null. */
    public UUID linked(String name) {
        return log.linked(name);
    }

    /** All bound names with their licences. */
    public Map<String, UUID> links() {
        return log.links();
    }

    public UUID previous(UUID current) {
        return current == null ? null : log.previous(current);
    }

    public UUID current(UUID any) {
        return any == null ? null : log.current(any);
    }

    /** Whether anybody has ever got another UUID. */
    public boolean any() {
        return log.any();
    }

    /** Nobody may join under this name: its things are on the way. */
    public boolean moving(String name) {
        return log.open(name) != null;
    }

    // ---------------------------------------------------------------- parts

    /** From now on this part follows every move; those it has missed are done at once. Global thread. */
    public void add(String id, Part part) {
        synchronized (parts) {
            try {
                for (Move m : log.after(log.mark(id))) {
                    part.move(m.from, m.to);
                }
                log.mark(Collections.singleton(id), log.complete());
            } catch (IOException e) {
                throw new IllegalStateException("the data of " + id + " cannot follow the players to their new UUIDs: " + e, e);
            }
            parts.put(id, part);
        }
    }

    public void remove(String id) {
        synchronized (parts) {
            parts.remove(id);
        }
    }

    /** The module of the licences is there, or gone (null). */
    public void bonding(Bonding b) {
        bonding = b;
        if (b == null) {
            listed = listed();
        }
        if (b != null && ready) {
            finish();
        }
    }

    /** All plugins have started: goes on with what a crash has cut off. */
    public void start() {
        ready = true;
        followSoon(null);
        pets = new Pets(plugin, this);
        finish();
        plugin.sched().globalTimer(() -> { // a full disk or the like: try again without a restart
            again(0);
            followSoon(null);
        }, 20L * 60);
        log.links().forEach(foreign::teach); // before anybody asks for them: the list of the server may name the old UUID
    }

    /** After a trouble: the next try, if the last one is that long ago. */
    public void again(long millis) {
        if (ready && bonding != null && !log.open().isEmpty() && running.get() == 0 && System.currentTimeMillis() - tried > millis) {
            finish();
        }
    }

    /** What is left to do in the server and in other plugins; the player may play meanwhile. @param name only his, or null */
    private synchronized void follow(String name) {
        for (Move m : log.later()) {
            if (m.done && (name == null || MoveLog.key(name).equals(MoveLog.key(m.name)))) {
                try {
                    foreign.move(m, files().played(m));
                    if (log.later(m).isEmpty()) {
                        say(m, "the rest in the server and in other plugins is done");
                    }
                } catch (IOException e) {
                    plugin.trouble("data/identity.txt", e);
                }
            }
        }
    }

    private void followSoon(String name) {
        if (log.later().stream().anyMatch(m -> m.done) && following.compareAndSet(false, true)) {
            Thread t = new Thread(() -> {
                try {
                    follow(name);
                } finally {
                    following.set(false);
                }
            }, "StartyFy identity");
            t.setDaemon(true);
            t.start();
        }
    }

    private void finish() {
        tried = System.currentTimeMillis();
        for (Move m : new ArrayList<>(log.open())) {
            if (bonding == null) {
                plugin.getLogger().severe("The things of " + m.name + " are half way to another UUID and the module premium is off: nobody gets in as "
                        + m.name + " until it is on.");
                continue;
            }
            Thread t = new Thread(() -> {
                try {
                    run(m);
                } catch (IOException | RuntimeException | LinkageError e) {
                    plugin.trouble("The things of " + m.name + " are still half way (backup: " + files().backup(m).getPath() + "), nobody gets in under this name. It is tried again every minute", e);
                }
            }, "StartyFy identity");
            t.setDaemon(true);
            t.start();
        }
    }

    // ---------------------------------------------------------------- the move

    private PlayerFiles files() {
        return new PlayerFiles(PlayerFiles.root(Bukkit.getWorlds().get(0).getWorldFolder()), new File(plugin.getDataFolder(), "identity-backup"));
    }

    /**
     * Not on a game thread: waits until the player is gone and saved.
     * @throws Refused when it was not begun; any other failure leaves the name closed until a later try succeeds
     */
    public void move(String name, UUID from, UUID to, boolean unlink, String licenceName) throws IOException {
        if (bonding == null || !ready) {
            throw new Refused("identity.not-now");
        }
        Move begun = log.open(name);
        if (begun == null) {
            if (!plugin.economy().builtIn().available()) { // it could not be finished: rather not begin
                plugin.getLogger().severe(name + " could not be bound or unbound: data/balances.yml has an error. Correct it, then /" + Brand.COMMAND + " reload.");
                throw new Refused("identity.broken");
            }
            if (!log.inTheWay(name, from, to).isEmpty()) {
                follow(null);
            }
            List<Move> before = log.inTheWay(name, from, to);
            if (!before.isEmpty()) {
                plugin.getLogger().warning(name + " cannot be bound or unbound yet: move " + before.get(0).number + " of " + before.get(0).name + " is not complete.");
                throw new Refused("identity.not-yet");
            }
            closing.add(MoveLog.key(name));
            try {
                settle(name, from, to);
                banned(name, from, to); // again: that took a while
                begun = log.begin(name, from, to, unlink, licenceName);
            } finally {
                closing.remove(MoveLog.key(name));
            }
        }
        run(begun.from.equals(from) && begun.to.equals(to) ? begun : log.begin(name, from, to, unlink, licenceName));
    }

    /** Waits until nobody with this name or one of the UUIDs is here and his last state is on the disk. */
    private void settle(String name, UUID from, UUID to) throws IOException {
        long end = System.currentTimeMillis() + 10_000;
        banned(name, from, to);
        Player squatter = Bukkit.getPlayerExact(name);
        if (squatter != null && !plugin.logins().passed(squatter)) { // the licence is proven, he has not even logged in
            String text = plugin.messages().get("identity.moving", "name", name);
            plugin.sched().entityLater(squatter, () -> squatter.kickPlayer(text), 1L);
        }
        long begun = System.currentTimeMillis();
        for (String why; (why = waiting(name, from, to)) != null; ) {
            if (System.currentTimeMillis() > end) {
                plugin.getLogger().warning("The things of " + name + " do not move yet: " + why + ". Nothing has changed. " + seen(from) + "; " + seen(to));
                throw new Refused("identity.still-here");
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Refused("identity.not-now");
            }
        }
        plugin.getLogger().info(name + " is gone and saved after " + (System.currentTimeMillis() - begun) + " ms of waiting. " + seen(from) + "; " + seen(to));
    }

    /**
     * What the move has to wait for, null = nothing. The server calls the quit event, writes the files and takes the player from
     * its list, one after another in one go (1.16.5 to 26.3, Folia too): who is not in the list any more is saved. The time of
     * the file says nothing: the clock of the disk may be some milliseconds behind, then it looks older than the quit for ever.
     */
    private String waiting(String name, UUID from, UUID to) {
        if (coming(name)) {
            return "somebody is joining under this name right now";
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getUniqueId().equals(from) || p.getUniqueId().equals(to) || MoveLog.key(p.getName()).equals(MoveLog.key(name))) {
                return p.getName() + " (" + p.getUniqueId() + ") is on the server";
            }
        }
        long now = System.currentTimeMillis();
        return fresh(left.get(from), now) || fresh(left.get(to), now) ? "he has left only just now" : null;
    }

    /** Other parts and plugins write a moment after the quit. */
    static boolean fresh(Long quit, long now) {
        return fresh(quit, now, QUIET);
    }

    static boolean fresh(Long since, long now, long limit) {
        return since != null && now - since >= 0 && now - since < limit;
    }

    /** For the log. */
    private String seen(UUID id) {
        File file = files().data(id);
        Long quit = left.get(id);
        return id + ": left " + (quit == null ? "before the start or never" : new java.sql.Timestamp(quit)) + ", file " + file + (file.isFile() ? " written " + new java.sql.Timestamp(file.lastModified()) : " is not there");
    }

    /** A ban is written with the UUID: another one would be free of it. */
    private static void banned(String name, UUID from, UUID to) throws Refused {
        if (Foreign.player(name, from).isBanned() || Foreign.player(name, to).isBanned()) {
            throw new Refused("identity.banned");
        }
    }

    private void say(Move m, String text) {
        plugin.getLogger().info("Move " + m.number + " of " + m.name + ": " + text);
    }

    private boolean coming(String name) {
        Queue<Long> all = coming.get(MoveLog.key(name));
        long now = System.currentTimeMillis();
        return all != null && all.stream().anyMatch(t -> fresh(t, now, closes ? 40_000 : 5_000)); // the server cuts a login after 30 s
    }

    private void run(Move m) throws IOException {
        running.incrementAndGet();
        try {
            steps(m);
        } catch (IOException | RuntimeException | LinkageError e) {
            stuck.put(MoveLog.key(m.name), String.valueOf(e.getMessage()));
            throw e;
        } finally {
            running.decrementAndGet();
        }
    }

    /** One after another: a part has one file for all players. */
    private synchronized void steps(Move m) throws IOException {
        if (log.open(m.name) != m) {
            return;
        }
        long start = System.currentTimeMillis();
        PlayerFiles files = files();
        say(m, m.from + " -> " + m.to + (m.unlink ? " (unlink)" : " (link)") + ", files found under the old UUID: " + files.found(m.from) + ", under the new one: " + files.found(m.to)
                + "; the copy goes to " + files.backup(m).getPath() + " first");
        if (files.move(m)) {
            plugin.getLogger().warning("The UUID " + m.to + " had an inventory of its own. " + m.name + " has the things of " + m.from + " now, the others are only in " + files().backup(m).getPath());
        }
        say(m, "files are in place, under the new UUID: " + files.found(m.to) + ", under the old one: " + files.found(m.from));
        List<String> followed;
        synchronized (parts) {
            for (Map.Entry<String, Part> p : parts.entrySet()) {
                try {
                    p.getValue().move(m.from, m.to);
                } catch (IOException | RuntimeException | LinkageError e) {
                    throw new IOException("the part " + p.getKey() + ": " + e.getMessage(), e);
                }
            }
            followed = new ArrayList<>(parts.keySet());
        }
        say(m, "data of " + Brand.NAME + " moved: " + followed);
        log.later(m, Foreign.STEPS);
        foreign.move(m, files.played(m));
        long told = System.currentTimeMillis();
        tell(m);
        say(m, "other plugins were told, " + PlayerIdentityMoveEvent.getHandlerList().getRegisteredListeners().length + " listen, " + (System.currentTimeMillis() - told) + " ms");
        Bonding b = bonding;
        if (b == null) {
            throw new IOException("the module premium was switched off");
        }
        b.complete(m);
        plugin.names().moved(m.name, m.to);
        synchronized (parts) {
            for (Map.Entry<String, Part> p : parts.entrySet()) {
                if (!followed.contains(p.getKey())) { // its module was switched on in between
                    p.getValue().move(m.from, m.to);
                    followed.add(p.getKey());
                }
            }
            if (log.open().size() == 1) {
                log.mark(followed, m.number);
            }
            log.done(m);
        }
        stuck.remove(MoveLog.key(m.name));
        pets.loaded();
        left.remove(m.from);
        plugin.getLogger().info(m.name + (m.unlink ? " has the UUID of an offline server again: " : " plays under the UUID of his licence now: ") + m.to
                + " (before: " + m.from + "). " + (System.currentTimeMillis() - start) + " ms, the old files are kept in " + files.backup(m).getPath());
    }

    /** Other plugins get a few seconds. One that fails or hangs has missed the event, but the name is not closed for it. */
    private void tell(Move m) {
        CountDownLatch end = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                Bukkit.getPluginManager().callEvent(new PlayerIdentityMoveEvent(m.name, m.from, m.to, m.unlink));
            } catch (RuntimeException | LinkageError e) {
                plugin.trouble("Another plugin could not follow " + m.name + " to his new UUID", e);
            } finally {
                end.countDown();
            }
        }, "StartyFy identity event");
        t.setDaemon(true);
        t.start();
        try {
            if (!end.await(HANDLER_SECONDS, TimeUnit.SECONDS)) {
                StringBuilder where = new StringBuilder();
                for (StackTraceElement s : t.getStackTrace()) {
                    where.append("\n    at ").append(s);
                }
                plugin.getLogger().severe("Another plugin needs longer than " + HANDLER_SECONDS + " s to follow " + m.name + " to his new UUID. StartyFy goes on, that plugin may still have his data under "
                        + m.from + ". It is here now:" + where);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---------------------------------------------------------------- who is here

    /** The last line: a bound name comes in under its licence or not at all, whichever module is on. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String no = wrong(event.getName(), event.getUniqueId());
        if (no != null && moving(event.getName())) {
            again(15_000); // an empty server may pause, then no timer does it
        }
        if (no != null) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, no);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPassed(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            long now = System.currentTimeMillis();
            coming.compute(MoveLog.key(event.getName()), (k, all) -> {
                Queue<Long> q = all == null ? new ConcurrentLinkedQueue<>() : all;
                q.removeIf(t -> !fresh(t, now, 40_000));
                q.add(now);
                return q;
            });
        }
    }

    /** Paper and Folia tell when a login is cut off before the world; without that nobody would notice, so the wait for it is short. */
    @SuppressWarnings("unchecked")
    public void watchLogins() {
        log.links().forEach(foreign::teach); // before anybody can ask for a name
        try {
            Class<? extends Event> type = (Class<? extends Event>) Class.forName("com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent");
            Method name = type.getMethod("getPlayerName");
            Bukkit.getPluginManager().registerEvent(type, this, EventPriority.MONITOR, (l, e) -> {
                try {
                    if (type.isInstance(e)) {
                        String key = MoveLog.key((String) name.invoke(e));
                        if (!quitting.remove(key)) {
                            arrived(key);
                        }
                    }
                } catch (ReflectiveOperationException x) {
                    throw new org.bukkit.event.EventException(x);
                }
            }, plugin);
            closes = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            closes = false; // Spigot
        }
    }

    /** One login under this name is over, in the world or cut off. */
    private void arrived(String key) {
        coming.computeIfPresent(key, (k, all) -> {
            all.poll();
            return all.isEmpty() ? null : all;
        });
    }

    private String wrong(String name, UUID id) {
        if (moving(name) || closing.contains(MoveLog.key(name))) {
            String why = stuck.get(MoveLog.key(name));
            return why == null ? plugin.messages().get("identity.moving", "name", name)
                    : plugin.messages().get("identity.stuck", "name", name, "error", me.tearsmilk.startyfy.util.Messages.literal(why));
        }
        UUID must = log.linked(name);
        if (must == null || must.equals(id)) { // the UUID itself may have been left behind while he was between login and join
            return log.current(id).equals(id) ? null : plugin.messages().get("identity.moving", "name", name);
        }
        plugin.getLogger().warning(name + " was turned away: he came with the UUID " + id + ", but the name is bound to the licence " + must
                + (bonding == null ? " and the module premium, which checks it, is off. Switch it on." : "."));
        return plugin.messages().get(bonding == null ? "identity.off" : "identity.wrong", "name", name);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        followSoon(event.getPlayer().getName());
        arrived(MoveLog.key(event.getPlayer().getName()));
        String no = wrong(event.getPlayer().getName(), event.getPlayer().getUniqueId());
        if (no != null) { // the move began while he was on his way in
            event.setJoinMessage(null);
            doomed.add(event.getPlayer().getUniqueId());
            event.getPlayer().setPersistent(false); // not saved when he goes: his files are on the way or already gone, an old copy must not come back
            plugin.getLogger().warning(event.getPlayer().getName() + " (" + event.getPlayer().getUniqueId() + ") was still joining when his things moved: he is turned away and not saved.");
            plugin.sched().entityLater(event.getPlayer(), () -> event.getPlayer().kickPlayer(no), 1L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        left.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        doomed.remove(event.getPlayer().getUniqueId());
        if (closes) {
            quitting.add(MoveLog.key(event.getPlayer().getName()));
        }
        if (left.size() > 5000) {
            long old = System.currentTimeMillis() - 60_000;
            left.values().removeIf(t -> t < old);
        }
    }

    private void hold(Entity who, Cancellable event) {
        if (!doomed.isEmpty() && doomed.contains(who.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEntityEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        hold(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        hold(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        hold(event.getEntity(), event);
    }
}
