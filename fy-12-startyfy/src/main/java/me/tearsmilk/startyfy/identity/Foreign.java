package me.tearsmilk.startyfy.identity;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.economy.CmiEconomy;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.economy.PointsEconomy;
import me.tearsmilk.startyfy.economy.VaultEconomy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the server and other plugins keep under a UUID: operator, whitelist, groups of LuckPerms, money of Vault and
 * PlayerPoints. Trouble there does not stop the move, the step is done later.
 */
final class Foreign {

    private final StartyFyPlugin plugin;
    private final MoveLog log;
    /** When the trouble with a step was written into the log. */
    private final Map<String, Long> told = new ConcurrentHashMap<>();

    Foreign(StartyFyPlugin plugin, MoveLog log) {
        this.plugin = plugin;
        this.log = log;
    }

    /** All steps, in this order. */
    static final Set<String> STEPS = Collections.unmodifiableSet(new TreeSet<>(Arrays.asList("groups", "money", "server")));

    /**
     * Does what is still to be done of this move; a step that fails or finds no time stays in the log for the next chance.
     * @param played he had something under the old UUID; else his money is under the new one already
     */
    void move(Move m, boolean played) throws IOException {
        Set<String> left = log.later(m);
        for (String step : log.later(m)) {
            try {
                if (step.equals("server")) {
                    main(() -> server(m));
                } else if (step.equals("groups")) {
                    groups(m);
                } else if (played) {
                    main(() -> money(m));
                }
                left.remove(step);
                log.later(m, left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception | LinkageError e) {
                long now = System.currentTimeMillis();
                Long last = told.get(step + m.number);
                if (last != null && now - last < 10 * 60_000) {
                    continue;
                }
                told.put(step + m.number, now);
                plugin.trouble((step.equals("server") ? "Operator or whitelist" : step.equals("money") ? "The money in another plugin" : "The groups in LuckPerms") + " of " + m.name + " (" + m.from + " -> " + m.to
                        + ") did not follow yet. It is tried again at his next login, at the next start and every minute", e);
            }
        }
    }

    private interface Task {
        void run() throws Exception;
    }

    /** On the main (Folia: global) thread, and waits for it. Also while an empty server pauses: then the scheduler of the plugins stands still. */
    private void main(Task task) throws Exception {
        CompletableFuture<Void> end = new CompletableFuture<>();
        AtomicBoolean open = new AtomicBoolean(true);
        Runnable run = () -> {
            if (!open.getAndSet(false)) {
                return; // too late, the next try does it
            }
            try {
                task.run();
                end.complete(null);
            } catch (Exception | LinkageError e) {
                end.completeExceptionally(e);
            }
        };
        Object craft = Bukkit.getServer();
        Object server = plugin.sched().isFolia() ? null : craft.getClass().getMethod("getServer").invoke(craft);
        if (server instanceof Executor) {
            ((Executor) server).execute(run);
        } else {
            plugin.sched().global(run);
        }
        try {
            end.get(8, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            open.set(false);
            throw new IOException("the server had no time for it", e);
        }
    }

    // ---------------------------------------------------------------- the server

    /** GameProfile, or NameAndId on new versions: what the server asks for. */
    private static Object profile(Class<?> type, String name, UUID id) throws ReflectiveOperationException {
        Constructor<?> c = type.getDeclaredConstructor(UUID.class, String.class);
        c.setAccessible(true);
        return c.newInstance(id, name);
    }

    /** The server finds the UUID of an offline player in usercache.json, by name; it forgets a name after a month. */
    void teach(String name, UUID id) {
        try {
            Object craft = Bukkit.getServer();
            Object cache = cache(craft.getClass().getMethod("getServer").invoke(craft), 0);
            if (cache == null) {
                throw new NoSuchFieldException("the list of names");
            }
            for (Method m : cache.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 1 && m.getReturnType() == void.class && (p[0].getSimpleName().equals("GameProfile") || p[0].getSimpleName().equals("NameAndId"))) {
                    m.invoke(cache, profile(p[0], name, id));
                    return;
                }
            }
            throw new NoSuchMethodException("an entry in the list of names");
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("The server could not be told that " + name + " has the UUID " + id + " now, other plugins may find him only after his next login: " + e);
        }
    }

    private static Object cache(Object from, int depth) throws ReflectiveOperationException {
        for (Class<?> c = from.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                String type = f.getType().getSimpleName();
                boolean found = type.equals("UserCache") || type.equals("GameProfileCache") || type.endsWith("UserNameToIdResolver");
                if (Modifier.isStatic(f.getModifiers()) || !found && !(depth == 0 && type.equals("Services"))) {
                    continue;
                }
                f.setAccessible(true);
                Object value = f.get(from);
                Object cache = value == null || found ? value : cache(value, 1);
                if (cache != null) {
                    return cache;
                }
            }
        }
        return null;
    }

    /** With the name: operators and the whitelist are written with it, and some economies ask for it. */
    static OfflinePlayer player(String name, UUID id) {
        Object craft = Bukkit.getServer();
        for (Method m : craft.getClass().getMethods()) {
            if (m.getName().equals("getOfflinePlayer") && m.getParameterTypes()[0] != String.class && m.getParameterTypes()[0] != UUID.class) {
                try {
                    return (OfflinePlayer) m.invoke(craft, profile(m.getParameterTypes()[0], name, id));
                } catch (ReflectiveOperationException | RuntimeException e) {
                    break;
                }
            }
        }
        return Bukkit.getOfflinePlayer(id);
    }

