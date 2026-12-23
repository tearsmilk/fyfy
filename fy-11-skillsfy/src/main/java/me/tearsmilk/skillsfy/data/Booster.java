package me.tearsmilk.skillsfy.data;

import java.util.Locale;

/** More XP for a time. Never changes. The clock is that of the wall: it runs while the server is off. */
public final class Booster {

    public final String id;
    /** A skill or "*" for all. */
    public final String skill;
    /** 2.0 = twice as much. */
    public final double multiplier;
    /** Milliseconds since 1970. */
    public final long until;
    /** Who switched it on, for the texts. */
    public final String by;

    public Booster(String id, String skill, double multiplier, long until, String by) {
        this.id = id;
        this.skill = skill;
        this.multiplier = multiplier;
        this.until = until;
        this.by = by == null ? "" : by.replace('|', ' ').replace('\n', ' ');
    }

    public boolean active() {
        return until > System.currentTimeMillis();
    }

    public boolean fits(String skillId) {
        return skill.equals("*") || skill.equals(skillId);
    }

    String write() {
        return id + "|" + skill + "|" + String.format(Locale.ROOT, "%s", multiplier) + "|" + until + "|" + by;
    }

    static Booster read(String line) {
        String[] p = line.split("\\|", 5);
        return new Booster(p[0], p[1], Double.parseDouble(p[2]), Long.parseLong(p[3]), p[4]);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Booster && ((Booster) o).write().equals(write());
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
