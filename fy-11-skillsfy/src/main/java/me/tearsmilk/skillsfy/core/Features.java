package me.tearsmilk.skillsfy.core;

import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/** What windows and commands ask from the perks, the shop and the rewards. Implemented by perk.FeatureModule (end-features). */
public interface Features extends Module {

    // ---------------------------------------------------------------- perks

    /** Everything about a perk a window shows. Never changes. */
    interface Perk {
        String id();

        String skill();

        /** Raw text with colours. */
        String name();

        /** Description with the numbers of this level filled in, raw texts. @param level 0 is shown as 1 */
        List<String> lore(int level);

        /** The same, with "4 → 8" where the next level changes a number. */
        List<String> lore(int level, int next);

        /** How an active perk is started, in the language of the texts ("sneak + right click"), "" for a passive one. */
        String gesture();

        /** A line for util.Items. */
        String icon();

        int maxLevel();

        /** Points for this level (1 = the first). */
        int cost(int level);

        /** Level of the skill needed for this level of the perk. */
        int skillLevel(int level);

        /** Perk ids and their levels that must be there first. */
        java.util.Map<String, Integer> requires();

        boolean active();

        /** Seconds, 0 for a passive one. */
        double cooldown(int level);

        /** Energy it takes, 0 for a passive one. */
        double energy(int level);
    }

    enum Why {
        /** Level of the skill: have, need. */
        LEVEL,
        /** Another perk (id): have, need. */
        PERK,
        /** Free points: have, need. */
        POINTS,
        PERMISSION,
        /** Nothing more to take. */
        MAX,
        /** The data of the player cannot be read or there is no such perk. */
        ERROR
    }

    final class Reason {
        public final Why why;
        /** Id of the perk for PERK, else null. */
        public final String id;
        public final int have;
        public final int need;

        public Reason(Why why, String id, int have, int need) {
            this.why = why;
            this.id = id;
            this.have = have;
            this.need = need;
        }
    }

    /** In the order of perks.yml. @param skill null = all */
    Collection<? extends Perk> perks(String skill);

    /** null when there is none. */
    Perk perk(String id);

    /** Everything that is in the way of the next level of the perk; empty = he can take it. {@link #take} uses exactly this. Any thread. */
    List<Reason> why(Player player, Data data, Perk perk);

    /** Takes the next level. @return what was in the way, empty = taken */
    List<Reason> take(Player player, String perkId);

    /** Energy for active perks now and at most. */
    double energy(Player player);

    double maxEnergy(Player player);

    /** Seconds until an active perk is ready, 0 = ready. */
    double cooldown(Player player, String perkId);

    // ---------------------------------------------------------------- shop

    /** One thing in the shop. */
    interface Offer {
        String id();

        /** "booster", "reset", "points", "item" ... for grouping. */
        String kind();

        /** Raw text. */
        String name();

        List<String> lore();

        String icon();

        /** With the sign of the currency. */
        String price();

        /** null = he can buy it, else a ready line why not. */
        String missing();
    }

    List<? extends Offer> offers(Player player);

    /** Asks everything again, takes the money, gives the thing, tells the player. @param then on his thread: whether it was bought */
    void buy(Player player, String offerId, Consumer<Boolean> then);

    /** All perks of a skill (null = all skills) back into points, for the price in the config. Tells the player. @param free no money (admin) */
    void reset(Player player, String skillId, boolean free, Consumer<Boolean> then);

    /** "500 $" or "" when it costs nothing. @param skillId null = all skills */
    String resetPrice(Player player, String skillId);

    // ---------------------------------------------------------------- boosters

    /** Own ones that work now, for one skill or for all. */
    List<Booster> boosters(Player player);

    List<Booster> globalBoosters();

    /** Gives a booster to a player, or to everybody when profile is null. Any thread. */
    void boost(Profile profile, String skill, double multiplier, long seconds, String by);

    // ---------------------------------------------------------------- claims

    /** What a claim looks like, or null when its item cannot be read on this server (it stays where it is). */
    ItemStack claimItem(me.tearsmilk.skillsfy.data.Claim claim);

    /** Takes one claim, or all that fit when id is null. Tells the player. @return how many he got */
    int claim(Player player, String id);

    /** What the next levels of a skill bring, ready lines: money, items, points. Empty = nothing any more. */
    List<String> nextRewards(me.tearsmilk.skillsfy.engine.Skill skill, int level, int max);

    // ---------------------------------------------------------------- admin: the same way for commands and the editor, with messages

    void adminXp(CommandSender by, Profile target, String skill, double amount, boolean set);

    void adminLevel(CommandSender by, Profile target, String skill, int level);

    void adminPoints(CommandSender by, Profile target, int amount, boolean set);

    void adminPerk(CommandSender by, Profile target, String perkId, int level);

    void adminReset(CommandSender by, Profile target, String skillId);
}
