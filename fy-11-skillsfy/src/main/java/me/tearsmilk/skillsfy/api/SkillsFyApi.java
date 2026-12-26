package me.tearsmilk.skillsfy.api;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.engine.Skill;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** For other plugins. Players who are online or were a moment ago; for everybody else the answers are 0. */
public final class SkillsFyApi {

    private SkillsFyApi() {}

    /** Ids of all skills in the order of skills.yml. */
    public static List<String> skills() {
        List<String> ids = new ArrayList<>();
        SkillsFyPlugin.get().engine().skills().forEach(s -> ids.add(s.id));
        return ids;
    }

    private static Data data(UUID player) {
        Profile p = SkillsFyPlugin.get().data().loaded(player);
        return p == null ? null : p.view();
    }

    public static int level(UUID player, String skill) {
        Skill s = SkillsFyPlugin.get().engine().skill(skill);
        Data d = data(player);
        return s == null || d == null ? 0 : s.level(d.xp(s.id));
    }

    /** All the XP ever earned in the skill. */
    public static double xp(UUID player, String skill) {
        Data d = data(player);
        return d == null ? 0 : d.xp(skill);
    }

    /** Sum of the levels of all skills. */
    public static int power(UUID player) {
        Data d = data(player);
        return d == null ? 0 : SkillsFyPlugin.get().engine().power(d);
    }

    public static int perkLevel(UUID player, String perk) {
        Data d = data(player);
        return d == null ? 0 : d.perk(perk);
    }

    public static int points(UUID player) {
        Data d = data(player);
        return d == null ? 0 : d.points;
    }

    /** Gives XP with all multipliers and limits, as if earned by playing. On the thread of the player. @return what he really got */
    public static double addXp(Player player, String skill, double amount, String reason) {
        return SkillsFyPlugin.get().engine().addXp(player, skill, amount, reason);
    }

    /** Taken perks and their levels. */
    public static Map<String, Integer> perks(UUID player) {
        Data d = data(player);
        return d == null ? Collections.emptyMap() : d.perks;
    }

    /** Energy for active perks. On the thread of the player. */
    public static double energy(Player player) {
        return SkillsFyPlugin.get().features().energy(player);
    }

    /** Whether a player has laid this block. On the thread that owns the block. */
    public static boolean isPlaced(World world, int x, int y, int z) {
        return SkillsFyPlugin.get().engine().placed(world.getBlockAt(x, y, z));
    }

    /** How many rewards wait for him. */
    public static int claims(UUID player) {
        Data d = data(player);
        return d == null ? 0 : d.claims.size();
    }

    /** How much XP is multiplied now by worlds, permissions, boosters and perks. On the thread of the player. */
    public static double multiplier(Player player, String skill) {
        return SkillsFyPlugin.get().engine().multiplier(player, skill);
    }

    /** Own boosters that work now, as "skill x2.0 seconds". */
    public static List<String> boosters(Player player) {
        List<String> all = new ArrayList<>();
        for (Booster b : SkillsFyPlugin.get().features().boosters(player)) {
            all.add(b.skill + " x" + b.multiplier + " " + Math.max(0, (b.until - System.currentTimeMillis()) / 1000));
        }
        return all;
    }

    /** Writes the player to the disk now and waits for it. @return false when that failed or he is not in memory */
    public static boolean saveNow(UUID player) {
        Profile p = SkillsFyPlugin.get().data().loaded(player);
        return p != null && SkillsFyPlugin.get().data().saveNow(p);
    }
}
