package me.tearsmilk.relogfy.display;

import me.tearsmilk.relogfy.RelogFyPlugin;
import me.tearsmilk.relogfy.Settings;
import me.tearsmilk.relogfy.combat.Tag;
import me.tearsmilk.relogfy.leave.Bodies;
import me.tearsmilk.relogfy.util.Compat;
import me.tearsmilk.relogfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Everything a player in combat sees. Called on the thread that owns the player. */
public final class Display {

    /** Health and ping copied on the owner's thread, so that players of other regions can show them. */
    private static final class Vitals {
        final double health;
        final double max;
        final int ping;

        Vitals(Player p) {
            this.health = p.getHealth();
            this.max = Compat.maxHealth(p);
            this.ping = Compat.ping(p);
        }
    }

    private final RelogFyPlugin plugin;
    private final Sidebar sidebar;
    private final Map<UUID, BossBar> bars = new ConcurrentHashMap<>();
    private final Map<UUID, Vitals> vitals = new ConcurrentHashMap<>();

    public Display(RelogFyPlugin plugin) {
        this.plugin = plugin;
        this.sidebar = new Sidebar(plugin);
    }

    public Sidebar sidebar() {
        return sidebar;
    }

    /** Without the scoreboard API the player must still see something. */
    private boolean showActionBar(Settings s) {
        return s.actionBar || s.sidebar && !sidebar.supported() && !s.bossBar;
    }

    public void start(Player player, Tag tag) {
        Settings s = plugin.settings();
        String[] v = values(player, tag);
        Messages m = plugin.messages();
        if (s.title) {
            player.sendTitle(m.get(player, "display.title", v), m.get(player, "display.subtitle", v), s.fadeIn, s.stay, s.fadeOut);
        }
        if (s.bossBar) {
            BossBar bar = Bukkit.createBossBar(m.get(player, "display.bossbar", v), color(s, 1D), s.bossStyle);
            bar.setProgress(1D);
            bar.addPlayer(player);
            BossBar old = bars.put(tag.id, bar);
            if (old != null) {
                old.removeAll();
            }
        }
        tick(player, tag, 0L);
    }

    /** @param tick server ticks since the plugin was enabled, a multiple of 4 */
    public void tick(Player player, Tag tag, long tick) {
        Settings s = plugin.settings();
        vitals.put(tag.id, new Vitals(player));
        Player enemy = tag.opponent() == null ? null : Bukkit.getPlayer(tag.opponent());
        if (enemy != null) {
            boolean glow = s.glow && tick % 20 == 0;
            plugin.sched().run(enemy, () -> {
                vitals.put(enemy.getUniqueId(), new Vitals(enemy));
                if (glow) {
                    // a short effect instead of the glowing flag: it cannot stay on a player after a crash
                    enemy.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 50, 0, true, false, false));
                }
            });
        }
        String[] v = values(player, tag);
        Messages m = plugin.messages();
        if (showActionBar(s)) {
            Compat.actionBar(player, m.get(player, "display.actionbar", v));
        }
        BossBar bar = bars.get(tag.id);
        if (bar != null) {
            bar.setTitle(m.get(player, "display.bossbar", v));
            bar.setProgress(tag.progress());
            bar.setColor(color(s, tag.progress()));
        }
        if (s.sidebar && tick % s.sidebarTicks < 4) {
            sidebar.show(player, v);
        }
    }

    public void stop(Player player) {
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar != null) {
            bar.removeAll();
        }
        sidebar.hide(player);
        if (showActionBar(plugin.settings())) {
            Compat.actionBar(player, "");
        }
    }

    public void forget(UUID player) {
        vitals.remove(player);
    }

    /** The boss bar of a player in combat, or null. */
    public BossBar bar(UUID player) {
        return bars.get(player);
    }

    private static BarColor color(Settings s, double progress) {
        Map.Entry<Integer, BarColor> e = s.bossColors.floorEntry((int) Math.floor(progress * 100D));
        return e == null ? BarColor.RED : e.getValue();
    }

    public String[] values(Player player, Tag tag) {
        Vitals enemy = tag.opponent() == null ? null : vitals.get(tag.opponent());
        Bodies.Body body = tag.opponent() == null ? null : plugin.bodies().of(tag.opponent());
        String unknown = plugin.messages().plain("display.unknown");
        return new String[] {
                "opponent", plugin.combat().opponentName(tag),
                "time", String.valueOf(tag.secondsLeft()),
                "health", number(player.getHealth()),
                "max-health", number(Compat.maxHealth(player)),
                "ping", String.valueOf(Compat.ping(player)),
                "opponent-health", body != null ? number(body.health()) : enemy == null ? unknown : number(enemy.health),
                "opponent-max-health", body != null ? number(body.maxHealth) : enemy == null ? unknown : number(enemy.max),
                "opponent-ping", enemy == null ? unknown : String.valueOf(enemy.ping),
                "opponents", String.valueOf(tag.opponents()),
                "cause", plugin.combat().causeName(tag.cause()),
                "bar", bar(tag.progress())};
    }

    /** One digit after the point, only when it matters. Never shows 0 for somebody who is alive. */
    static String number(double value) {
        double r = value <= 0D ? 0D : Math.max(0.1D, Math.round(value * 10D) / 10D);
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    public String bar(double progress) {
        Messages m = plugin.messages();
        int length = plugin.settings().barLength;
        int full = (int) Math.ceil(progress * length);
        StringBuilder out = new StringBuilder(m.plain("display.bar.color-full"));
        for (int i = 0; i < length; i++) {
            if (i == full) {
                out.append(m.plain("display.bar.color-empty"));
            }
            out.append(m.plain(i < full ? "display.bar.symbol-full" : "display.bar.symbol-empty"));
        }
        return out.toString();
    }
}
