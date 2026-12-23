package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.util.Compat;
import me.tearsmilk.eventyfy.util.Messages;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** What everybody sees and hears: chat, titles, the bar with the phase, the arrow, who is in the zone. */
public final class Guide implements Listener {

    /** Clockwise from straight ahead. */
    private static final String ARROWS = "\u2b06\u2b08\u27a1\u2b0a\u2b07\u2b0b\u2b05\u2b09";

    private final EventyFyPlugin plugin;
    /** The server keeps the players of a bar in a plain set, so on Folia every use of it is under our lock. */
    private BossBar bar;
    private Volcano barOf;
    /** When a player was last seen in the zone. */
    private final Map<UUID, Long> seen = new ConcurrentHashMap<>();

    Guide(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    static int arrow(double dx, double dz, float yaw) {
        double target = Math.toDegrees(Math.atan2(-dx, dz)); // Minecraft yaw of the direction
        double relative = ((target - yaw) % 360 + 360) % 360;
        return (int) Math.round(relative / 45) % 8;
    }

    /** Chat, title and sound of a new phase: "announce.PHASE", "title.PHASE", "sounds.PHASE". */
    void announce(Volcano v, Phase to) {
        broadcast(v, "announce." + to.key());
        sound(v, "sounds." + to.key());
        if (plugin.getConfig().getBoolean("announce.title")) {
            List<String> lines = plugin.messages().rawList(v.kind.event, "title." + to.key());
            if (!lines.isEmpty()) {
                String[] values = plugin.volcanoes().values(v);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendTitle(Messages.format(p, lines.get(0), values), lines.size() < 2 ? "" : Messages.format(p, lines.get(1), values), 10, 60, 20);
                }
            }
        }
    }

    /** One chat line for everybody; those who may teleport get a button at its end while there is something to go to. */
    void broadcast(Volcano v, String path, String... extra) {
        String text = plugin.messages().raw(v.kind.event, path, "");
        if (text.isEmpty()) {
            return;
        }
        String[] values = join(plugin.volcanoes().values(v), extra);
        String prefix = plugin.messages().prefix(v.kind.event);
        boolean open = plugin.teleports().open(v);
        for (Player p : Bukkit.getOnlinePlayers()) {
            String line = Messages.format(p, prefix) + Messages.format(p, text, values);
            if (!open || !p.hasPermission("eventyfy.tp")) {
                p.sendMessage(line);
                continue;
            }
            TextComponent all = new TextComponent();
            for (BaseComponent c : TextComponent.fromLegacyText(line + " ")) {
                all.addExtra(c);
            }
            TextComponent button = new TextComponent(TextComponent.fromLegacyText(Messages.format(p, plugin.messages().raw(v.kind.event, "teleport.button", ""))));
            button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/eventyfy:event tp"));
            button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(Messages.format(p, plugin.messages().raw(v.kind.event, "teleport.hover", ""))))));
            all.addExtra(button);
            p.spigot().sendMessage(all);
        }
    }

    static String[] join(String[] a, String... b) {
        String[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** "sounds.tree.growth" of config.yml, else "sounds.growth". */
    void sound(Volcano v, String path) {
        String own = plugin.getConfig().getString(path.replace(".", "." + v.kind.event.key() + "."));
        String key = own != null ? own : plugin.getConfig().getString(path);
        if (key != null && !key.isEmpty()) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(p, () -> p.playSound(p.getLocation(), key, 0.8f, 1f));
            }
        }
    }

    void results(Volcano v, List<Score.Row> top) {
        int lines = plugin.getConfig().getInt("announce.result-lines");
        if (top.isEmpty() || lines <= 0) {
            broadcast(v, "announce.over-nobody");
            return;
        }
        broadcast(v, "announce.over");
        for (int i = 0; i < Math.min(lines, top.size()); i++) {
            Score.Row r = top.get(i);
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(Messages.format(p, plugin.messages().raw(v.kind.event, r.heart ? "result.line-heart" : "result.line", ""),
                        "place", String.valueOf(i + 1), "player", r.name, "count", String.valueOf(r.loot)));
            }
        }
    }

    /** Every second on the global thread while the place is known. */
    synchronized void tick(Volcano v) {
        long now = System.currentTimeMillis();
        seen.values().removeIf(at -> now - at > 2500);
        v.players = seen.size();
        if (v.phase() == Phase.OVER) {
            return;
        }
        if (plugin.getConfig().getBoolean("announce.bossbar")) {
            if (bar == null || barOf != v) {
                removeBar();
                bar = Bukkit.createBossBar("", BarColor.valueOf(v.kind.bar), BarStyle.SOLID);
                barOf = v;
            }
            bar.setTitle(Messages.shared(plugin.messages().raw(v.kind.event, "bossbar." + v.phase().key(), ""), plugin.volcanoes().values(v)));
            double p = v.progress();
            bar.setProgress(v.phase() == Phase.GROWTH ? p : 1 - p);
        } else {
            removeBar();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> player(v, p));
        }
    }

    private void player(Volcano v, Player p) {
        if (v.phase() == Phase.OVER || !p.isOnline()) {
            return;
        }
        Place place = v.place();
        Location at = p.getLocation();
        boolean here = place.world.equals(at.getWorld());
        double far = here ? place.flatDistance(at) : Double.MAX_VALUE;
        if (far <= place.reach + 0.5 && !p.isDead() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
            seen.put(p.getUniqueId(), System.currentTimeMillis());
        }
        int range = plugin.getConfig().getInt("announce.bossbar-distance");
        synchronized (this) {
            if (barOf == v && bar != null) { // not a bar that has been taken away in the meantime
                boolean show = range <= 0 || far <= range;
                if (show != bar.getPlayers().contains(p)) {
                    if (show) {
                        bar.addPlayer(p);
                    } else {
                        bar.removePlayer(p);
                    }
                }
            }
        }
        if (here && far > place.reach && plugin.getConfig().getBoolean("announce.arrow")) {
            double dx = place.x + 0.5 - at.getX();
            double dz = place.z + 0.5 - at.getZ();
            Compat.actionBar(p, Messages.format(p, plugin.messages().raw(v.kind.event, "arrow", ""), join(plugin.volcanoes().values(v),
                    "arrow", String.valueOf(ARROWS.charAt(arrow(dx, dz, at.getYaw()))), "distance", String.valueOf(Math.round(far)))));
        }
    }

    private void removeBar() {
        if (bar != null) {
            bar.removeAll();
            bar = null;
            barOf = null;
        }
    }

    synchronized void end() {
        removeBar();
        seen.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        seen.remove(event.getPlayer().getUniqueId());
        synchronized (this) {
            if (bar != null) {
                bar.removePlayer(event.getPlayer());
            }
        }
    }
}
