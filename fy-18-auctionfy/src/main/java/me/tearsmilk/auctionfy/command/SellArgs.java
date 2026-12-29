package me.tearsmilk.auctionfy.command;

import me.tearsmilk.auctionfy.Selling;
import me.tearsmilk.auctionfy.market.MarketRules;
import me.tearsmilk.auctionfy.util.Numbers;

/**
 * What the words after /ah sell mean. No Bukkit.
 * <ul>
 * <li>{@code auto}: the market price</li>
 * <li>{@code PRICE}: one piece costs so much, others may buy some of it</li>
 * <li>{@code PRICE full}: all of it costs so much and is only sold whole</li>
 * <li>{@code START STEP [TIME]}: bids</li>
 * </ul>
 * Sums as players write them (1000, 50k, 1.5m, 2м), times like 30m, 6h, 6ч; a number alone is hours.
 */
public final class SellArgs {

    /** @param bad which word is wrong (from 0), -1 = none; @param why the text for it: usage, sum, time */
    public record Sell(Kind kind, long price, long step, long seconds, int bad, String why) {

        static Sell wrong(int bad, String why) {
            return new Sell(Kind.WRONG, 0, 0, 0, bad, why);
        }
    }

    public enum Kind { MARKET, FULL, AUTO, BIDS, WRONG }

    private SellArgs() {}

    /** @param a the words after "sell" */
    public static Sell parse(String[] a) {
        if (a.length == 0 || a.length > 3) {
            return Sell.wrong(-1, "usage");
        }
        if (a.length == 1 && a[0].equalsIgnoreCase("auto")) {
            return new Sell(Kind.AUTO, 0, 0, 0, -1, null);
        }
        long first = Numbers.whole(a[0]);
        if (first < 1) {
            return Sell.wrong(0, "sum");
        }
        if (a.length == 1) {
            return new Sell(Kind.MARKET, first, 0, 0, -1, null);
        }
        if (a.length == 2 && MarketRules.isFull(a[1])) {
            return new Sell(Kind.FULL, first, 0, 0, -1, null);
        }
        long step = Numbers.whole(a[1]);
        if (step < 1) {
            return Sell.wrong(1, "sum");
        }
        long seconds = a.length == 3 ? Selling.seconds(a[2]) : 0;
        if (seconds < 0) {
            return Sell.wrong(2, "time");
        }
        return new Sell(Kind.BIDS, first, step, seconds, -1, null);
    }
}
