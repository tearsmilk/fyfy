package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.Gui;
import me.tearsmilk.skillsfy.util.Problems;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Menus, bars and titles. */
public final class GuiModule implements Gui {

    private final SkillsFyPlugin plugin;
    private final MenuListener listener;
    private final Icons icons;
    private final Menus menus;
    private final Bars bars;

    public GuiModule(SkillsFyPlugin plugin) {
        this.plugin = plugin;
        this.listener = new MenuListener(plugin);
        this.icons = new Icons(plugin);
        this.menus = new Menus(plugin, icons, listener);
        this.bars = new Bars(plugin, menus);
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        plugin.getServer().getPluginManager().registerEvents(bars, plugin);
        plugin.engine().listen(bars);
    }

    @Override
    public void reload(Problems problems) {
        plugin.saveMissing("menus.yml");
        YamlConfiguration yaml = plugin.read("menus.yml");
        yaml.setDefaults(plugin.bundled("menus.yml"));
        icons.load(yaml);
        String bar = plugin.getConfig().getString("bars.default");
        if (!bar(bar).equalsIgnoreCase(bar)) {
            problems.add("config.yml", "bars.default: " + bar + " (boss, action, none)");
        }
        BarStyle style = BarStyle.SOLID;
        String name = String.valueOf(plugin.getConfig().getString("bars.style"));
        try {
            style = BarStyle.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml", "bars.style: " + name + " (SOLID, SEGMENTED_6, SEGMENTED_10, SEGMENTED_12, SEGMENTED_20)");
        }
        bars.settings(plugin.getConfig().getDouble("bars.seconds"), style);
    }

    @Override
    public void disable() {
        bars.disable();
        listener.disable();
    }

    /** One of the three, the first when it is none of them. */
    static String bar(String text) {
        String low = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return Arrays.asList(Menus.BARS).contains(low) ? low : Menus.BARS[0];
    }

    /** The menus may be opened by other plugins too, so the permission is asked here once more. */
    private boolean may(Player player, String permission) {
        if (player.hasPermission(permission)) {
            return true;
        }
        plugin.messages().send(player, "gui.no-permission");
        return false;
    }

    @Override
    public void openMain(Player player) {
        if (may(player, "skillsfy.use")) {
            menus.profile(player, 0);
        }
    }

    @Override
    public void openSkill(Player player, String skillId) {
        if (may(player, "skillsfy.use")) {
            menus.tree(player, skillId, 0);
        }
    }

    @Override
    public void openShop(Player player) {
        if (may(player, "skillsfy.shop")) {
            menus.shop(player, 0);
        }
    }

    @Override
    public void openTop(Player player, String skillId) {
        if (may(player, "skillsfy.use")) {
            menus.tops(player, skillId, 0);
        }
    }

    @Override
    public void openClaims(Player player) {
        if (may(player, "skillsfy.use")) {
            menus.claims(player, 0);
        }
    }

    @Override
    public void openSettings(Player player) {
        if (may(player, "skillsfy.use")) {
            menus.settings(player);
        }
    }

    @Override
    public void openEditor(Player admin, UUID player) {
        if (may(admin, "skillsfy.admin")) {
            menus.editor(admin, player, 0);
        }
    }
}
