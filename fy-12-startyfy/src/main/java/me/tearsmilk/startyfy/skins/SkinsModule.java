package me.tearsmilk.startyfy.skins;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.gui.Icons;
import me.tearsmilk.startyfy.gui.Pages;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.service.Skins;
import me.tearsmilk.startyfy.util.Heads;
import me.tearsmilk.startyfy.util.Records;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Skins by the name of a licence, for servers without online mode. */
public final class SkinsModule extends Module implements Listener, Skins {

    /** What a player has chosen himself. */
    private static final class Choice {
        final String name;
        final Skin skin;

        Choice(String name, Skin skin) {
            this.name = name;
            this.skin = skin;
        }
    }

    private static final int LAST = 21;

    private Wardrobe wardrobe;
    private Dresser dresser;
    private Records choices;
    private final NamespacedKey last;
    private final Map<UUID, Skin> worn = new ConcurrentHashMap<>();
    private final Map<UUID, Long> pauses = new ConcurrentHashMap<>();
    private volatile boolean byName;
    private volatile List<String> defaults = Collections.emptyList();
    private volatile Set<String> forbidden = Collections.emptySet();
    private volatile long pause;
    private volatile long joinWait;

    public SkinsModule(StartyFyPlugin plugin) {
        super(plugin, "skins", "SkinsRestorer");
        last = Brand.key("last_skins");
    }

    @Override
    protected void reload(Problems problems) {
        byName = conf().getBoolean("skin-of-same-name");
        defaults = conf().getStringList("default-skins");
        Set<String> no = new HashSet<>();
        conf().getStringList("forbidden").forEach(n -> no.add(n.toLowerCase(Locale.ROOT)));
        forbidden = no;
        pause = Math.max(0, conf().getInt("pause-seconds")) * 1000L;
        joinWait = Math.max(0, Math.min(5000, conf().getInt("join-wait-millis")));
        if (wardrobe != null) {
            settings();
        }
    }

    private void settings() {
        wardrobe.keepMillis = Math.max(1, conf().getInt("cache-hours")) * 3_600_000L;
        wardrobe.perMinute = Math.max(4, Math.min(300, conf().getInt("requests-per-minute")));
    }

