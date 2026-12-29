package me.tearsmilk.auctionfy;

import me.tearsmilk.auctionfy.core.Desk;
import me.tearsmilk.auctionfy.core.Lot;
import me.tearsmilk.auctionfy.core.Store;
import me.tearsmilk.auctionfy.util.Login;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Says what {@link Desk} has to say. */
public final class Announcer implements Desk.Voice {

    /** The sound of each answer; all others are refusals. */
    private static final Map<String, String> SOUNDS = Map.of("put", "put", "bought", "bought", "bid", "bid", "withdrawn", "withdrawn", "taken", "taken", "came", "taken", "waits-in-box", "",
            "in-box", "");
    private final AuctionFyPlugin plugin;

    Announcer(AuctionFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void say(UUID who, String path, Lot lot, int amount, String... values) {
        Player p = Bukkit.getPlayer(who);
        if (p == null || !Login.passed(p)) {
            return;
        }
        String[] all = java.util.Arrays.copyOf(values, values.length + 4);
        for (int i = 0; i + 1 < values.length; i += 2) {
            all[i + 1] = values[i].equals("sum") ? plugin.money(Long.parseLong(values[i + 1])) : values[i + 1];
        }
        all[values.length] = "price";
        all[values.length + 1] = lot == null ? "" : plugin.money(lot.price());
        all[values.length + 2] = "time";
        all[values.length + 3] = lot == null ? "" : plugin.left(lot.ends() - System.currentTimeMillis());
        plugin.tell(p, "say." + path, lot == null ? null : plugin.goods().one(lot), amount, all);
        boolean pieces = path.equals("bought") && lot != null && !lot.bids() && amount < lot.amount();
        plugin.sound(p, pieces ? "bought-pieces" : SOUNDS.getOrDefault(path, "refused"));
    }

    @Override
    public void news(UUID who, List<Store.News> news, boolean joined) {
        Player p = Bukkit.getPlayer(who);
        if (p == null) {
            return;
        }
        List<Store.News> sold = news.stream().filter(n -> n.kind() == Store.Note.SOLD).toList();
        if (joined && !news.isEmpty()) {
            plugin.messages().sendList(p, sold.isEmpty() ? "news.away-other" : "news.away");
        }
        int most = Math.max(1, plugin.getConfig().getInt("news.most-lines", 15));
        sold.stream().limit(most).forEach(n -> line(p, "news.sold", n));
        if (sold.size() > most) {
            plugin.tell(p, "news.more", null, sold.size() - most);
        }
        news.stream().filter(n -> n.kind() != Store.Note.SOLD).limit(most).forEach(n -> line(p, "news." + n.kind().name().toLowerCase(java.util.Locale.ROOT), n));
        plugin.sound(p, sold.isEmpty() ? has(news, Store.Note.WON) ? "won" : has(news, Store.Note.OUTBID) ? "outbid" : "expired" : "sold");
    }

    private static boolean has(List<Store.News> news, Store.Note kind) {
        return news.stream().anyMatch(n -> n.kind() == kind);
    }

    /** One line about something that has happened, for {@link #news} and /ah hist. */
    public void line(Player p, String path, Store.News n) {
        ItemStack item = n.item().length == 0 ? plugin.stones().icon(1) : plugin.goods().item(n.item());
        plugin.tell(p, path, item, n.amount(), "date", date(n.time()), "player", n.other(), "sum", plugin.money(n.coins()));
    }

    /** 29.12 04:15 */
    public String date(long time) {
        String zone = plugin.getConfig().getString("time-zone", "");
        ZoneId id;
        try {
            id = zone.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zone);
        } catch (java.time.DateTimeException e) {
            id = ZoneId.systemDefault();
        }
        return DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(id).format(Instant.ofEpochMilli(time));
    }

    /** A title belongs to the last one who has paid for it, also when everything else is wiped. */
    @Override
    public void owner(UUID who, String name, byte[] item) {
        if (plugin.goods().readable(item)) {
            plugin.stones().transfer(plugin.goods().item(item), who, name);
        }
    }

    @Override
    public void changed() {
        plugin.menuListener().redrawSoon();
    }
}
