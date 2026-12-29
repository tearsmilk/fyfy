package me.tearsmilk.auctionfy.bids;

import me.tearsmilk.auctionfy.core.Lot;

import java.util.ArrayList;
import java.util.List;

/**
 * The cells of the lot view: a snake of 21 that shows the part of the ladder where the first free cell is. When all 21 are
 * taken, the next 21 come. No Bukkit.
 */
public final class Ladder {

    /** The way the snake goes through the menu, the first cell first. */
    public static final List<Integer> SNAKE = List.of(18, 19, 28, 37, 46, 47, 48, 39, 30, 21, 22, 23, 32, 41, 50, 51, 52, 43, 34, 25, 26);

    public enum State { TAKEN, FREE, TOO_MUCH }

    /** @param index of the cell in the whole ladder @param owner who has it, null when it is not taken */
    public record Cell(int slot, int index, long sum, State state, Lot.Rung owner) {}

    private Ladder() {}

    /** How many cells one snake has. */
    public static int size(List<Integer> snake) {
        return Math.max(1, snake.size());
    }

    /** The first cell the snake shows: the start of the part with the first free cell. */
    public static int first(int free, int size) {
        return Math.max(0, free) / size * size;
    }

    /** The number of the part, from 1, as players count. */
    public static int part(int free, int size) {
        return first(free, size) / size + 1;
    }

    /** @param most the highest bid there can be */
    public static List<Cell> cells(Lot lot, long most, List<Integer> snake) {
        int size = size(snake);
        int first = first(lot.free(), size);
        List<Cell> out = new ArrayList<>(snake.size());
        for (int i = 0; i < snake.size(); i++) {
            int index = first + i;
            long sum = sum(lot, index);
            Lot.Rung owner = index < lot.free() ? lot.at(index) : null;
            State state = owner != null ? State.TAKEN : sum > most ? State.TOO_MUCH : State.FREE;
            out.add(new Cell(snake.get(i), index, sum, state, owner));
        }
        return out;
    }

    /** Coins for a cell, without running over when the numbers are large. */
    public static long sum(Lot lot, int index) {
        try {
            return Math.addExact(lot.price(), Math.multiplyExact(lot.step(), (long) index));
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /** The last cell anybody can bid on; -1 when even the first one is too much. */
    public static long last(Lot lot, long most) {
        if (lot.price() > most) {
            return -1;
        }
        return lot.step() <= 0 ? Integer.MAX_VALUE : (most - lot.price()) / lot.step();
    }

    /** How many cells are taken: as many bids as there are steps. */
    public static int bids(Lot lot) {
        return lot.free();
    }
}
