package me.tearsmilk.meteorfy.meteor;

import me.tearsmilk.meteorfy.MeteorFyPlugin;
import me.tearsmilk.meteorfy.util.Compat;
import me.tearsmilk.meteorfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Shows the way: boss bar, an arrow with the distance in the action bar, the compass. */
public final class Guide implements Listener {

    /** Clockwise from straight ahead. */
    private static final String ARROWS = "\u2b06\u2b08\u27a1\u2b0a\u2b07\u2b0b\u2b05\u2b09";

    private final MeteorFyPlugin plugin;
    private final NamespacedKey hidden;
    private final Map<UUID, Location> compasses = new ConcurrentHashMap<>();
    /** The server keeps the players of a bar in a plain set, so on Folia every use of it is under our lock. */
    private BossBar bar;
    private Meteor barOf;

    public Guide(MeteorFyPlugin plugin) {
        this.plugin = plugin;
        this.hidden = new NamespacedKey(plugin, "guide_hidden");
    }

    /** Player's thread. @return whether the guide is shown now */
    public boolean toggle(Player p) {
        boolean hide = !p.getPersistentDataContainer().has(hidden, PersistentDataType.BYTE);
        if (hide) {
            p.getPersistentDataContainer().set(hidden, PersistentDataType.BYTE, (byte) 1);
        } else {
            p.getPersistentDataContainer().remove(hidden);
        }
        return !hide;
    }

    static int arrow(double dx, double dz, float yaw) {
        double target = Math.toDegrees(Math.atan2(-dx, dz)); // Minecraft yaw of the direction
        double relative = ((target - yaw) % 360 + 360) % 360;
        return (int) Math.round(relative / 45) % 8;
    }

    /** Every second on the global thread while a meteorite is announced or lies on the ground. */
    public synchronized void tick(Meteor m) {
        Meteor.State state = m.state();
        if (state == Meteor.State.SEARCHING || state == Meteor.State.OVER) {
            return;
        }
        boolean landed = state == Meteor.State.LANDED;
        if (plugin.getConfig().getBoolean("announce.bossbar", true)) {
            if (bar == null || barOf != m) {
                removeBar();
                bar = Bukkit.createBossBar("", color(m.type.rarity), BarStyle.SOLID);
                barOf = m;
            }
            bar.setTitle(Messages.shared(plugin.messages().raw(landed ? "bossbar.landed" : "bossbar.coming", ""), plugin.meteors().values(m)));
            double whole = landed ? m.type.duration : Math.max(1, plugin.getConfig().getInt("countdown.seconds", 120));
            bar.setProgress(Math.max(0, Math.min(1, m.secondsLeft / whole)));
        } else {
            removeBar();
        }
        String mode = plugin.getConfig().getString("guide.mode", "actionbar").toLowerCase(Locale.ROOT);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sched().entity(p, () -> player(m, p, mode));
        }
    }

    private void player(Meteor m, Player p, String mode) {
        if (m.state() == Meteor.State.OVER || !p.isOnline()) {
            return;
        }
        boolean hide = p.getPersistentDataContainer().has(hidden, PersistentDataType.BYTE);
        synchronized (this) {
            if (barOf == m) { // not a bar that has been taken away in the meantime
                if (hide) {
                    bar.removePlayer(p);
                } else if (!bar.getPlayers().contains(p)) {
                    bar.addPlayer(p);
                }
            }
        }
        Location target = m.where();
        if (hide || target == null || !p.getWorld().equals(target.getWorld())) {
            compassBack(p);
            return;
        }
        Location at = p.getLocation();
        double dx = target.getX() - at.getX();
        double dz = target.getZ() - at.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if ((mode.equals("actionbar") || mode.equals("both")) && distance > plugin.getConfig().getDouble("guide.hide-closer-than", 8)) {
            Compat.actionBar(p, Messages.format(p, plugin.messages().raw("guide", ""), join(plugin.meteors().values(m),
                    "arrow", String.valueOf(ARROWS.charAt(arrow(dx, dz, at.getYaw()))), "distance", String.valueOf(Math.round(distance)))));
        }
        if (mode.equals("compass") || mode.equals("both")) {
            compasses.putIfAbsent(p.getUniqueId(), p.getCompassTarget());
            p.setCompassTarget(target);
        } else {
            compassBack(p);
        }
    }

    private static String[] join(String[] a, String... b) {
        String[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private void compassBack(Player p) {
        Location old = compasses.remove(p.getUniqueId());
        if (old != null) {
            p.setCompassTarget(old);
        }
    }

    private static BarColor color(Rarity r) {
        switch (r) {
            case RARE:
                return BarColor.BLUE;
            case EPIC:
                return BarColor.PURPLE;
            case MYTHIC:
                return BarColor.RED;
            case LEGENDARY:
                return BarColor.YELLOW;
            default:
                return BarColor.WHITE;
        }
    }

    private void removeBar() {
        if (bar != null) {
            bar.removeAll();
            bar = null;
            barOf = null;
        }
    }

    public synchronized void end() {
        removeBar();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!compasses.containsKey(p.getUniqueId())) {
                continue;
            }
            if (plugin.isEnabled()) {
                plugin.sched().entity(p, () -> compassBack(p));
            } else if (!plugin.sched().isFolia()) { // disabled on the main thread, where nothing can be scheduled any more
                compassBack(p);
            } // Folia disables plugins only when it stops, and the target is not saved with the player
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        compassBack(event.getPlayer());
        synchronized (this) {
            if (bar != null) {
                bar.removePlayer(event.getPlayer());
            }
        }
    }
}
