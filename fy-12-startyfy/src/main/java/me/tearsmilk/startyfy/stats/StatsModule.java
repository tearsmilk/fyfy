package me.tearsmilk.startyfy.stats;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.economy.BuiltInEconomy;
import me.tearsmilk.startyfy.economy.Economy;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.rubies.RubiesModule;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Numbers;
import me.tearsmilk.startyfy.util.Problems;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /stats, /top and everything other plugins show of it. */
public final class StatsModule extends Module implements Listener {

    private static final Pattern PLACE = Pattern.compile("([a-z]+)_(\\d{1,4})_(name|value|raw)");

    private volatile Book book;
    private volatile Map<Kind, Ranking> tops = new EnumMap<>(Kind.class);
    private volatile String separator = ",";
    private volatile int size = 10;
    private volatile Set<String> without = Collections.emptySet();
    private volatile boolean counting;
    private int seconds;

    public StatsModule(StartyFyPlugin plugin) {
        super(plugin, "stats");
    }

    @Override
    protected void reload(Problems problems) {
        separator = conf().getString("number-separator");
        size = Math.max(3, Math.min(50, conf().getInt("page")));
        Set<String> names = new HashSet<>();
        conf().getStringList("without").forEach(n -> names.add(n.toLowerCase(Locale.ROOT)));
        without = names;
    }

    @Override
    protected void enable() {
        File file = new File(plugin.getDataFolder(), "data/stats.txt");
        boolean first = !file.exists();
        try {
            book = new Book(file);
        } catch (IOException e) {
            throw new IllegalStateException("data/stats.txt: " + e.getMessage(), e);
        }
        identity("stats", (from, to) -> book.move(from, to));
        listen(this);
        plugin.placeholders().add("stats", (p, rest) -> p == null ? "" : stats(p.getUniqueId(), rest));
        plugin.placeholders().add("top", (p, rest) -> top(rest));
        plugin.placeholders().add("rank", (p, rest) -> {
            Kind k = Kind.of(rest);
            int place = k == null || p == null || !on() ? 0 : ranking(k).rank(p.getUniqueId());
            return k == null ? null : place == 0 ? "-" : String.valueOf(place);
        });
        command("stats").everyone().run(this::show).complete((s, a) -> a.length == 1 ? null : Collections.emptyList());
        command("top").everyone().run(this::ranking).complete((s, a) -> {
            List<String> out = new ArrayList<>();
            for (Kind k : a.length == 1 ? Kind.values() : new Kind[0]) {
                out.add(k == Kind.RUBIES ? "amethysts" : k.id); // rubies still works
            }
            return out;
        });
        Bukkit.getOnlinePlayers().forEach(p -> plugin.sched().entity(p, () -> look(p)));
        if (first) {
            List<File> folders = new ArrayList<>();
            for (World w : Bukkit.getWorlds()) {
                folders.add(new File(w.getWorldFolder(), "stats"));
                folders.add(new File(w.getWorldFolder(), "players/stats"));
            }
            plugin.work(() -> {
                old(folders);
                count();
            });
        }
        seconds = 55; // the first count soon after the start
        every(20L, this::second);
    }

    @Override
    protected void disable() {
        Book b = book;
        if (b != null) {
            plugin.io(() -> save(b));
        }
    }

    private void second() {
        seconds++;
        if (seconds % 5 == 0) {
            Bukkit.getOnlinePlayers().forEach(p -> plugin.sched().entity(p, () -> look(p)));
        }
        if (seconds % 60 == 0 && !counting) {
            counting = true;
            plugin.work(() -> {
                try {
                    count();
                } finally {
                    counting = false;
                }
            });
        }
        if (seconds % 300 == 0) {
            Book b = book;
            plugin.io(() -> save(b));
        }
    }

    private void save(Book b) {
        try {
            b.save();
        } catch (IOException e) {
            plugin.trouble("data/stats.txt", e);
        }
    }

    // ---------------------------------------------------------------- collecting

