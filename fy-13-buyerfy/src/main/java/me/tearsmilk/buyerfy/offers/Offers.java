package me.tearsmilk.buyerfy.offers;

import me.tearsmilk.buyerfy.BuyerFyPlugin;
import me.tearsmilk.buyerfy.api.BuyerSellEvent;
import me.tearsmilk.buyerfy.core.Clock;
import me.tearsmilk.buyerfy.economy.Economy;
import me.tearsmilk.buyerfy.hook.Pebbles;
import me.tearsmilk.buyerfy.util.Messages;
import me.tearsmilk.buyerfy.util.SafeFile;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Special offers: precious goods that change every few hours. Every player has his own ones with his own prices, and can
 * sell only so many of each. The whole module is in this package, with its own files: offers.yml, offers_LANGUAGE.yml and
 * offers.log.
 */
public final class Offers implements Listener {

    private static final String FILE = "offers.yml";
    private final BuyerFyPlugin plugin;
    private final OfferBook book;
    private final OfferMenu menu;
    /** The number of his last sale in the data of the player. The game saves it together with the inventory. */
    private final NamespacedKey mark;
    private final Map<UUID, Long> lastSale = new ConcurrentHashMap<>();
    /** Whoever left a moment ago, and when. */
    private final Map<UUID, Long> gone = new ConcurrentHashMap<>();
    private volatile OfferRules rules;
    private volatile YamlConfiguration settings;
    private volatile Messages texts;
    private volatile boolean closed;

    private Offers(BuyerFyPlugin plugin, OfferBook book) {
        this.plugin = plugin;
        this.book = book;
        this.menu = new OfferMenu(plugin, this);
        this.mark = new NamespacedKey(plugin, "last-offer");
    }

    /** In onEnable, after the settings and the economy are there. */
    public static Offers start(BuyerFyPlugin plugin) {
        OfferBook book;
        try {
            book = new OfferBook(new File(plugin.getDataFolder(), "offers.log"), t -> plugin.getLogger().warning(t));
        } catch (IOException e) {
            throw new IllegalStateException("offers.log cannot be read or written: " + e.getMessage(), e);
        }
        Offers o = new Offers(plugin, book);
        o.reload();
        o.tick();
        o.settle();
        Bukkit.getPluginManager().registerEvents(o, plugin);
        plugin.sched().globalTimer(o::tick, 20L);
        plugin.sched().globalTimer(o::settle, 100L); // an economy may come later than this plugin
        for (Player p : Bukkit.getOnlinePlayers()) { // the plugin was loaded while the server runs
            plugin.sched().entity(p, () -> o.check(p));
        }
        return o;
    }

    /** The server stops: with the inventories of everybody who has sold something. */
    public void close() {
        closed = true;
        boolean saved = true;
        for (UUID id : book.unknown()) {
            Player p = Bukkit.getPlayer(id);
            try {
                if (p != null) {
                    p.saveData();
                }
            } catch (RuntimeException | LinkageError e) {
                saved = false; // the next start compares
            }
        }
        book.close(saved);
    }

    // ---------------------------------------------------------------- files

    public void reload() {
        String language = "offers_" + plugin.getConfig().getString("language", "ru_ru").toLowerCase(Locale.ROOT) + ".yml";
        for (String name : new String[] {FILE, "offers_ru_ru.yml", "offers_en_en.yml"}) {
            if (!new File(plugin.getDataFolder(), name).exists()) {
                plugin.saveResource(name, false);
            }
        }
        String file = new File(plugin.getDataFolder(), language).exists() ? language : "offers_ru_ru.yml";
        YamlConfiguration words = read(file);
        words = words == null ? bundled(file) : words;
        words.setDefaults(bundled(plugin.getResource(file) != null ? file : "offers_en_en.yml"));
        texts = new Messages(words);
        YamlConfiguration now = read(FILE);
        if (now != null || settings == null) { // with a mistake in it everything stays as it was
            now = now == null ? bundled(FILE) : now;
            List<String> problems = new ArrayList<>();
            OfferRules next = OfferRules.read(now, k -> {
                Material m = Material.getMaterial(k);
                return m != null && m.isItem();
            }, problems);
            problems.forEach(p -> plugin.getLogger().warning(FILE + ", " + p));
            settings = now;
            rules = next;
        }
    }

