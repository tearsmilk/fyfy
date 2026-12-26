package me.tearsmilk.buyerfy.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One sale as it stands in the log. */
public final class Sale {

    public static final class Part {
        public final String key;
        public final boolean season;
        public final int amount;
        public final double sum;

        Part(String key, boolean season, int amount, double sum) {
            this.key = key;
            this.season = season;
            this.amount = amount;
            this.sum = sum;
        }
    }

    public String id;
    public long time;
    public UUID player;
    public String name;
    /** The economy that pays. */
    public String economy;
    public double sum;
    /** The balance just before the payment. After a crash it tells whether the money arrived. */
    public double before;
    public double multiplier;
    public long rotation;
    public String day;
    public String week;
    public final List<Part> parts = new ArrayList<>();

    public int amount() {
        int n = 0;
        for (Part p : parts) {
            n += p.amount;
        }
        return n;
    }

    public String line() {
        StringBuilder goods = new StringBuilder();
        for (Part p : parts) {
            goods.append(goods.length() == 0 ? "" : ",").append(p.season ? "~" : "").append(p.key).append('*').append(p.amount)
                    .append('*').append(Math.round(p.sum * 10000D) / 10000D);
        }
        return SaleLog.line("S", id, time, player, name, economy, sum, before, multiplier, rotation, day, week, goods);
    }

    /** @throws RuntimeException when it is not a whole line of this kind */
    public static Sale read(String[] f) {
        Sale s = new Sale();
        s.id = f[1];
        s.time = Long.parseLong(f[2]);
        s.player = UUID.fromString(f[3]);
        s.name = f[4];
        s.economy = f[5];
        s.sum = Double.parseDouble(f[6]);
        s.before = Double.parseDouble(f[7]);
        s.multiplier = Double.parseDouble(f[8]);
        s.rotation = Long.parseLong(f[9]);
        s.day = f[10];
        s.week = f[11];
        for (String one : f[12].split(",")) {
            String[] p = one.split("\\*");
            boolean season = p[0].startsWith("~");
            s.parts.add(new Part(season ? p[0].substring(1) : p[0], season, Integer.parseInt(p[1]), Double.parseDouble(p[2])));
        }
        return s;
    }
}