    /** On his thread. */
    private void look(Player p) {
        if (!on()) {
            return;
        }
        Economy e = plugin.economy().resolve(null);
        double has = e == null ? 0 : e.balance(p);
        book.put(p.getUniqueId(), new Book.Page(p.getName(), p.getStatistic(Statistic.PLAYER_KILLS), p.getStatistic(Statistic.DEATHS), p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L,
                Double.isNaN(has) ? 0 : (long) Math.floor(has)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        look(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        look(event.getPlayer());
    }

    /** Players from before this part was here, out of the files of the game. Once, in the background. */
    private void old(List<File> folders) {
        int n = 0;
        for (File folder : folders) {
            File[] files = folder.listFiles((d, name) -> name.length() == 41 && name.endsWith(".json"));
            for (File f : files == null ? new File[0] : files) {
                try {
                    UUID id = UUID.fromString(f.getName().substring(0, 36));
                    String name = book.pages.containsKey(id) ? null : Bukkit.getOfflinePlayer(id).getName();
                    if (name != null) {
                        String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                        book.put(id, new Book.Page(name, Book.number(json, "player_kills"), Book.number(json, "deaths"), Book.number(json, "play_time", "play_one_minute") / 20, 0));
                        n++;
                    }
                } catch (IOException | RuntimeException e) {
                    // he is counted when he joins
                }
            }
        }
        if (n > 0) {
            plugin.getLogger().info("Statistics of " + n + " players are taken from the files of the game");
        }
    }

    /** In the background. */
    private void count() {
        Map<Kind, Map<UUID, Long>> values = new EnumMap<>(Kind.class);
        for (Kind k : Kind.values()) {
            values.put(k, new HashMap<>());
        }
        Map<UUID, String> names = new HashMap<>();
        book.pages.forEach((id, p) -> {
            names.put(id, p.name);
            values.get(Kind.KILLS).put(id, p.kills);
            values.get(Kind.DEATHS).put(id, p.deaths);
            values.get(Kind.PLAYTIME).put(id, p.playtime);
            values.get(Kind.BALANCE).put(id, p.balance);
        });
        Economy e = plugin.economy().resolve(null);
        if (e instanceof BuiltInEconomy) { // it knows them all, also who was given something while he was away
            ((BuiltInEconomy) e).all(names.keySet()).forEach((id, sum) -> values.get(Kind.BALANCE).put(id, (long) Math.floor(sum)));
        }
        Module rubies = plugin.modules().get("rubies");
        if (rubies instanceof RubiesModule && rubies.on()) {
            ((RubiesModule) rubies).all().forEach((id, sum) -> {
                values.get(Kind.RUBIES).put(id, sum);
                names.computeIfAbsent(id, ((RubiesModule) rubies)::nameOf);
            });
        }
        Map<Kind, Ranking> next = new EnumMap<>(Kind.class);
        values.forEach((k, v) -> next.put(k, Ranking.of(v, names::get, without)));
        tops = next;
    }

    // ---------------------------------------------------------------- answers

    private static long value(Ranking r, UUID id) {
        for (Ranking.Place p : r.places) {
            if (p.id.equals(id)) {
                return p.value;
            }
        }
        return 0;
    }

    private Ranking ranking(Kind k) {
        return tops.getOrDefault(k, Ranking.EMPTY);
    }

    /** Of anybody, as fresh as it is known. */
    private long value(UUID id, Kind k) {
        Book.Page p = book.pages.get(id);
        switch (k) {
            case RUBIES:
                return plugin.rubies().get(id);
            case BALANCE:
                Economy e = plugin.economy().resolve(null);
                return e instanceof BuiltInEconomy ? (long) Math.floor(e.balance(Bukkit.getOfflinePlayer(id))) : p == null ? 0 : p.balance;
            case KILLS:
                return p == null ? 0 : p.kills;
            case DEATHS:
                return p == null ? 0 : p.deaths;
            default:
                return p == null ? 0 : p.playtime;
        }
    }

    private String text(Kind k, long value) {
        Messages m = plugin.messages();
        return k == Kind.PLAYTIME ? Numbers.played(value, m.raw("tab.day", "d"), m.raw("tab.hour", "h"), m.raw("tab.minute", "m")) : Numbers.of(value, separator);
    }

    private String stats(UUID id, String rest) {
        boolean raw = rest.endsWith("_raw");
        Kind k = Kind.of(raw ? rest.substring(0, rest.length() - 4) : rest);
        return k == null ? null : !on() ? "" : raw ? String.valueOf(value(id, k)) : text(k, value(id, k));
    }

    private String top(String rest) {
        Matcher m = PLACE.matcher(rest);
        Kind k = m.matches() ? Kind.of(m.group(1)) : null;
        if (k == null) {
            return null;
        }
        Ranking.Place p = on() ? ranking(k).at(Integer.parseInt(m.group(2))) : null;
        return p == null ? m.group(3).equals("name") ? "-" : "0" : m.group(3).equals("name") ? p.name : m.group(3).equals("raw") ? String.valueOf(p.value) : text(k, p.value);
    }

    // ---------------------------------------------------------------- commands

    private void show(CommandSender s, String[] a) {
        if (a.length > 0 && s.isPermissionSet("startyfy.stats.others") && !s.hasPermission("startyfy.stats.others")) { // the tops show it to all anyway
            plugin.messages().send(s, "command.no-permission", "permission", "startyfy.stats.others");
            return;
        }
        if (a.length == 0 && !(s instanceof Player)) {
            throw new Commands.Usage();
        }
        OfflinePlayer o = a.length == 0 ? (Player) s : plugin.names().find(a[0]);
        if (o == null) {
            plugin.messages().send(s, "stats.nobody", "player", Messages.literal(a[0]));
            return;
        }
        if (s instanceof Player && o == s) {
            look((Player) s);
        }
        UUID id = o.getUniqueId();
        s.sendMessage(plugin.messages().line(s, "stats.title", "player", Messages.literal(plugin.names().name(o, a.length > 0 ? a[0] : null))));
        for (Kind k : Kind.values()) {
            if (k == Kind.RUBIES && !plugin.rubies().available()) {
                continue;
            }
            int place = ranking(k).rank(id);
            s.sendMessage(plugin.messages().line(s, "stats.line", "what", plugin.messages().raw("stats.kind." + k.id, k.id), "value", text(k, value(id, k)),
                    "place", place == 0 ? "" : plugin.messages().raw("stats.place", "").replace("{place}", String.valueOf(place))));
        }
    }

    private void ranking(CommandSender s, String[] a) {
        Kind k = a.length == 0 ? null : Kind.of(a[0]);
        if (k == null) {
            throw new Commands.Usage();
        }
        Ranking r = ranking(k);
        int pages = r.pages(size);
        int page = a.length > 1 && a[1].matches("\\d{1,6}") ? Math.max(1, Math.min(pages, Integer.parseInt(a[1]))) : 1;
        s.sendMessage(plugin.messages().line(s, "stats.top", "what", plugin.messages().raw("stats.kind." + k.id, k.id), "page", String.valueOf(page), "pages", String.valueOf(pages)));
        for (int i = (page - 1) * size + 1; i <= page * size && r.at(i) != null; i++) {
            s.sendMessage(plugin.messages().line(s, "stats.top-line", "place", String.valueOf(r.at(i).rank), "player", Messages.literal(r.at(i).name), "value", text(k, r.at(i).value)));
        }
        if (r.places.isEmpty()) {
            s.sendMessage(plugin.messages().line(s, "stats.top-empty"));
        }
        int mine = s instanceof Player ? r.rank(((Player) s).getUniqueId()) : 0;
        if (mine > 0) {
            s.sendMessage(plugin.messages().line(s, "stats.top-you", "place", String.valueOf(mine), "value", text(k, value(r, ((Player) s).getUniqueId()))));
        }
    }
}