    /** Null when the file has a mistake; it is reported and never written over. */
    private YamlConfiguration read(String name) {
        try {
            return SafeFile.parse(Files.readAllBytes(new File(plugin.getDataFolder(), name).toPath()));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(name + " has an error and was not loaded: " + e.getMessage());
            return null;
        }
    }

    private YamlConfiguration bundled(String name) {
        try (InputStream in = plugin.getResource(name)) {
            return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new YamlConfiguration();
        }
    }

    // ---------------------------------------------------------------- the round

    /** Every second. */
    private void tick() {
        if (closed || !rules.enabled) {
            return;
        }
        try {
            if (book.tick(rules.period, Clock.now(), false)) {
                plugin.getLogger().info("Special offers: round " + book.round().id + " has begun, everybody has new goods");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("offers.log cannot be written: " + e.getMessage());
        }
        plugin.io(() -> {
            try {
                book.sync();
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "offers.log is not on the disk yet", e);
            }
        });
    }

    /** Milliseconds until the next round. */
    public long rest(long now) {
        return Math.max(0, book.round().end - now);
    }

    public List<OfferRules.Good> goods(UUID player) {
        return rules.goods(book.roll(player), book.round().id);
    }

    int left(UUID player, OfferRules.Good g) {
        return book.left(player, g.key, g.tier.limit);
    }

    Economy economy() {
        return plugin.economy().resolve(settings.getString("currency", ""));
    }

    double multiplier(Player p) {
        return plugin.market().multiplier(p.getUniqueId(), plugin.seller().rank(p), Clock.now());
    }

    OfferBook book() {
        return book;
    }

    YamlConfiguration settings() {
        return settings;
    }

    Messages texts() {
        return texts;
    }

    // ---------------------------------------------------------------- selling

    /** Everything about them is as the game made it: no name, no enchantment, no data of a plugin. */
    private static boolean plain(ItemStack item, String key) {
        return item != null && item.getType().name().equals(key) && !item.hasItemMeta() && !Pebbles.is(item);
    }

