package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PrivateMessageEvent;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Records;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/** /msg, /reply, /ignore. */
final class Letters {

    private static final UUID CONSOLE = new UUID(0, 0);

    private final StartyFyPlugin plugin;
    private final BaseModule base;
    private final NamespacedKey key;
    /** of those who are here */
    private final Map<UUID, Set<UUID>> ignored = new ConcurrentHashMap<>();
    /** One record for each, the ids with spaces between; also when the list is empty again. */
    private final Records lists;
    /** whom /reply answers */
    private final Map<UUID, UUID> last = new ConcurrentHashMap<>();

    Letters(StartyFyPlugin plugin, BaseModule base) throws IOException {
        this.plugin = plugin;
        this.base = base;
        key = Brand.key("ignored");
        lists = new Records(new File(plugin.getDataFolder(), "data/ignored.txt"),
                k -> plugin.getLogger().warning("data/ignored.txt: a wrong line for " + k));
    }

    private static UUID id(CommandSender s) {
        return s instanceof Player ? ((Player) s).getUniqueId() : CONSOLE;
    }

    void load(Player p) {
        String[] saved = lists.look(p.getUniqueId()).get("");
        String text = saved != null ? saved[0] : p.getPersistentDataContainer().get(key, PersistentDataType.STRING); // older versions: a crash took it back
        ignored.put(p.getUniqueId(), read(text, plugin.identities()::current));
    }

    /** @param current a list may have been written before one of them got his other UUID */
    static Set<UUID> read(String text, UnaryOperator<UUID> current) {
        Set<UUID> set = ConcurrentHashMap.newKeySet();
        for (String s : text == null ? new String[0] : text.split(" ")) {
            try {
                if (!s.isEmpty()) {
                    set.add(current.apply(UUID.fromString(s)));
                }
            } catch (IllegalArgumentException e) {
                // the others still count
            }
        }
        return set;
    }

    void left(UUID id) {
        ignored.remove(id);
        last.remove(id);
    }

    /** Another UUID for the same player: those who ignore him go on, and he goes on with his own list. */
    void move(UUID from, UUID to) throws IOException {
        lists.move(from, to);
        move(ignored, last, from, to);
    }

    static void move(Map<UUID, Set<UUID>> ignored, Map<UUID, UUID> last, UUID from, UUID to) {
        for (Set<UUID> set : ignored.values()) {
            if (set.remove(from)) {
                set.add(to);
            }
        }
        last.replaceAll((who, whom) -> whom.equals(from) ? to : whom);
        UUID whom = last.remove(from);
        if (whom != null) {
            last.put(to, whom);
        }
    }

    boolean ignores(UUID who, UUID whom) {
        return ignored.getOrDefault(who, Collections.emptySet()).contains(whom);
    }

    void write(CommandSender s, String[] args) {
        CommandSender to = args[0].equalsIgnoreCase("console") ? Bukkit.getConsoleSender() : base.online(s, args[0]);
        if (to != null) {
            send(s, to, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        }
    }

    void reply(CommandSender s, String[] args) {
        UUID id = last.get(id(s));
        CommandSender to = id == null ? null : id.equals(CONSOLE) ? Bukkit.getConsoleSender() : Bukkit.getPlayer(id);
        if (to == null) {
            plugin.messages().send(s, "msg.nobody");
        } else {
            send(s, to, String.join(" ", args));
        }
    }

    private void send(CommandSender from, CommandSender to, String text) {
        if (from == to) {
            plugin.messages().send(from, "msg.self");
            return;
        }
        if (from instanceof Player && !plugin.mayTalk((Player) from)) {
            return;
        }
        if (to instanceof Player && !plugin.logins().passed((Player) to)) {
            plugin.messages().send(from, "command.no-player", "player", to.getName());
            return;
        }
        if (ignores(id(from), id(to))) {
            plugin.messages().send(from, "msg.you-ignore", "player", to.getName());
            return;
        }
        if (ignores(id(to), id(from)) && !from.hasPermission("startyfy.msg.force")) {
            plugin.messages().send(from, "msg.ignored", "player", to.getName());
            return;
        }
        PrivateMessageEvent event = new PrivateMessageEvent(from, to, text);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }
        String shown = Messages.literal(event.getText());
        String console = plugin.messages().raw("msg.console", "Console");
        String a = from instanceof Player ? from.getName() : console;
        String b = to instanceof Player ? to.getName() : console;
        from.sendMessage(plugin.messages().line(from, "msg.to", "player", b, "text", shown));
        to.sendMessage(plugin.messages().line(to, "msg.from", "player", a, "text", shown));
        if (to instanceof Player) {
            Player p = (Player) to;
            String sound = base.conf().getString("msg-sound");
            if (!sound.isEmpty()) {
                plugin.sched().with(p, () -> p.playSound(p.getLocation(), sound, 1f, 1.4f));
            }
        }
        last.put(id(to), id(from));
        last.put(id(from), id(to));
    }

    void ignore(Player p, String[] args) {
        Set<UUID> mine = ignored.computeIfAbsent(p.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
        if (args.length == 0) {
            String list = mine.stream().map(Bukkit::getOfflinePlayer).map(o -> plugin.names().name(o, null)).collect(Collectors.joining(", "));
            plugin.messages().send(p, "msg.ignore-list", "list", list.isEmpty() ? "-" : list);
            return;
        }
        OfflinePlayer o = base.known(args[0]);
        if (o == null || o.getUniqueId().equals(p.getUniqueId())) {
            plugin.messages().send(p, "base.never-seen", "player", Messages.literal(args[0]));
            return;
        }
        boolean added = mine.add(o.getUniqueId());
        if (!added) {
            mine.remove(o.getUniqueId());
        }
        UUID id = p.getUniqueId();
        lists.of(id).put("", new String[] {mine.stream().map(UUID::toString).collect(Collectors.joining(" "))});
        plugin.io(() -> {
            try {
                lists.write(id, "");
            } catch (IOException e) {
                plugin.trouble("data/ignored.txt", e);
            }
        });
        plugin.messages().send(p, added ? "msg.ignore-on" : "msg.ignore-off", "player", Messages.literal(plugin.names().name(o, args[0])));
        Compat.actionBar(p, "");
    }
}
