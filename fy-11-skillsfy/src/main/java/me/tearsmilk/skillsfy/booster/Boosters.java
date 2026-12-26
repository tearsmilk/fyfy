package me.tearsmilk.skillsfy.booster;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * More XP for a time. Of the own boosters the strongest one works, the same with those of the server and with permissions;
 * these three are multiplied. The same booster once more makes the time longer.
 */
public final class Boosters {

    private static final String USED = "used ";
    private static final String RIGHT = "skillsfy.multiplier.";

    private static final class Right {
        long time;
        double value = 1;
    }

    private final SkillsFyPlugin plugin;
    private final Map<UUID, Right> rights = new ConcurrentHashMap<>();
    private volatile double max = 10;

    public Boosters(SkillsFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        plugin.engine().multiply(this::of);
        plugin.sched().globalTimer(() -> {
            clean(plugin.data().server(), null);
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(p, () -> clean(plugin.data().get(p), p));
            }
            rights.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        }, 20);
    }

    public void reload() {
        max = Math.max(1, plugin.getConfig().getDouble("boosters.max-multiplier"));
        rights.clear();
    }

    private double of(Player p, String skill) {
        return Math.min(max, right(p) * best(plugin.data().get(p).view(), skill) * best(plugin.data().server().view(), skill));
    }

    private static double best(Data d, String skill) {
        double best = 1;
        for (Booster b : d.boosters) {
            if (b.multiplier > best && b.fits(skill) && b.active()) {
                best = b.multiplier;
            }
        }
        return best;
    }

    /** The biggest skillsfy.multiplier.N he has, for example skillsfy.multiplier.1.5 */
    public double right(Player p) {
        long now = System.currentTimeMillis();
        Right r = rights.computeIfAbsent(p.getUniqueId(), id -> new Right());
        if (now - r.time > 5000) {
            double best = 1;
            for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
                String name = i.getPermission().toLowerCase(Locale.ROOT);
                if (i.getValue() && name.startsWith(RIGHT)) {
                    try {
                        best = Math.max(best, Double.parseDouble(name.substring(RIGHT.length())));
                    } catch (NumberFormatException ignored) {
                        // not ours
                    }
                }
            }
            r.value = Double.isInfinite(best) ? 1 : best;
            r.time = now;
        }
        return r.value;
    }

    /** The ones that work now. Several of the same kind are one with the latest end. */
    public static List<Booster> active(Data d) {
        Map<String, Booster> out = new LinkedHashMap<>();
        for (Booster b : d.boosters) {
            if (b.active()) {
                out.merge(b.skill + " " + b.multiplier, b, (x, y) -> x.until > y.until ? x : y);
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Part of an edit. @param id the same id never works twice. @return false when it is already there */
    public static boolean add(Data d, String id, String skill, double multiplier, long seconds, String by) {
        long from = System.currentTimeMillis();
        for (Booster b : d.boosters) {
            if (b.id.equals(id)) {
                return false;
            }
            if (b.skill.equals(skill) && b.multiplier == multiplier) {
                from = Math.max(from, b.until);
            }
        }
        d.boosters.add(new Booster(id, skill, multiplier, from + seconds * 1000, by));
        return true;
    }

    /** @param profile null = for everybody. Any thread. */
    public void give(Profile profile, String id, String skill, double multiplier, long seconds, String by) {
        Profile to = profile == null ? plugin.data().server() : profile;
        if (!to.edit(d -> {
            if (profile == null) { // the item or payment behind it may ask again after a crash, even when the booster is long over
                long now = System.currentTimeMillis();
                d.settings.entrySet().removeIf(e -> e.getKey().startsWith(USED) && now - Long.parseLong(e.getValue()) > 90L * 86_400_000);
                if (d.settings.putIfAbsent(USED + id, String.valueOf(now)) != null) {
                    return false;
                }
            }
            return add(d, id, skill, multiplier, seconds, by);
        })) {
            return;
        }
        plugin.data().saved(to, null, () -> { });
        if (profile == null) {
            tellAll("booster.global-on", skill, multiplier, "time", plugin.messages().time(seconds), "by", by);
        } else {
            started(Bukkit.getPlayer(to.id), skill, multiplier, seconds);
        }
    }

    public void started(Player p, String skill, double multiplier, long seconds) {
        if (p != null) {
            plugin.messages().send(p, "booster.started", "skill", skill(skill), "multiplier", me.tearsmilk.skillsfy.logic.Scale.text(multiplier), "time", plugin.messages().time(seconds));
        }
    }

    private void tellAll(String key, String skill, double multiplier, String... more) {
        if (!plugin.getConfig().getBoolean("boosters.announce")) {
            return;
        }
        List<String> v = new ArrayList<>(java.util.Arrays.asList("skill", skill(skill), "multiplier", me.tearsmilk.skillsfy.logic.Scale.text(multiplier)));
        v.addAll(java.util.Arrays.asList(more));
        List<CommandSender> all = new ArrayList<>(Bukkit.getOnlinePlayers());
        all.add(Bukkit.getConsoleSender());
        all.forEach(p -> plugin.messages().send(p, key, v.toArray(new String[0])));
    }

    /** The name for texts, "*" is "all skills". */
    public String skill(String id) {
        Skill s = plugin.engine().skill(id);
        return id.equals("*") ? plugin.messages().plain("booster.all-skills") : s == null ? id : Messages.format(null, s.name);
    }

    private void clean(Profile profile, Player p) {
        Data d = profile.view();
        List<Booster> over = new ArrayList<>();
        for (Booster b : d.boosters) {
            if (!b.active()) {
                over.add(b);
            }
        }
        if (over.isEmpty() || !profile.edit(x -> x.boosters.removeAll(over))) {
            return;
        }
        List<Booster> left = active(profile.view());
        for (Booster b : over) {
            if (left.stream().anyMatch(o -> o.skill.equals(b.skill) && o.multiplier == b.multiplier)) {
                continue; // it goes on
            }
            if (p == null) {
                tellAll("booster.global-off", b.skill, b.multiplier);
            } else {
                plugin.messages().send(p, "booster.ended", "skill", skill(b.skill), "multiplier", me.tearsmilk.skillsfy.logic.Scale.text(b.multiplier));
            }
        }
    }

    /** Ends boosters. @param skill null = all. @return how many */
    public int stop(Profile profile, String skill) {
        Profile of = profile == null ? plugin.data().server() : profile;
        int[] n = {0};
        of.edit(d -> {
            n[0] = active(d).size();
            d.boosters.removeIf(b -> skill == null || b.skill.equals(skill));
            n[0] -= active(d).size();
            return n[0] > 0;
        });
        if (n[0] > 0) {
            plugin.data().saved(of, null, () -> { }); // it must not come back after a crash
        }
        return n[0];
    }
}