    @Override
    protected void enable() {
        try {
            wardrobe = new Wardrobe(plugin);
            settings();
            choices = new Records(new File(plugin.getDataFolder(), "data/skins.txt"),
                    key -> plugin.getLogger().warning("data/skins.txt: a wrong line for " + key));
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        identity("skins", choices::move);
        dresser = new Dresser(plugin);
        plugin.skins(this);
        listen(this);
        command("skin", "skins").everyone().run(this::command).complete(this::words);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> later(p));
        }
    }

    @Override
    protected void disable() {
        plugin.skins(null);
        worn.clear();
    }

    // ---------------------------------------------------------------- which skin

    /** What he has chosen himself, or null. */
    private Choice choice(UUID id) {
        String[] f = choices.look(id).get("");
        return f == null || f.length < 3 ? null : new Choice(f[0], new Skin(f[1], f[2]));
    }

    /** What a player without a choice wears. Any thread. */
    private CompletableFuture<Skin> usual(UUID id, String name) {
        UUID licence = plugin.licences().licence(name);
        CompletableFuture<Skin> own = licence != null ? wardrobe.find(licence.toString(), false)
                : byName ? wardrobe.find(name, false) : CompletableFuture.completedFuture(null);
        List<String> all = defaults;
        return own.thenCompose(s -> s != null || all.isEmpty() ? CompletableFuture.completedFuture(s)
                : wardrobe.find(all.get(Math.floorMod(id.hashCode(), all.size())), false));
    }

    @Override
    public CompletableFuture<Skin> find(String name) {
        return wardrobe.find(name, false).exceptionally(e -> null);
    }

    @Override
    public Skin of(Player player) {
        return worn.get(player.getUniqueId());
    }

    // ---------------------------------------------------------------- the join

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        UUID id = event.getUniqueId();
        Choice c = choice(id);
        Skin skin = c == null ? null : c.skin;
        if (c == null) {
            Skin own = dresser.worn(event);
            if (own != null) { // the login has proved his licence, the picture of it is there and fresh
                worn.put(id, own);
                return;
            }
            try {
                skin = usual(id, event.getName()).get(joinWait, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | TimeoutException e) {
                return; // it comes after the join
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (skin != null && Bukkit.getPlayer(id) == null && dresser.before(event, skin)) {
            worn.put(id, skin);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (!worn.containsKey(event.getPlayer().getUniqueId())) {
            later(event.getPlayer());
        }
    }

    private void later(Player p) {
        Choice c = choice(p.getUniqueId());
        if (c != null) {
            wear(p, c.skin);
            return;
        }
        Skin own = plugin.licences().licence(p.getName()) == null ? null : dresser.worn(p);
        if (own != null) {
            worn.put(p.getUniqueId(), own);
            return;
        }
        usual(p.getUniqueId(), p.getName()).whenComplete((skin, error) -> {
            if (skin != null && choice(p.getUniqueId()) == null) {
                plugin.sched().entity(p, () -> wear(p, skin));
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        worn.remove(event.getPlayer().getUniqueId());
        pauses.remove(event.getPlayer().getUniqueId());
    }

    /** On the thread of the player. A dead one gets it when he lives again: the picture of the world is sent anew. */
    private void wear(Player p, Skin skin) {
        if (!on() || !p.isOnline()) {
            return;
        }
        if (p.isDead()) {
            plugin.sched().entityLater(p, () -> wear(p, skin), 20L);
            return;
        }
        Skin now = worn.get(p.getUniqueId());
        if (now == skin || now != null && skin != null && now.value.equals(skin.value)) {
            return;
        }
        if (dresser.dress(p, skin)) {
            if (skin == null) {
                worn.remove(p.getUniqueId());
            } else {
                worn.put(p.getUniqueId(), skin);
            }
        }
    }

    // ---------------------------------------------------------------- commands

    private Collection<String> words(CommandSender s, String[] args) {
        boolean admin = s.hasPermission("startyfy.skin.others");
        if (args.length == 1) {
            List<String> out = new ArrayList<>(admin ? Arrays.asList("set", "clear", "update", "menu") : Arrays.asList("clear", "update", "menu"));
            if (s instanceof Player) {
                names((Player) s).forEach(n -> out.add(n.replace("*", "")));
            }
            return out;
        }
        return admin && args.length == 2 && !args[0].equalsIgnoreCase("menu") ? null : Collections.emptyList();
    }

    private void command(CommandSender s, String[] a) {
        Player me = s instanceof Player ? (Player) s : null;
        String word = a.length == 0 ? "menu" : a[0].toLowerCase(Locale.ROOT);
        boolean others = a.length > 1 && s.hasPermission("startyfy.skin.others");
        if (word.equals("set") && a.length > 2 && others) {
            Player p = online(s, a[1]);
            if (p != null) {
                choose(s, p, a[2]);
            }
            return;
        }
        Player p = others && (word.equals("clear") || word.equals("update")) ? online(s, a[1]) : me;
        if (p == null) {
            if (!others) {
                throw new Commands.Usage();
            }
            return;
        }
        switch (word) {
            case "menu":
                menu(p, 0);
                break;
            case "clear":
                save(p.getUniqueId(), null);
                usual(p.getUniqueId(), p.getName()).whenComplete((skin, e) -> plugin.sched().entity(p, () -> {
                    wear(p, skin);
                    plugin.messages().send(s, "skins.cleared", "player", p.getName());
                }));
                break;
            case "update":
                update(s, p);
                break;
            default:
                choose(s, p, a[0].equalsIgnoreCase("set") && a.length == 2 ? a[1] : a[0]);
        }
    }

    private Player online(CommandSender s, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) {
            plugin.messages().send(s, "command.no-player", "player", Messages.literal(name));
        }
        return p;
    }

    /** false = too early, he was told */
    private boolean pause(CommandSender s) {
        if (!(s instanceof Player) || s.hasPermission("startyfy.skin.nopause")) {
            return true;
        }
        long now = System.currentTimeMillis();
        long left = pauses.getOrDefault(((Player) s).getUniqueId(), 0L) - now;
        if (left > 0) {
            plugin.messages().send(s, "skins.pause", "time", plugin.messages().time(left / 1000 + 1));
            return false;
        }
        pauses.put(((Player) s).getUniqueId(), now + pause);
        return true;
    }

    private void choose(CommandSender s, Player p, String name) {
        if (!Wardrobe.isName(name)) {
            plugin.messages().send(s, "skins.bad-name");
            return;
        }
        if (forbidden.contains(name.toLowerCase(Locale.ROOT)) && !s.hasPermission("startyfy.skin.others")) {
            plugin.messages().send(s, "skins.forbidden");
            return;
        }
        if (!pause(s)) {
            return;
        }
        wardrobe.find(name, false).whenComplete((skin, error) -> {
            if (skin == null) {
                plugin.messages().send(s, error != null ? "skins.busy" : "skins.none", "name", name);
                return;
            }
            plugin.sched().entity(p, () -> {
                save(p.getUniqueId(), new Choice(name, skin));
                wear(p, skin);
                remember(p, name);
                plugin.messages().send(s, s == p ? "skins.on" : "skins.on-other", "name", name, "player", p.getName());
            });
        });
    }

    private void update(CommandSender s, Player p) {
        if (!pause(s)) {
            return;
        }
        Choice c = choice(p.getUniqueId());
        UUID licence = plugin.licences().licence(p.getName());
        String key = c != null ? c.name : licence != null ? licence.toString() : p.getName();
        wardrobe.find(key, true).whenComplete((skin, error) -> {
            if (skin == null) {
                plugin.messages().send(s, error != null ? "skins.busy" : "skins.none", "name", c != null ? c.name : p.getName());
                return;
            }
            plugin.sched().entity(p, () -> {
                Choice now = choice(p.getUniqueId());
                if (c != null && now != null && now.name.equals(c.name)) {
                    save(p.getUniqueId(), new Choice(c.name, skin));
                }
                wear(p, skin);
                plugin.messages().send(s, "skins.updated");
            });
        });
    }

    private void save(UUID id, Choice c) {
        if (c == null) {
            choices.of(id).remove("");
        } else {
            choices.of(id).put("", new String[] {c.name, c.skin.value, c.skin.signature});
        }
        plugin.io(() -> {
            try {
                choices.write(id, "");
            } catch (IOException e) {
                plugin.trouble("data/skins.txt", e);
            }
        });
    }

    // ---------------------------------------------------------------- the menu

    /** Names he has worn, the newest first; "*" in front = kept for good. */
    private List<String> names(Player p) {
        String text = p.getPersistentDataContainer().get(last, PersistentDataType.STRING);
        return text == null || text.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(text.split(" ")));
    }

    private void names(Player p, List<String> names) {
        for (int i = names.size() - 1; i >= 0 && names.size() > LAST; i--) {
            if (!names.get(i).startsWith("*")) {
                names.remove(i);
            }
        }
        p.getPersistentDataContainer().set(last, PersistentDataType.STRING, String.join(" ", names.subList(0, Math.min(LAST, names.size()))));
    }

    private void remember(Player p, String name) {
        List<String> names = names(p);
        if (names.stream().noneMatch(n -> n.equalsIgnoreCase("*" + name))) {
            names.removeIf(n -> n.equalsIgnoreCase(name));
            names.add(0, name);
            names(p, names);
        }
    }

    private void menu(Player p, int page) {
        Icons icons = plugin.icons();
        List<String> names = names(p);
        names.sort((x, y) -> Boolean.compare(y.startsWith("*"), x.startsWith("*")));
        Pages pages = new Pages(plugin, p, "skins", names.size(), page);
        for (int i = 0; i < pages.here(); i++) {
            String entry = names.get(pages.from() + i);
            String name = entry.replace("*", "");
            ItemStack head = Heads.of(wardrobe.now(name));
            pages.menu.put(pages.slot(i), icons.text(head, p, "skins", entry.startsWith("*") ? "saved" : "skin", "name", name), (pl, click) -> {
                if (click.isShiftClick()) {
                    List<String> now = names(pl);
                    now.remove(entry);
                    if (click.isLeftClick()) {
                        now.add(0, entry.startsWith("*") ? name : "*" + name);
                    }
                    names(pl, now);
                    menu(pl, page);
                } else {
                    pl.closeInventory();
                    choose(pl, pl, name);
                }
            });
        }
        int bottom = pages.menu.size() - 9;
        pages.menu.put(bottom + 3, icons.button(p, "skins", "type", Material.NAME_TAG), (pl, c) -> plugin.prompts().ask(pl, "skins.type", text -> {
            if (text != null) {
                choose(pl, pl, text.trim());
            }
        }));
        pages.menu.put(bottom + 4, icons.text(Heads.of(of(p)), p, "skins", "now", "name", choice(p.getUniqueId()) != null ? choice(p.getUniqueId()).name : p.getName()), null);
        pages.menu.put(bottom + 5, icons.button(p, "skins", "clear", Material.MILK_BUCKET), (pl, c) -> {
            pl.closeInventory();
            command(pl, new String[] {"clear"});
        });
        pages.open(next -> menu(p, next));
    }
}
