package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/** Events by the clock: every so many minutes, at fixed times of the day, or both. Global thread; the getters are for any. */
public final class Cycle {

    /** No place was found: look again after this time. */
    private static final long RETRY = 120_000;

    private final EventyFyPlugin plugin;
    private final Random random = new Random();
    private final List<LocalTime> times = new ArrayList<>();
    private volatile ZoneId zone = ZoneId.systemDefault();
    private boolean enabled;
    /** When the volcano should begin, not when its countdown starts. 0 = never. */
    private volatile long next;
    private volatile boolean waiting;
    private long waitingSince;
    /** The settings {@link #next} was made from. */
    private String planned;

    public Cycle(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("schedule");
        enabled = s.getBoolean("enabled");
        String z = s.getString("time-zone");
        zone = ZoneId.systemDefault();
        if (z != null && !z.isEmpty() && !z.equalsIgnoreCase("server")) {
            try {
                zone = ZoneId.of(z);
            } catch (DateTimeException e) {
                plugin.getLogger().warning("config.yml, schedule.time-zone: unknown zone '" + z + "', the clock of the server is used. Example: Europe/Moscow");
            }
        }
        times.clear();
        for (Object o : s.getList("times", new ArrayList<>())) {
            LocalTime t = time(o);
            if (t == null) {
                plugin.getLogger().warning("config.yml, schedule.times: '" + o + "' is not a time, write \"18:30\"");
            } else {
                times.add(t);
            }
        }
        String now = s.getValues(true) + " " + lead();
        if (!now.equals(planned) || next == 0) { // a reload for some other file does not put the next volcano off
            planned = now;
            plan();
        }
    }

    /** YAML reads an unquoted 18:30 as the number 18 * 60 + 30. */
    static LocalTime time(Object o) {
        try {
            if (o instanceof Integer) {
                int n = (Integer) o;
                return n >= 0 && n < 1440 ? LocalTime.of(n / 60, n % 60) : null;
            }
            String[] p = String.valueOf(o).trim().split(":");
            return p.length != 2 ? null : LocalTime.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The first of the times that is later than now. */
    static ZonedDateTime after(ZonedDateTime now, Collection<LocalTime> times) {
        ZonedDateTime best = null;
        for (LocalTime t : times) {
            ZonedDateTime at = now.with(t);
            if (!at.isAfter(now)) {
                at = now.plusDays(1).with(t);
            }
            if (best == null || at.isBefore(best)) {
                best = at;
            }
        }
        return best;
    }

    /** The date by the clock of the schedule. Any thread. */
    LocalDate today() {
        return LocalDate.now(zone);
    }

    private int lead() {
        return Math.max(1, plugin.getConfig().getInt("phases.countdown"));
    }

    private void plan() {
        waiting = false;
        long now = System.currentTimeMillis();
        long best = 0;
        double minutes = plugin.getConfig().getDouble("schedule.interval-minutes");
        if (enabled && minutes > 0) {
            double extra = Math.max(0, plugin.getConfig().getDouble("schedule.random-extra-minutes"));
            best = now + (long) ((minutes + random.nextDouble() * extra) * 60_000);
        }
        if (enabled && !times.isEmpty()) {
            // not one whose countdown would already have begun
            ZonedDateTime at = after(ZonedDateTime.now(zone).plusSeconds(lead()), times);
            long fixed = at.toInstant().toEpochMilli();
            best = best == 0 ? fixed : Math.min(best, fixed);
        }
        next = best;
    }

    /** Once a second. */
    public void tick() {
        if (next == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now < next - lead() * 1000L) {
            return;
        }
        String wait = Bukkit.getOnlinePlayers().size() < plugin.getConfig().getInt("schedule.min-players") ? "players" : null;
        if (wait == null) {
            if (plugin.volcanoes().ready()) {
                VolcanoService.Answer a = plugin.volcanoes().start(new Request(null, Request.Source.SCHEDULE, null, 0, null, null) {
                    @Override
                    public void failed(String reason) {
                        if (reason.equals("no-place")) {
                            next = System.currentTimeMillis() + RETRY + lead() * 1000L;
                        }
                    }
                });
                if (a == VolcanoService.Answer.ACCEPTED) {
                    plan();
                    return;
                }
            }
        }
        if (!waiting) {
            waiting = true;
            waitingSince = now;
        } else if (now - waitingSince > plugin.getConfig().getInt("schedule.give-up-minutes") * 60_000L) {
            plan();
        }
    }

    /** The time came, but there are too few players or another volcano is active. */
    public boolean waiting() {
        return waiting;
    }

    /** A volcano is over: the interval counts from now, so that two never follow each other at once. */
    void over() {
        if (next != 0) {
            plan();
        }
    }

    /** Seconds until the next planned volcano, or -1 when the schedule is off. */
    public long nextIn() {
        long n = next;
        return n == 0 ? -1 : Math.max(0, (n - System.currentTimeMillis() + 999) / 1000);
    }
}