    static int count(Player p, String key) {
        int n = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            n += plain(item, key) ? item.getAmount() : 0;
        }
        return n;
    }

    private void refuse(Player p, String path, String... values) {
        texts.send(p, path, values);
        plugin.sound(p, "refused");
    }

    /**
     * On the thread of the player, in one go.
     *
     * @param round the one he has seen: its goods and prices
     * @param wish  how many; fewer when he has fewer or the limit is near
     */
    void sell(Player p, String key, long round, int wish) {
        String no = p.hasPermission("buyerfy.sell") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
            return;
        }
        if (p.getGameMode() == GameMode.CREATIVE && !plugin.getConfig().getBoolean("sell.in-creative", false)) {
            plugin.messages().send(p, "sell.creative");
            return;
        }
        UUID id = p.getUniqueId();
        long nano = System.nanoTime();
        Long last = lastSale.get(id);
        if (closed || !rules.enabled || p.isDead() || last != null && nano - last < plugin.getConfig().getLong("sell.cooldown-millis", 100) * 1_000_000L) {
            return;
        }
        lastSale.put(id, nano);
        OfferRules.Good g = goods(id).stream().filter(x -> x.key.equals(key)).findFirst().orElse(null);
        if (g == null || round != book.round().id) {
            refuse(p, "changed");
            return;
        }
        int left = left(id, g);
        if (left == 0) {
            refuse(p, "limit", "item", name(key), "time", clock(rest(Clock.now())));
            return;
        }
        int amount = Math.min(Math.min(wish, left), count(p, key));
        if (amount < 1) {
            refuse(p, "none", "item", name(key));
            return;
        }
        if (!settle(id) || !plugin.settler().settle(id)) {
            plugin.messages().send(p, "sell.unfinished");
            return;
        }
        Economy economy = economy();
        double sum = OfferRules.sum(g.price, amount, multiplier(p));
        if (economy == null) {
            plugin.messages().send(p, "sell.no-economy");
            return;
        }
        BuyerSellEvent event = new BuyerSellEvent(p, Collections.singletonMap(key, amount), Collections.<String, Integer>emptyMap(), sum, economy.id());
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            plugin.messages().send(p, "sell.cancelled");
            return;
        }
        double before = Money.balance(economy, p);
        if (Double.isNaN(before)) {
            plugin.messages().send(p, "sell.no-economy");
            return;
        }
        Map<Integer, ItemStack> old = take(p, key, amount);
        if (old == null) { // a listener has moved them
            plugin.messages().send(p, "sell.moved");
            return;
        }
        OfferBook.Sale sale;
        try {
            sale = book.sold(id, p.getName(), economy.id(), sum, before, round, key, amount, Clock.now());
        } catch (IOException e) {
            plugin.getLogger().severe("A sale of " + p.getName() + " could not be written into offers.log, he keeps his items: " + e.getMessage());
            back(p, old);
            plugin.messages().send(p, "sell.failed");
            return;
        }
        long known = mark(p);
        mark(p, sale.time);
        switch (Money.pay(economy, p, sum, before)) {
            case PAID:
                book.paid(sale);
                texts.send(p, "sold", "item", name(key), "amount", String.valueOf(amount), "price", plugin.money(economy, sum), "left", String.valueOf(left - amount), "limit", String.valueOf(g.tier.limit));
                plugin.sound(p, "sold");
                plugin.dailyDeal().sold(p, key, key, sum, settings.getString("currency", ""));
                break;
            case REFUSED:
                book.refused(sale);
                mark(p, known);
                back(p, old);
                plugin.messages().send(p, "sell.failed");
                break;
            default:
                plugin.getLogger().warning("The economy " + economy.id() + " did not say whether it paid " + sum + " to " + p.getName() + ". The balance is compared again soon.");
                plugin.messages().send(p, "sell.unfinished");
        }
    }

    /** @return the slots as they were, null when there were not enough; then nothing was taken */
    private static Map<Integer, ItemStack> take(Player p, String key, int amount) {
        if (count(p, key) < amount) {
            return null;
        }
        Map<Integer, ItemStack> old = new HashMap<>();
        int rest = amount;
        for (int slot = 35; slot >= 0 && rest > 0; slot--) { // the hotbar comes last
            ItemStack item = p.getInventory().getItem(slot);
            if (plain(item, key)) {
                old.put(slot, item.clone());
                int n = Math.min(rest, item.getAmount());
                rest -= n;
                ItemStack less = item.clone();
                less.setAmount(item.getAmount() - n);
                p.getInventory().setItem(slot, n == item.getAmount() ? null : less);
            }
        }
        return old;
    }

    /** Nothing of the player has happened in between, so the slots are as the sale left them. */
    private static void back(Player p, Map<Integer, ItemStack> old) {
        old.forEach((slot, item) -> p.getInventory().setItem(slot, item));
    }

    // ---------------------------------------------------------------- after a crash

    private long mark(Player p) {
        Long time = p.getPersistentDataContainer().get(mark, PersistentDataType.LONG);
        return time == null ? 0 : time;
    }

    private void mark(Player p, long time) {
        p.getPersistentDataContainer().set(mark, PersistentDataType.LONG, time);
    }

    private void settle() {
        if (!closed) {
            book.open().forEach(this::settle);
        }
    }

    /** @return whether nothing of him is open any more */
    private boolean settle(UUID player) {
        book.open().stream().filter(s -> s.player.equals(player)).forEach(this::settle);
        return !book.open(player);
    }

    /** The balance from just before the payment tells whether the money has arrived. */
    private synchronized void settle(OfferBook.Sale s) {
        Economy economy = book.open().contains(s) ? plugin.economy().resolve(s.economy) : null;
        OfflinePlayer who = Bukkit.getOfflinePlayer(s.player);
        double now = economy == null ? Double.NaN : Money.balance(economy, who);
        if (Double.isNaN(now)) {
            return;
        }
        OfferBook.Sale sale = s;
        boolean had = Money.arrived(s.before, s.sum, now);
        if (!had) {
            try {
                sale = book.again(s, now);
            } catch (IOException e) {
                return;
            }
            if (Money.pay(economy, who, s.sum, now) != Money.Answer.PAID) {
                return; // the next try compares again
            }
        }
        book.paid(sale);
        plugin.getLogger().info("A special offer of " + s.name + " was not finished (" + s.amount + " " + s.key + ", " + s.sum + "): " + (had ? "the money had arrived." : "the money had not arrived and is paid now."));
    }

    /** Before he can touch anything. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        check(e.getPlayer());
    }

    /**
     * After a crash his inventory is as old as his last save: what he has sold since is in it again, and the money is there
     * too. So those items go once more. What is not there he got after that save, it went with the crash.
     */
    private void check(Player p) {
        UUID id = p.getUniqueId();
        if (!book.asked(id)) {
            return;
        }
        int taken = 0;
        long newest = 0;
        for (OfferBook.Sale s : book.doubtful(id, mark(p))) {
            int n = Math.min(s.amount, count(p, s.key));
            take(p, s.key, n);
            taken += n;
            newest = Math.max(newest, s.time);
        }
        if (newest > 0) {
            mark(p, newest);
            plugin.getLogger().info("The inventory of " + p.getName() + " was saved before the crash and did not know his last special offers. Items taken once more: " + taken);
        }
        p.saveData(); // once after a crash: from now on his data know
        book.known(id);
    }

    /** The game saves him right after this; a little later that is surely true. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastSale.remove(id);
        long now = System.nanoTime();
        gone.put(id, now);
        plugin.sched().globalLater(() -> {
            if (gone.remove(id, now) && Bukkit.getPlayer(id) == null) { // otherwise he was here again: his next leave counts
                book.known(id);
            }
        }, 200L);
    }

    /** He has a new UUID: limits, open sales, and his goods of this round go with him. */
    public boolean move(UUID from, UUID to) {
        try {
            return book.move(from, to);
        } catch (IOException e) {
            plugin.getLogger().warning("offers.log: the special offers of " + from + " could not move to " + to + ": " + e.getMessage());
            return false;
        }
    }

    // ---------------------------------------------------------------- the way in

    public void open(Player p) {
        String no = p.hasPermission("buyerfy.use") ? plugin.places().why(p) : "general.no-permission";
        if (no != null) {
            plugin.messages().send(p, no);
        } else if (!rules.enabled) {
            texts.send(p, "off");
        } else {
            menu.open(p);
        }
    }

    /** /buyer offers [refresh]. */
    public void command(CommandSender s, String[] args) {
        if (args.length < 2) {
            if (s instanceof Player) {
                open((Player) s);
            } else {
                texts.send(s, "info", "round", String.valueOf(book.round().id), "time", clock(rest(Clock.now())));
            }
            return;
        }
        if (!s.hasPermission("buyerfy.admin")) {
            plugin.messages().send(s, "general.no-permission");
        } else if (!args[1].equalsIgnoreCase("refresh")) {
            texts.send(s, "usage");
        } else {
            try {
                book.tick(rules.period, Clock.now(), true);
                plugin.getLogger().info(s.getName() + " has begun round " + book.round().id + " of the special offers");
                texts.send(s, "refreshed", "round", String.valueOf(book.round().id));
            } catch (IOException e) {
                plugin.getLogger().warning("offers.log cannot be written: " + e.getMessage());
                plugin.messages().send(s, "sell.failed");
            }
        }
    }

    public List<String> complete(CommandSender s, String[] args) {
        return args.length == 2 && s.hasPermission("buyerfy.admin") && "refresh".startsWith(args[1].toLowerCase(Locale.ROOT)) ? Collections.singletonList("refresh") : Collections.<String>emptyList();
    }

    /** offers_time, offers_seconds, offers_round, offers_left_KEY, offers_price_KEY. @return null when there is no such */
    public String placeholder(OfflinePlayer p, String params) {
        String what = params.toLowerCase(Locale.ROOT);
        long wait = rest(Clock.now());
        switch (what) {
            case "time":
                return clock(wait);
            case "seconds":
                return String.valueOf(wait / 1000);
            case "round":
                return String.valueOf(book.round().id);
            default:
        }
        int at = what.indexOf('_');
        String key = at < 0 ? "" : what.substring(at + 1).toUpperCase(Locale.ROOT);
        boolean left = what.startsWith("left_");
        if (!left && !what.startsWith("price_")) {
            return null;
        }
        OfferRules.Good g = p == null ? null : goods(p.getUniqueId()).stream().filter(x -> x.key.equals(key)).findFirst().orElse(null);
        return g == null ? left ? "0" : "-" : left ? String.valueOf(left(p.getUniqueId(), g)) : BuyerFyPlugin.number(OfferRules.sum(g.price, 1, 1));
    }

    // ---------------------------------------------------------------- texts

    /** 08:10:46 */
    static String clock(long millis) {
        long s = (millis + 999) / 1000;
        return String.format("%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    /** The name of an item for people, raw. */
    String name(String key) {
        String text = texts.raw("items." + key, null);
        text = text == null ? plugin.messages().raw("items." + key, null) : text;
        if (text != null) {
            return text;
        }
        String id = key.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }
}
