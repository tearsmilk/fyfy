package me.tearsmilk.buyerfy.core;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/** The numbers of config.yml and season.yml. Filled once, then only read. */
public final class Rules {

    /** 0 = prices never change by themselves. */
    public int rotationMinutes = 60;
    /** How many goods are bought at once, 0 = all. */
    public int rotationItems;

    public boolean hot = true;
    public int hotMinutes = 60;
    public double hotBonus = 50;

    public boolean demand = true;
    /** Percent points per stack or per piece. */
    public double demandDrop = 0.5;
    public boolean demandPerStack = true;
    /** The price never falls below so many percent. */
    public double demandFloor = 60;
    /** Percent points a minute. */
    public double demandRecovery = 1;

    public int limitRotation = 1728;
    public int limitDay;
    public ZoneId zone = ZoneId.systemDefault();

    /** A booster multiplies the rank, otherwise the bigger of the two counts. */
    public boolean boostersMultiply = true;

    public boolean season = true;
    public WeekClock week = new WeekClock(DayOfWeek.MONDAY, LocalTime.MIDNIGHT, ZoneId.systemDefault());
    public int seasonCount = 7;
    public double seasonFactor = 1.2;
    public int seasonLimit;
    /** At most so many of one group a week, 0 = no matter. */
    public int perGroup;
    /** So many of these groups at least. */
    public Map<String, Integer> groups = new LinkedHashMap<>();
    public boolean noRepeat = true;
    /** Servers with the same pool and the same seed choose the same goods. */
    public String seed = "";

    double step(Goods g) {
        return !demand ? 0D : demandPerStack ? demandDrop / g.stack : demandDrop;
    }

    double most() {
        return 100D - Math.max(0D, Math.min(100D, demandFloor));
    }
}