    private void server(Move m) throws IOException {
        OfflinePlayer from = player(m.name, m.from);
        OfflinePlayer to = player(m.name, m.to);
        if (from.isOp()) {
            int level = level(m.from);
            if (level == defaultLevel()) {
                to.setOp(true);
                plugin.getLogger().info(m.name + " is an operator under the new UUID");
            } else {
                plugin.getLogger().warning(m.name + " was an operator of level " + level + ". A plugin can only give the level of server.properties, so he is no operator now: set him in ops.json with the UUID " + m.to);
            }
            from.setOp(false);
        }
        if (from.isWhitelisted()) {
            to.setWhitelisted(true);
            from.setWhitelisted(false);
        }
    }

    /** From ops.json: there is no other way to ask. 0 = not found */
    private static int level(UUID id) throws IOException {
        File f = new File("ops.json");
        if (f.isFile()) {
            @SuppressWarnings("deprecation")
            JsonElement all = new JsonParser().parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (JsonElement e : all.getAsJsonArray()) {
                if (e.getAsJsonObject().get("uuid").getAsString().equalsIgnoreCase(id.toString())) {
                    return e.getAsJsonObject().get("level").getAsInt();
                }
            }
        }
        return 0;
    }

    private static int defaultLevel() throws IOException {
        Properties p = new Properties();
        File f = new File("server.properties");
        if (f.isFile()) {
            try (InputStream in = Files.newInputStream(f.toPath())) {
                p.load(in);
            }
        }
        try {
            return Integer.parseInt(p.getProperty("op-permission-level", "4").trim());
        } catch (NumberFormatException e) {
            return 4;
        }
    }

    // ---------------------------------------------------------------- other plugins

    /** Vault only passes on to our own economy: that money goes with the parts. */
    private boolean ours() {
        for (RegisteredServiceProvider<?> r : Bukkit.getServicesManager().getRegistrations(plugin)) {
            if (r.getService().getName().equals("net.milkbowl.vault.economy.Economy")) {
                RegisteredServiceProvider<?> first = Bukkit.getServicesManager().getRegistration(r.getService());
                return first == null || first.getPlugin() == plugin;
            }
        }
        return false;
    }

    private void money(Move m) throws IOException {
        Economy vault = new VaultEconomy();
        for (Economy economy : new Economy[] {vault.available() && !ours() ? vault : new CmiEconomy(), new PointsEconomy()}) { // two names for one purse do no harm: the second finds nothing
            if (economy.available()) {
                double sum = Purses.move(log, m, economy, player(m.name, m.from), player(m.name, m.to));
                plugin.getLogger().info("Money of " + m.name + " in " + economy.id() + ": " + sum + " moved");
            }
        }
    }

    /** Groups and permissions; first the new user is saved, then the old one is emptied. */
    private void groups(Move m) throws Exception {
        Plugin perms = Bukkit.getPluginManager().getPlugin("LuckPerms");
        if (perms == null) {
            return;
        }
        Object api = null;
        ClassLoader loader = null;
        for (RegisteredServiceProvider<?> r : Bukkit.getServicesManager().getRegistrations(perms)) {
            if (r.getService().getName().equals("net.luckperms.api.LuckPerms")) {
                api = r.getProvider();
                loader = r.getService().getClassLoader();
            }
        }
        if (api == null) {
            throw new IOException("LuckPerms is installed but does not work");
        }
        Class<?> manager = Class.forName("net.luckperms.api.model.user.UserManager", true, loader);
        Class<?> user = Class.forName("net.luckperms.api.model.user.User", true, loader);
        Class<?> map = Class.forName("net.luckperms.api.model.data.NodeMap", true, loader);
        Class<?> node = Class.forName("net.luckperms.api.node.Node", true, loader);
        Object users = Class.forName("net.luckperms.api.LuckPerms", true, loader).getMethod("getUserManager").invoke(api);
        Object from = wait(manager.getMethod("loadUser", UUID.class).invoke(users, m.from));
        Object old = user.getMethod("data").invoke(from);
        List<Object> nodes = new ArrayList<>((Collection<?>) map.getMethod("toCollection").invoke(old));
        boolean nothing = true;
        for (Object n : nodes) {
            nothing &= node.getMethod("getKey").invoke(n).equals("group.default");
        }
        if (nothing) {
            return;
        }
        Object to = wait(manager.getMethod("loadUser", UUID.class).invoke(users, m.to));
        Object data = user.getMethod("data").invoke(to);
        for (Object n : nodes) {
            map.getMethod("add", node).invoke(data, n);
        }
        user.getMethod("setPrimaryGroup", String.class).invoke(to, user.getMethod("getPrimaryGroup").invoke(from));
        wait(manager.getMethod("saveUser", user).invoke(users, to));
        wait(manager.getMethod("savePlayerData", UUID.class, String.class).invoke(users, m.to, m.name));
        map.getMethod("clear").invoke(old);
        wait(manager.getMethod("saveUser", user).invoke(users, from));
        plugin.getLogger().info("LuckPerms: " + nodes.size() + " entries of " + m.name + " moved");
    }

    private static Object wait(Object future) throws Exception {
        return ((CompletableFuture<?>) future).get(10, TimeUnit.SECONDS);
    }
}
