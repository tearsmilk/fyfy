package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.LevelListener;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.util.Compat;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Shows gained XP and new levels. Everything of a player happens on his thread. */
final class Bars implements LevelListener, Listener {

    private static final class Shown {
        Gains gains;
        BossBar bar;
        boolean timer;
    }

    private final SkillsFyPlugin plugin;
    private final Menus menus;
    private final Map<UUID, Shown> shown = new ConcurrentHashMap<>();
    private volatile long keep = 4000;
    private volatile BarStyle style = BarStyle.SOLID;

    Bars(SkillsFyPlugin plugin, Menus menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    void settings(double seconds, BarStyle style) {
        this.keep = (long) (Math.max(1, Math.min(60, seconds)) * 1000);
        this.style = style;
    }

    @Override
    public void onXp(Player player, Skill skill, double amount, double xp) {
        if (amount <= 0 || menus.barOf(plugin.data().get(player).view()).equals("none")) {
            return;
        }
        Shown s = shown.computeIfAbsent(player.getUniqueId(), k -> new Shown());
        if (s.gains == null) {
            s.gains = new Gains(keep);
        }
        if (s.gains.add(skill.id, amount, System.currentTimeMillis())) {
            plugin.sched().entityLater(player, () -> draw(player, s), 2);
        }
    }

    private void draw(Player player, Shown s) {
        s.gains.drawn();
        Skill skill = plugin.engine().skill(s.gains.skill());
        Data data = plugin.data().get(player).view();
        String where = menus.barOf(data);
        if (skill == null || where.equals("none") || shown.get(player.getUniqueId()) != s) {
            hide(s);
            return;
        }
        double xp = data.xp(skill.id);
        int level = skill.level(xp);
        boolean max = level >= skill.maxLevel;
        String text = Messages.format(player, plugin.messages().plain("bars." + where + (max ? "-max" : "")), "skill", Menus.name(skill),
                "level", String.valueOf(level), "gained", plugin.messages().number(s.gains.sum()), "xp", Look.number(skill.inLevel(xp)),
                "need", Look.number(skill.needed(level)), "percent", String.valueOf(Look.percent(skill.inLevel(xp), skill.needed(level))));
        if (where.equals("action")) {
            hide(s);
            Compat.actionBar(player, text);
            return;
        }
        if (s.bar == null) {
            s.bar = Bukkit.createBossBar(text, color(skill.color), style);
            s.bar.addPlayer(player);
        } else {
            s.bar.setTitle(text);
            s.bar.setColor(color(skill.color));
        }
        s.bar.setProgress(skill.progress(xp));
        if (!s.timer) {
            s.timer = true;
            later(player, s);
        }
    }

    private void later(Player player, Shown s) {
        plugin.sched().entityLater(player, () -> {
            if (s.gains.over(System.currentTimeMillis())) {
                s.timer = false;
                hide(s);
            } else {
                later(player, s);
            }
        }, 10);
    }

    private static void hide(Shown s) {
        if (s.bar != null) {
            s.bar.removeAll();
            s.bar = null;
        }
    }

    /** The nearest of the few colours a boss bar has. */
    static BarColor color(String hex) {
        int c = Integer.parseInt(hex.substring(1), 16);
        int[] rgb = {0xEC00B8, 0x00B7EC, 0xEC3500, 0x1DEC00, 0xE9EC00, 0x7B00EC, 0xECECEC};
        BarColor[] colors = {BarColor.PINK, BarColor.BLUE, BarColor.RED, BarColor.GREEN, BarColor.YELLOW, BarColor.PURPLE, BarColor.WHITE};
        float[] want = java.awt.Color.RGBtoHSB(c >> 16 & 255, c >> 8 & 255, c & 255, null);
        if (want[1] < 0.15f) {
            return BarColor.WHITE;
        }
        BarColor best = BarColor.WHITE;
        float near = 2;
        for (int i = 0; i < 6; i++) { // by hue: a pale green is still green
            float hue = java.awt.Color.RGBtoHSB(rgb[i] >> 16, rgb[i] >> 8 & 255, rgb[i] & 255, null)[0];
            float d = Math.abs(hue - want[0]);
            d = Math.min(d, 1 - d);
            if (d < near) {
                near = d;
                best = colors[i];
            }
        }
        return best;
    }

    @Override
    public void onLevel(Player player, Skill skill, int from, int to) {
        Data data = plugin.data().get(player).view();
        String[] values = {"skill", Menus.name(skill), "level", String.valueOf(to), "points", String.valueOf(Math.max(0, data.points))};
        if (data.setting("level-title", true) && plugin.getConfig().getBoolean("bars.level-title")) {
            player.sendTitle(Messages.format(player, plugin.messages().plain("bars.level.title"), values),
                    Messages.format(player, plugin.messages().plain("bars.level.subtitle"), values), 5, 40, 10);
        }
        if (plugin.getConfig().getBoolean("bars.level-chat")) {
            plugin.messages().send(player, "bars.level-chat", values);
        }
        String sound = plugin.getConfig().getString("bars.level-sound");
        if (data.setting("sounds", true) && sound != null && !sound.isEmpty()) {
            player.playSound(player.getLocation(), sound, 0.7f, 1.1f);
        }
    }

    @Override
    public void onLimit(Player player, Skill skill) {
        plugin.messages().send(player, "bars.limit", "skill", Menus.name(skill));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Shown s = shown.remove(event.getPlayer().getUniqueId());
        if (s != null) {
            hide(s);
        }
    }

    void disable() {
        List<Shown> all = new ArrayList<>(shown.values());
        shown.clear();
        all.forEach(Bars::hide);
    }
}
