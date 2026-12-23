package me.tearsmilk.skillsfy.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.data.Tops;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.logic.Scale;
import me.tearsmilk.skillsfy.perk.FeatureModule;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** Loaded only when PlaceholderAPI is installed. Never waits for the disk: a player who is not in memory gives "-". */
public final class PapiExpansion extends PlaceholderExpansion {

    private final SkillsFyPlugin plugin;
    private final FeatureModule features;

    public PapiExpansion(SkillsFyPlugin plugin, FeatureModule features) {
        this.plugin = plugin;
        this.features = features;
    }

    @Override
    public String getIdentifier() {
        return "skillsfy";
    }

    @Override
    public String getAuthor() {
        return "tearsmilk";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    /**
     * power, rank, points, claims, energy, energy_max, multiplier_SKILL, level_SKILL, max_SKILL, xp_SKILL, need_SKILL, total_SKILL, percent_SKILL,
     * rank_SKILL, name_SKILL, perk_PERK, booster_SKILL (time left), top_name_N, top_value_N, top_name_SKILL_N, top_value_SKILL_N.
     */
    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String key = params.toLowerCase(Locale.ROOT);
        if (key.startsWith("top_")) {
            return top(key.substring(4));
        }
        int split = key.indexOf('_');
        String what = split < 0 ? key : key.substring(0, split);
        String of = split < 0 ? "" : key.substring(split + 1);
        Skill skill = plugin.engine().skill(of);
        if (skill != null && what.equals("name")) {
            return Messages.format(null, skill.name);
        }
        if (skill != null && what.equals("max")) {
            return String.valueOf(skill.maxLevel);
        }
        if (player == null) {
            return "";
        }
        if (key.equals("rank") || skill != null && what.equals("rank")) {
            int place = plugin.data().tops().place(player.getUniqueId(), skill == null ? null : skill.id);
            return place == 0 ? "-" : String.valueOf(place);
        }
        Profile p = plugin.data().loaded(player.getUniqueId());
        if (p == null || p.isBroken()) {
            return "-";
        }
        Data d = p.view();
        Player online = player.getPlayer();
        switch (key) {
            case "power": return String.valueOf(plugin.engine().power(d));
            case "points": return String.valueOf(Math.max(0, d.points));
            case "claims": return String.valueOf(d.claims.size());
            case "energy": return online == null ? "-" : String.valueOf((long) features.energy(online));
            case "energy_max": return online == null ? "-" : String.valueOf((long) features.maxEnergy(online));
            default:
        }
        if (what.equals("perk") && features.perk(of) != null) {
            return String.valueOf(d.perk(of));
        }
        if (skill == null) {
            return null;
        }
        double xp = d.xp(skill.id);
        switch (what) {
            case "level": return String.valueOf(skill.level(xp));
            case "xp": return plugin.messages().number(skill.inLevel(xp));
            case "need": return plugin.messages().number(skill.needed(skill.level(xp)));
            case "total": return plugin.messages().number(xp);
            case "percent": return String.valueOf((int) (skill.progress(xp) * 100));
            case "multiplier": return online == null || !plugin.sched().owns(online) ? "-" : Scale.text(plugin.engine().multiplier(online, skill.id));
            case "booster": return left(d, skill);
            default: return null;
        }
    }

    /** The longest one, own or of the server. */
    private String left(Data d, Skill skill) {
        long until = 0;
        for (Booster b : d.boosters) {
            until = b.fits(skill.id) ? Math.max(until, b.until) : until;
        }
        for (Booster b : plugin.data().server().view().boosters) {
            until = b.fits(skill.id) ? Math.max(until, b.until) : until;
        }
        long left = until - System.currentTimeMillis();
        return left <= 0 ? "" : plugin.messages().time(left / 1000);
    }

    /** "name_1", "value_1", "name_mining_1", "value_mining_1" */
    private String top(String key) {
        int first = key.indexOf('_');
        int last = key.lastIndexOf('_');
        if (first < 0 || !key.substring(last + 1).matches("[1-9]\\d{0,4}")) {
            return null;
        }
        String skill = first == last ? null : key.substring(first + 1, last);
        if (skill != null && plugin.engine().skill(skill) == null) {
            return null;
        }
        List<Tops.Row> row = plugin.data().tops().top(skill, Integer.parseInt(key.substring(last + 1)) - 1, 1);
        String what = key.substring(0, first);
        return what.equals("name") ? row.isEmpty() ? "-" : row.get(0).name : what.equals("value") ? row.isEmpty() ? "-" : String.valueOf(row.get(0).level) : null;
    }
}
