package me.tearsmilk.skillsfy.shop;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.api.XpGainEvent;
import me.tearsmilk.skillsfy.economy.Economy;
import me.tearsmilk.skillsfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Small pay for XP earned by playing, collected and paid from time to time. Off until the owner switches it on. */
public final class Work implements Listener {

    private static final class Wage {
        double sum;
        long hour;
        double inHour;
        long since;
    }

    private final SkillsFyPlugin plugin;
    private final Map<UUID, Wage> wages = new ConcurrentHashMap<>();

    private volatile boolean on;
    private volatile double usual;
    private volatile Map<String, Double> perXp = new HashMap<>();
    private volatile double limit;
    private volatile long period;
    private volatile String currency;

    public Work(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        on = plugin.getConfig().getBoolean("work.enabled");
        usual = Math.max(0, plugin.getConfig().getDouble("work.per-xp.default"));
        Map<String, Double> own = new HashMap<>();
        plugin.engine().skills().forEach(s -> {
            if (plugin.getConfig().isSet("work.per-xp." + s.id)) {
                own.put(s.id, Math.max(0, plugin.getConfig().getDouble("work.per-xp." + s.id)));
            }
        });
        perXp = own;
        limit = Math.max(0, plugin.getConfig().getDouble("work.max-per-hour"));
        period = Math.max(5, plugin.getConfig().getLong("work.pay-every-seconds")) * 1000;
        currency = plugin.getConfig().getString("work.currency");
    }

    public void enable() {
        plugin.sched().globalTimer(() -> {
            long now = System.currentTimeMillis();
            for (Player p : Bukkit.getOnlinePlayers()) {
                Wage w = wages.get(p.getUniqueId());
                if (w != null && now - w.since >= period) {
                    plugin.sched().entity(p, () -> pay(p));
                }
            }
        }, 20);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onXp(XpGainEvent e) {
        double pay = on ? e.getAmount() * perXp.getOrDefault(e.getSkill(), usual) : 0;
        if (!(pay > 0) || Double.isInfinite(pay)) {
            return;
        }
        Wage w = wages.computeIfAbsent(e.getPlayer().getUniqueId(), id -> new Wage());
        long now = System.currentTimeMillis();
        if (now - w.hour >= 3_600_000) {
            w.hour = now;
            w.inHour = 0;
        }
        if (limit > 0) {
            pay = Math.min(pay, limit - w.inHour);
        }
        if (pay > 0) {
            w.since = w.sum == 0 ? now : w.since;
            w.inHour += pay;
            w.sum += pay;
        }
    }

    private void pay(Player p) {
        Wage w = wages.get(p.getUniqueId());
        Economy e = plugin.economy().resolve(currency);
        if (w == null || e == null) {
            return;
        }
        double sum = e.whole() ? Math.floor(w.sum) : Math.floor(w.sum * 100) / 100;
        w.since = System.currentTimeMillis();
        if (sum > 0 && e.deposit(p, sum)) {
            w.sum -= sum;
            if (p.isOnline()) {
                Compat.actionBar(p, plugin.messages().line(p, "work.paid", "money", Money.text(plugin, e, sum)));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        pay(e.getPlayer()); // the rest and the limit of the hour stay
        Wage w = wages.get(e.getPlayer().getUniqueId());
        if (w != null && System.currentTimeMillis() - w.hour > 3_600_000) {
            wages.remove(e.getPlayer().getUniqueId());
        }
    }

    public void disable() {
        Bukkit.getOnlinePlayers().forEach(this::pay);
    }
}
