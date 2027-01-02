package me.tearsmilk.relogfy;

import me.tearsmilk.relogfy.api.LeaveKind;
import me.tearsmilk.relogfy.api.LeaveMode;
import me.tearsmilk.relogfy.api.TagCause;
import me.tearsmilk.relogfy.hook.Hooks;
import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;

/** An immutable copy of config.yml, so any region thread may read it. */
public final class Settings {

    public static final class Leave {
        public final LeaveMode mode;
        public final boolean money;
        public final boolean commands;

        Leave(LeaveMode mode, boolean money, boolean commands) {
            this.mode = mode;
            this.money = money;
            this.commands = commands;
        }
    }

    /** One item cooldown: a material or a custom item. */
    public static final class Cooldown {
        public final String id;
        public final Material material;
        public final String custom;
        public final int seconds;

        Cooldown(String id, Material material, String custom, int seconds) {
            this.id = id;
            this.material = material;
            this.custom = custom;
            this.seconds = seconds;
        }
    }

    private final FileConfiguration c;
    private final Logger log;

    public final int seconds;
    public final boolean longestTime;
    public final Set<TagCause> causes = EnumSet.noneOf(TagCause.class);
    public final String mobs;
    public final Set<String> ignoredWorlds;
    public final boolean ignoreNoPvp;
    public final Set<String> ignoredRegions;
    public final boolean ignoreCreative;
    public final boolean endOnKill;
    public final int newbieMinutes;

    public final boolean sidebar;
    public final int sidebarTicks;
    public final boolean actionBar;
    public final int barLength;
    public final boolean bossBar;
    public final BarStyle bossStyle;
    /** Percent of the time left to the colour used from that value up. */
    public final TreeMap<Integer, BarColor> bossColors = new TreeMap<>();
    public final boolean title;
    public final int fadeIn;
    public final int stay;
    public final int fadeOut;
    public final boolean glow;
    public final String soundTag;
    public final String soundUntag;
    public final String soundDenied;

    public final Map<LeaveKind, Leave> leave = new EnumMap<>(LeaveKind.class);
    public final List<String> kickAsQuit;
    public final List<String> kickAsError;
    public final boolean punishMobCombat;
    public final boolean forgiveIfOpponentLeft;
    public final int graceSeconds;
    public final boolean graceBody;
    public final boolean graceKill;
    public final int npcSeconds;
    public final String npcEntity;
    public final boolean npcOnlyPlayers;
    public final boolean npcKill;
    public final boolean ignoreKeepInventory;
    public final boolean broadcast;
    public final String fine;
    public final String fineCurrency;
    public final double fineToOpponent;
    public final List<String> fineCommands;

    public final String commandMode;
    public final List<String> commandList;
    public final boolean teleports;
    public final Set<String> teleportCauses;
    public final double teleportShort;
    public final boolean denyWorldChange;
    public final boolean elytra;
    public final boolean riptide;
    public final boolean flight;
    public final boolean god;
    public final boolean gamemode;
    public final boolean invisibility;
    public final List<Cooldown> cooldowns = new ArrayList<>();
    public final boolean customCooldowns;
    public final boolean containers;
    public final Set<String> containerTypes;
    public final boolean pluginMenus;
    public final boolean regions;
    public final boolean privateRegions;
    public final Set<String> safeRegions;
    public final boolean wall;
    public final Material wallMaterial;
    public final int wallRadius;
    public final double pushBack;
    public final boolean denyPlace;
    public final boolean denyBreak;

    public final boolean reward;
    public final double rewardMoney;
    public final String rewardCurrency;
    public final long rewardPauseMillis;

    public final List<String> onTag;
    public final List<String> onUntag;
    public final List<String> onLeave;
    public final List<String> onKill;

    public Settings(FileConfiguration config, Logger log) {
        this.c = config;
        this.log = log;

        seconds = Math.max(1, c.getInt("tag.seconds"));
        longestTime = oneOf("tag.time-permissions", "min", "max").equals("max");
        for (TagCause cause : TagCause.values()) {
            if (c.getBoolean("tag.causes." + cause.name().toLowerCase(Locale.ROOT), true)) {
                causes.add(cause);
            }
        }
        mobs = oneOf("tag.mobs", "none", "attacked", "any");
        ignoredWorlds = lower(c.getStringList("tag.ignored-worlds"));
        ignoreNoPvp = c.getBoolean("tag.ignore-no-pvp-regions");
        ignoredRegions = lower(c.getStringList("tag.ignored-regions"));
        ignoreCreative = c.getBoolean("tag.ignore-creative");
        endOnKill = c.getBoolean("tag.end-on-kill");
        newbieMinutes = c.getInt("newbie.minutes");

        sidebar = c.getBoolean("display.sidebar.enabled");
        sidebarTicks = Math.max(4, c.getInt("display.sidebar.update-ticks"));
        actionBar = c.getBoolean("display.actionbar.enabled");
        barLength = Math.max(1, Math.min(60, c.getInt("display.actionbar.bar-length")));
        bossBar = c.getBoolean("display.bossbar.enabled");
        bossStyle = pick(BarStyle.class, "display.bossbar.style", BarStyle.SOLID);
        ConfigurationSection colors = section("display.bossbar.colors");
        for (String key : colors.getKeys(false)) {
            try {
                bossColors.put(Integer.parseInt(key), BarColor.valueOf(String.valueOf(colors.get(key)).toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                log.warning("config.yml: display.bossbar.colors." + key + " is not a percent and a bar colour");
            }
        }
        title = c.getBoolean("display.title.enabled");
        fadeIn = c.getInt("display.title.fade-in");
        stay = c.getInt("display.title.stay");
        fadeOut = c.getInt("display.title.fade-out");
        glow = c.getBoolean("display.glow.enabled");
        soundTag = c.getString("display.sounds.tag");
        soundUntag = c.getString("display.sounds.untag");
        soundDenied = c.getString("display.sounds.denied");

        for (LeaveKind kind : LeaveKind.values()) {
            String path = "leave." + kind.name().toLowerCase(Locale.ROOT) + ".";
            leave.put(kind, new Leave(pick(LeaveMode.class, path + "mode", LeaveMode.NONE),
                    c.getBoolean(path + "money"), c.getBoolean(path + "commands")));
        }
        kickAsQuit = trimmed(c.getStringList("leave.kick.as-quit"));
        kickAsError = trimmed(c.getStringList("leave.kick.as-error"));
        punishMobCombat = c.getBoolean("leave.punish-mob-combat");
        forgiveIfOpponentLeft = c.getBoolean("leave.forgive-if-opponent-left");
        graceSeconds = Math.max(1, c.getInt("leave.grace.seconds"));
        graceBody = c.getBoolean("leave.grace.body");
        graceKill = oneOf("leave.grace.after", "kill", "none").equals("kill");
        npcSeconds = Math.max(1, c.getInt("leave.npc.seconds"));
        npcEntity = text("leave.npc.entity").toUpperCase(Locale.ROOT);
        npcOnlyPlayers = oneOf("leave.npc.damage-from", "all", "players").equals("players");
        npcKill = oneOf("leave.npc.after", "survive", "kill").equals("kill");
        ignoreKeepInventory = c.getBoolean("leave.ignore-keep-inventory");
        broadcast = c.getBoolean("leave.broadcast");
        fine = text("leave.punishment.money");
        fineCurrency = c.getString("leave.punishment.currency");
        fineToOpponent = Math.max(0D, Math.min(100D, c.getDouble("leave.punishment.to-opponent"))) / 100D;
        fineCommands = c.getStringList("leave.punishment.commands");

        commandMode = oneOf("combat.commands.mode", "deny", "allow", "none");
        commandList = new ArrayList<>(lower(c.getStringList("combat.commands.list")));
        teleports = c.getBoolean("combat.teleports.enabled");
        teleportCauses = upper(c.getStringList("combat.teleports.denied-causes"));
        known("combat.teleports.denied-causes", teleportCauses, PlayerTeleportEvent.TeleportCause.values(), "CHORUS_FRUIT", "CONSUMABLE_EFFECT");
        teleportShort = c.getDouble("combat.teleports.short-distance");
        denyWorldChange = c.getBoolean("combat.teleports.deny-world-change");
        elytra = c.getBoolean("combat.movement.elytra");
        riptide = c.getBoolean("combat.movement.riptide");
        flight = c.getBoolean("combat.movement.flight");
        god = c.getBoolean("combat.movement.god");
        gamemode = c.getBoolean("combat.movement.gamemode");
        invisibility = c.getBoolean("combat.movement.invisibility");
        customCooldowns = loadCooldowns();
        containers = c.getBoolean("combat.containers.enabled");
        containerTypes = upper(c.getStringList("combat.containers.denied"));
        known("combat.containers.denied", containerTypes, InventoryType.values());
        pluginMenus = c.getBoolean("combat.containers.plugin-menus");
        regions = c.getBoolean("combat.regions.enabled");
        privateRegions = c.getBoolean("combat.regions.private-regions");
        safeRegions = lower(c.getStringList("combat.regions.also"));
        wall = c.getBoolean("combat.regions.wall.enabled");
        Material material = Material.matchMaterial(text("combat.regions.wall.material"));
        if (material == null || !material.isBlock()) {
            log.warning("config.yml: combat.regions.wall.material is not a block, RED_STAINED_GLASS is used");
            material = Material.RED_STAINED_GLASS;
        }
        wallMaterial = material;
        wallRadius = Math.max(2, Math.min(10, c.getInt("combat.regions.wall.radius")));
        pushBack = Math.max(0D, Math.min(2D, c.getDouble("combat.regions.push-back")));
        denyPlace = c.getBoolean("combat.build.deny-place");
        denyBreak = c.getBoolean("combat.build.deny-break");

        reward = c.getBoolean("reward.enabled");
        rewardMoney = c.getDouble("reward.money");
        rewardCurrency = c.getString("reward.currency");
        rewardPauseMillis = c.getLong("reward.same-victim-minutes") * 60_000L;

        onTag = c.getStringList("hooks.tag");
        onUntag = c.getStringList("hooks.untag");
        onLeave = c.getStringList("hooks.leave");
        onKill = c.getStringList("hooks.kill");
    }

    private boolean loadCooldowns() {
        boolean custom = false;
        ConfigurationSection all = section("combat.cooldowns");
        for (String id : all.getKeys(false)) {
            String item = all.getString(id + ".item", "");
            int time = all.getInt(id + ".seconds");
            if (time == 0) {
                continue;
            }
            if (Hooks.isCustomRef(item)) {
                custom = true;
                cooldowns.add(new Cooldown(id, null, item, time));
                continue;
            }
            Material material = Material.matchMaterial(item);
            if (material == null) {
                log.warning("config.yml: combat.cooldowns." + id + " has an unknown item '" + item + "'");
            } else {
                cooldowns.add(new Cooldown(id, material, null, time));
            }
        }
        return custom;
    }

    /** The user's section as it is, or the bundled one when it was deleted. */
    private ConfigurationSection section(String path) {
        ConfigurationSection own = c.isSet(path) ? c.getConfigurationSection(path) : null;
        return own != null ? own : c.getDefaults().getConfigurationSection(path);
    }

    private <E extends Enum<E>> E pick(Class<E> type, String path, E def) {
        String value = text(path).toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            log.warning("config.yml: " + path + " has an unknown value '" + value + "', using " + def);
            return def;
        }
    }

    /** A line deleted by the user comes from the bundled config; getString(path, def) would skip it. */
    private String text(String path) {
        String value = c.getString(path);
        return value == null ? "" : value.trim();
    }

    private String oneOf(String path, String... allowed) {
        String value = text(path).toLowerCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(value)) {
                return a;
            }
        }
        log.warning("config.yml: " + path + " has an unknown value '" + value + "', using " + allowed[0]);
        return allowed[0];
    }

    /** @param renamed names that exist only on some versions of the game */
    private void known(String path, Set<String> names, Enum<?>[] values, String... renamed) {
        Set<String> all = new HashSet<>(Arrays.asList(renamed));
        for (Enum<?> value : values) {
            all.add(value.name());
        }
        for (String name : names) {
            if (!all.contains(name)) {
                log.warning("config.yml: " + path + " has an unknown value '" + name + "'");
            }
        }
    }

    private static List<String> trimmed(List<String> in) {
        List<String> out = new ArrayList<>();
        for (String s : in) {
            if (!s.trim().isEmpty()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    private static Set<String> lower(Collection<String> in) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String s : in) {
            out.add(s.trim().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static Set<String> upper(Collection<String> in) {
        Set<String> out = new HashSet<>();
        for (String s : in) {
            out.add(s.trim().toUpperCase(Locale.ROOT));
        }
        return out;
    }
}
